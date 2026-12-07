package pe.captabot.api.whatsapp;

import com.twilio.security.RequestValidator;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Webhook de WhatsApp: una sola ruta (/api/whatsapp/webhook) para el proveedor activo (WHATSAPP_PROVEEDOR).
 * No pide la clave de la API: cada proveedor se identifica con su propia firma.
 * <ul>
 *   <li><b>meta</b>: GET de verificación con WHATSAPP_VERIFY_TOKEN; POST en JSON firmado con X-Hub-Signature-256
 *       (HMAC-SHA256 con WHATSAPP_APP_SECRET).</li>
 *   <li><b>twilio</b>: POST application/x-www-form-urlencoded con X-Twilio-Signature (HMAC-SHA1 con
 *       TWILIO_AUTH_TOKEN sobre TWILIO_WEBHOOK_URL).</li>
 * </ul>
 * Una petición de otro proveedor, sin firma o con firma incorrecta no llega al bot.
 */
@RestController
@RequestMapping("/api/whatsapp/webhook")
public class WhatsAppWebhookController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String RESPUESTA_VACIA_TWILIO = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response/>";

    private final WhatsAppApi api;
    private final WhatsAppBot bot;

    public WhatsAppWebhookController(WhatsAppApi api, WhatsAppBot bot) {
        this.api = api;
        this.bot = bot;
    }

    /** Solo Meta: llama una vez al configurar el webhook y espera el reto si el token coincide. */
    @GetMapping
    public ResponseEntity<String> verificarMeta(@RequestParam(name = "hub.mode", required = false) String modo,
                                                @RequestParam(name = "hub.verify_token", required = false) String token,
                                                @RequestParam(name = "hub.challenge", required = false) String reto) {
        if (api.proveedor() != WhatsAppApi.Proveedor.META || !api.webhookActivo()) {
            return ResponseEntity.notFound().build();
        }
        boolean valido = "subscribe".equals(modo) && reto != null && token != null
                && MessageDigest.isEqual(api.verificacionMeta().getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
        if (!valido) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(reto);
    }

    /** Mensajes de los clientes. Se responde 200 enseguida; el bot los atiende en orden en otro hilo. */
    @PostMapping
    public ResponseEntity<String> recibir(HttpServletRequest peticion) throws IOException {
        if (!api.webhookActivo()) {
            return ResponseEntity.notFound().build();
        }
        String tipo = peticion.getContentType() == null ? "" : peticion.getContentType().toLowerCase(Locale.ROOT);
        return switch (api.proveedor()) {
            case META -> tipo.startsWith(MediaType.APPLICATION_JSON_VALUE) ? recibirMeta(peticion)
                    : ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).build();
            case TWILIO -> tipo.startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE) ? recibirTwilio(peticion)
                    : ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).build();
            case NINGUNO -> ResponseEntity.notFound().build();
        };
    }

    @SuppressWarnings("unchecked")
    private ResponseEntity<String> recibirMeta(HttpServletRequest peticion) throws IOException {
        byte[] cuerpo = peticion.getInputStream().readAllBytes();
        boolean valida = firmaMetaValida(api.secretoAppMeta(), cuerpo, peticion.getHeader("X-Hub-Signature-256"));
        peticion.setAttribute(RegistroWebhook.FIRMA_VALIDA, valida);
        if (!valida) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        Map<String, Object> notificacion;
        try {
            notificacion = JSON.readValue(cuerpo, Map.class);
        } catch (RuntimeException ex) {
            return ResponseEntity.badRequest().build();
        }
        bot.recibirMeta(notificacion);
        return ResponseEntity.ok().build();
    }

    private ResponseEntity<String> recibirTwilio(HttpServletRequest peticion) {
        Map<String, String> campos = new LinkedHashMap<>();
        peticion.getParameterMap().forEach((nombre, valores) -> campos.put(nombre, valores.length > 0 ? valores[0] : ""));
        boolean valida = firmaTwilioValida(api.tokenTwilio(), urlPublica(peticion), campos,
                peticion.getHeader("X-Twilio-Signature"));
        peticion.setAttribute(RegistroWebhook.FIRMA_VALIDA, valida);
        if (!valida) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        bot.recibir(campos);
        return ResponseEntity.ok().contentType(MediaType.TEXT_XML).body(RESPUESTA_VACIA_TWILIO);
    }

    /** Firma de Meta: «sha256=» + HMAC-SHA256 del cuerpo con la clave secreta de la app, en hexadecimal. */
    static boolean firmaMetaValida(byte[] secreto, byte[] cuerpo, String firma) {
        if (secreto == null || secreto.length == 0 || firma == null || !firma.startsWith("sha256=")) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto, "HmacSHA256"));
            String esperada = "sha256=" + HexFormat.of().formatHex(mac.doFinal(cuerpo));
            return MessageDigest.isEqual(esperada.getBytes(StandardCharsets.US_ASCII),
                    firma.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException ex) {
            return false;
        }
    }

    /** La firma de Twilio cubre la URL pública exacta y todos los campos del formulario. */
    static boolean firmaTwilioValida(String authToken, String url, Map<String, String> campos, String firma) {
        if (authToken == null || authToken.isEmpty() || firma == null || firma.isEmpty()) {
            return false;
        }
        return new RequestValidator(authToken).validate(url, campos, firma);
    }

    /**
     * URL con la que Twilio calculó la firma: TWILIO_WEBHOOK_URL si se fijó; si no, se arma con los datos de la
     * petición y las cabeceras X-Forwarded-* que agregan ngrok y los proxies.
     */
    private String urlPublica(HttpServletRequest peticion) {
        if (!api.urlWebhookTwilio().isEmpty()) {
            return api.urlWebhookTwilio();
        }
        String esquema = primero(peticion.getHeader("X-Forwarded-Proto"), peticion.getScheme());
        String host = primero(peticion.getHeader("X-Forwarded-Host"), peticion.getHeader("Host"));
        if (host.isEmpty()) {
            host = peticion.getServerName() + ":" + peticion.getServerPort();
        }
        String consulta = peticion.getQueryString() == null ? "" : "?" + peticion.getQueryString();
        return esquema + "://" + host + peticion.getRequestURI() + consulta;
    }

    private static String primero(String valor, String porDefecto) {
        String elegido = valor == null || valor.isBlank() ? porDefecto : valor.split(",")[0].trim();
        return elegido == null ? "" : elegido;
    }
}
