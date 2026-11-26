package pe.captabot.api.whatsapp;

import com.twilio.security.RequestValidator;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Webhook de WhatsApp con Twilio. Recibe application/x-www-form-urlencoded (From, Body, MessageSid, ...).
 * No pide la clave de la API: Twilio se identifica con la firma X-Twilio-Signature, que se valida con
 * TWILIO_AUTH_TOKEN. Sin Auth Token el webhook queda apagado.
 */
@RestController
@RequestMapping("/api/whatsapp/webhook")
public class WhatsAppWebhookController {

    private static final String RESPUESTA_VACIA = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response/>";

    private final WhatsAppApi api;
    private final WhatsAppBot bot;

    public WhatsAppWebhookController(WhatsAppApi api, WhatsAppBot bot) {
        this.api = api;
        this.bot = bot;
    }

    /** Mensaje de un cliente. Se responde 200 enseguida; el bot lo atiende en otro hilo y contesta por la API REST. */
    @PostMapping(consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> recibir(HttpServletRequest peticion,
                                          @RequestHeader(name = "X-Twilio-Signature", required = false) String firma) {
        if (!api.webhookActivo()) {
            return ResponseEntity.notFound().build();
        }
        Map<String, String> campos = campos(peticion);
        boolean valida = firmaValida(api.token(), urlPublica(peticion), campos, firma);
        peticion.setAttribute(RegistroWebhook.FIRMA_VALIDA, valida);
        if (!valida) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        bot.recibir(campos);
        return ResponseEntity.ok().contentType(MediaType.TEXT_XML).body(RESPUESTA_VACIA);
    }

    /** La firma de Twilio cubre la URL pública exacta y todos los campos del formulario. */
    static boolean firmaValida(String authToken, String url, Map<String, String> campos, String firma) {
        if (authToken == null || authToken.isEmpty() || firma == null || firma.isEmpty()) {
            return false;
        }
        return new RequestValidator(authToken).validate(url, campos, firma);
    }

    private static Map<String, String> campos(HttpServletRequest peticion) {
        Map<String, String> campos = new LinkedHashMap<>();
        peticion.getParameterMap().forEach((nombre, valores) -> campos.put(nombre, valores.length > 0 ? valores[0] : ""));
        return campos;
    }

    /**
     * URL con la que Twilio calculó la firma: TWILIO_WEBHOOK_URL si se fijó; si no, se arma con los datos de la
     * petición y las cabeceras X-Forwarded-* que agregan ngrok y los proxies.
     */
    private String urlPublica(HttpServletRequest peticion) {
        if (!api.urlWebhook().isEmpty()) {
            return api.urlWebhook();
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
