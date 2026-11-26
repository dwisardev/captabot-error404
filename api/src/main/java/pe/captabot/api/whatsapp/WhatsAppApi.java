package pe.captabot.api.whatsapp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;

/**
 * Cliente de WhatsApp con Twilio (Sandbox de WhatsApp), por la API REST de Mensajes (POST /Messages.json). Las credenciales vienen solo del .env:
 * TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN y TWILIO_WHATSAPP_FROM. Ver asistente/README.md, sección 8.
 * El Sandbox no ofrece botones ni listas: las opciones se muestran numeradas y el cliente responde con el número.
 */
@Component
public class WhatsAppApi {

    static final int MAX_TEXTO = 1600;
    static final String BASE = "https://api.twilio.com/2010-04-01";
    static final String PREFIJO = "whatsapp:";

    private static final Logger log = LoggerFactory.getLogger(WhatsAppApi.class);

    private final String cuenta;
    private final String token;
    private final String desde;
    private final String urlWebhook;
    private final RestClient http;

    @Autowired
    public WhatsAppApi(@Value("${captabot.twilio.account-sid:}") String cuenta,
                       @Value("${captabot.twilio.auth-token:}") String token,
                       @Value("${captabot.twilio.whatsapp-from:}") String desde,
                       @Value("${captabot.twilio.webhook-url:}") String urlWebhook) {
        this(cuenta, token, desde, urlWebhook, RestClient.builder().requestFactory(conTiempoLimite()));
    }

    WhatsAppApi(String cuenta, String token, String desde, String urlWebhook, RestClient.Builder builder) {
        this.http = builder.build();
        this.cuenta = limpio(cuenta);
        this.token = limpio(token);
        this.desde = normalizarNumero(desde);
        this.urlWebhook = limpio(urlWebhook);
    }

    /** Puede enviar mensajes: tiene las tres credenciales de Twilio. */
    public boolean estaConfigurado() {
        return !cuenta.isEmpty() && !token.isEmpty() && !desde.equals(PREFIJO);
    }

    /** Puede validar y recibir mensajes: tiene el Auth Token con el que Twilio firma el webhook. */
    public boolean webhookActivo() {
        return !token.isEmpty();
    }

    String token() {
        return token;
    }

    /** URL pública del webhook, si se fijó (útil detrás de un túnel o proxy que cambia el host). */
    String urlWebhook() {
        return urlWebhook;
    }

    /**
     * Envía un mensaje de texto. Si hay opciones, se agregan numeradas al final.
     * {@code para} es el número del cliente con o sin el prefijo «whatsapp:» (por ejemplo 51955777888).
     */
    public void enviar(String para, String texto, List<String> opciones) {
        if (!estaConfigurado()) {
            log.debug("Twilio sin configurar: no se envía el mensaje a {}", para);
            return;
        }
        crear(normalizarNumero(para), cuerpo(texto, opciones));
    }

    /**
     * Llamada a la API REST de Twilio (Messages): formulario con To, From y Body y autenticación básica con
     * Account SID y Auth Token. Separada para poder reemplazarla en las pruebas.
     */
    void crear(String para, String cuerpo) {
        MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
        formulario.add("To", para);
        formulario.add("From", desde);
        formulario.add("Body", cuerpo);
        try {
            http.post()
                    .uri(BASE + "/Accounts/" + cuenta + "/Messages.json")
                    .headers(h -> h.setBasicAuth(cuenta, token))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(formulario)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            // Twilio explica el rechazo en el cuerpo: {"code":..., "message":..., "more_info":...}
            throw new IllegalStateException("Twilio rechazó el mensaje: HTTP " + ex.getStatusCode().value() + " "
                    + recortar(ex.getResponseBodyAsString(), 400), ex);
        }
    }

    /** Texto del mensaje con las opciones numeradas: «1. Quiero cotizar». */
    static String cuerpo(String texto, List<String> opciones) {
        StringBuilder todo = new StringBuilder(texto == null ? "" : texto);
        List<String> lista = opciones == null ? List.of() : opciones;
        if (!lista.isEmpty()) {
            todo.append("\n\nResponde con el número o escribe tu respuesta:");
        }
        for (int i = 0; i < lista.size(); i++) {
            todo.append('\n').append(i + 1).append(". ").append(lista.get(i));
        }
        return recortar(todo.toString(), MAX_TEXTO);
    }

    /** «51955777888», «+51955777888» o «whatsapp:+51955777888» → «whatsapp:+51955777888». */
    static String normalizarNumero(String numero) {
        String valor = limpio(numero);
        if (valor.regionMatches(true, 0, PREFIJO, 0, PREFIJO.length())) {
            valor = valor.substring(PREFIJO.length()).trim();
        }
        return PREFIJO + "+" + valor.replaceAll("[^0-9]", "");
    }

    /** «whatsapp:+51955777888» → «51955777888» (solo dígitos, como se guarda en el prospecto). */
    static String soloDigitos(String numero) {
        return numero == null ? "" : numero.replaceAll("[^0-9]", "");
    }

    /** Quita las credenciales de un texto antes de escribirlo en el log. */
    String ocultar(String texto) {
        if (texto == null) {
            return "";
        }
        String limpio = texto;
        for (String secreto : new String[]{token, cuenta}) {
            if (!secreto.isEmpty()) {
                limpio = limpio.replace(secreto, "***");
            }
        }
        return limpio;
    }

    static String recortar(String texto, int maximo) {
        if (texto == null) {
            return "";
        }
        return texto.length() <= maximo ? texto : texto.substring(0, maximo - 1) + "…";
    }

    private static String limpio(String valor) {
        return valor == null ? "" : valor.trim();
    }

    private static SimpleClientHttpRequestFactory conTiempoLimite() {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(5000);
        fabrica.setReadTimeout(15000);
        return fabrica;
    }
}
