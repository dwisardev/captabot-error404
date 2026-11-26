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

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cliente de WhatsApp con dos proveedores posibles; solo uno está activo, según WHATSAPP_PROVEEDOR:
 * <ul>
 *   <li><b>meta</b>: Cloud API de Meta (Graph API) con el número de prueba gratis. Usa botones y listas.</li>
 *   <li><b>twilio</b>: Sandbox de WhatsApp de Twilio (API REST de Mensajes). Las opciones van numeradas.</li>
 * </ul>
 * Las credenciales vienen solo del .env. Ver asistente/README.md, sección 8.
 */
@Component
public class WhatsAppApi {

    /** Proveedor activo. NINGUNO si WHATSAPP_PROVEEDOR no es «meta» ni «twilio». */
    public enum Proveedor {
        META("meta"), TWILIO("twilio"), NINGUNO("ninguno");

        private final String nombre;

        Proveedor(String nombre) {
            this.nombre = nombre;
        }

        public String nombre() {
            return nombre;
        }

        static Proveedor de(String valor) {
            String limpio = valor == null ? "" : valor.trim().toLowerCase(java.util.Locale.ROOT);
            return switch (limpio) {
                case "meta" -> META;
                case "twilio", "" -> TWILIO;
                default -> NINGUNO;
            };
        }
    }

    static final String BASE_META = "https://graph.facebook.com";
    static final String VERSION_POR_DEFECTO = "v26.0";
    static final String BASE_TWILIO = "https://api.twilio.com/2010-04-01";
    static final String PREFIJO = "whatsapp:";
    static final int MAX_BOTONES = 3;
    static final int MAX_TITULO_BOTON = 20;
    static final int MAX_FILAS = 10;
    static final int MAX_TITULO_FILA = 24;
    static final int MAX_DESCRIPCION_FILA = 72;
    static final int MAX_CUERPO_INTERACTIVO = 1024;
    static final int MAX_TEXTO_META = 4096;
    static final int MAX_TEXTO_TWILIO = 1600;

    private static final Logger log = LoggerFactory.getLogger(WhatsAppApi.class);

    private final Proveedor proveedor;
    // Twilio
    private final String twilioCuenta;
    private final String twilioToken;
    private final String twilioDesde;
    private final String twilioUrlWebhook;
    // Meta
    private final String metaToken;
    private final String metaNumeroId;
    private final String metaVersion;
    private final String metaVerificacion;
    private final byte[] metaSecretoApp;
    private final RestClient http;

    @Autowired
    public WhatsAppApi(@Value("${captabot.whatsapp.proveedor:twilio}") String proveedor,
                       @Value("${captabot.twilio.account-sid:}") String twilioCuenta,
                       @Value("${captabot.twilio.auth-token:}") String twilioToken,
                       @Value("${captabot.twilio.whatsapp-from:}") String twilioDesde,
                       @Value("${captabot.twilio.webhook-url:}") String twilioUrlWebhook,
                       @Value("${captabot.whatsapp.token:}") String metaToken,
                       @Value("${captabot.whatsapp.numero-id:}") String metaNumeroId,
                       @Value("${captabot.whatsapp.version:" + VERSION_POR_DEFECTO + "}") String metaVersion,
                       @Value("${captabot.whatsapp.verificacion:}") String metaVerificacion,
                       @Value("${captabot.whatsapp.secreto-app:}") String metaSecretoApp) {
        this(proveedor, twilioCuenta, twilioToken, twilioDesde, twilioUrlWebhook, metaToken, metaNumeroId,
                metaVersion, metaVerificacion, metaSecretoApp, RestClient.builder().requestFactory(conTiempoLimite()));
    }

    WhatsAppApi(String proveedor, String twilioCuenta, String twilioToken, String twilioDesde, String twilioUrlWebhook,
                String metaToken, String metaNumeroId, String metaVersion, String metaVerificacion,
                String metaSecretoApp, RestClient.Builder builder) {
        this.proveedor = Proveedor.de(proveedor);
        if (this.proveedor == Proveedor.NINGUNO) {
            log.warn("WHATSAPP_PROVEEDOR debe ser «meta» o «twilio»: el canal de WhatsApp queda apagado");
        }
        this.twilioCuenta = limpio(twilioCuenta);
        this.twilioToken = limpio(twilioToken);
        this.twilioDesde = normalizarNumeroTwilio(twilioDesde);
        this.twilioUrlWebhook = limpio(twilioUrlWebhook);
        this.metaToken = limpio(metaToken);
        this.metaNumeroId = limpio(metaNumeroId);
        this.metaVersion = limpio(metaVersion).isEmpty() ? VERSION_POR_DEFECTO : limpio(metaVersion);
        this.metaVerificacion = limpio(metaVerificacion);
        this.metaSecretoApp = limpio(metaSecretoApp).getBytes(StandardCharsets.UTF_8);
        this.http = builder.build();
    }

    // ------------------------------------------------------------------ estado

    public Proveedor proveedor() {
        return proveedor;
    }

    /** Puede enviar mensajes: el proveedor activo tiene todas sus credenciales. */
    public boolean estaConfigurado() {
        return switch (proveedor) {
            case META -> !metaToken.isEmpty() && !metaNumeroId.isEmpty();
            case TWILIO -> !twilioCuenta.isEmpty() && !twilioToken.isEmpty() && !twilioDesde.equals(PREFIJO + "+");
            case NINGUNO -> false;
        };
    }

    /** Puede recibir mensajes: Meta con token de verificación y clave secreta; Twilio con el Auth Token. */
    public boolean webhookActivo() {
        return switch (proveedor) {
            case META -> !metaVerificacion.isEmpty() && metaSecretoApp.length > 0;
            case TWILIO -> !twilioToken.isEmpty();
            case NINGUNO -> false;
        };
    }

    /** WHATSAPP_PHONE_NUMBER_ID: número de Meta que atiende el bot; vacío si no se fijó. */
    String numeroIdMeta() {
        return metaNumeroId;
    }

    String verificacionMeta() {
        return metaVerificacion;
    }

    byte[] secretoAppMeta() {
        return metaSecretoApp;
    }

    String tokenTwilio() {
        return twilioToken;
    }

    /** URL pública del webhook de Twilio, si se fijó (la firma de Twilio se calcula con ella). */
    String urlWebhookTwilio() {
        return twilioUrlWebhook;
    }

    // ------------------------------------------------------------------ envío

    /**
     * Envía un mensaje. Con Meta, las opciones salen como botones (hasta 3 cortas) o lista (hasta 10); con Twilio,
     * numeradas al final del texto. {@code para} es el número del cliente (por ejemplo 51955777888).
     */
    public void enviar(String para, String texto, List<String> opciones) {
        if (!estaConfigurado()) {
            log.debug("WhatsApp ({}) sin configurar: no se envía el mensaje a {}", proveedor.nombre(), para);
            return;
        }
        if (proveedor == Proveedor.META) {
            enviarMeta(para, texto, opciones);
        } else {
            crearTwilio(normalizarNumeroTwilio(para), cuerpoTwilio(texto, opciones));
        }
    }

    private void enviarMeta(String para, String texto, List<String> opciones) {
        http.post()
                .uri(URI.create(BASE_META + "/" + metaVersion + "/" + metaNumeroId + "/messages"))
                .header("Authorization", "Bearer " + metaToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(cuerpoMeta(soloDigitos(para), texto, opciones))
                .retrieve()
                .toBodilessEntity();
    }

    /**
     * Twilio, API REST de Mensajes: formulario con To, From y Body y autenticación básica con Account SID y
     * Auth Token. Separada para poder reemplazarla en las pruebas.
     */
    void crearTwilio(String para, String cuerpo) {
        MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
        formulario.add("To", para);
        formulario.add("From", twilioDesde);
        formulario.add("Body", cuerpo);
        try {
            http.post()
                    .uri(BASE_TWILIO + "/Accounts/" + twilioCuenta + "/Messages.json")
                    .headers(h -> h.setBasicAuth(twilioCuenta, twilioToken))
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

    // ------------------------------------------------------------------ formato de los mensajes

    /** Arma el JSON de la Graph API según la cantidad y el largo de las opciones. */
    static Map<String, Object> cuerpoMeta(String para, String texto, List<String> opciones) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("messaging_product", "whatsapp");
        cuerpo.put("recipient_type", "individual");
        cuerpo.put("to", para);
        List<String> lista = opciones == null ? List.of() : opciones;

        if (lista.isEmpty() || lista.size() > MAX_FILAS) {
            StringBuilder todo = new StringBuilder(texto);
            for (int i = 0; i < lista.size(); i++) {
                todo.append(i == 0 ? "\n\n" : "\n").append(i + 1).append(". ").append(lista.get(i));
            }
            cuerpo.put("type", "text");
            cuerpo.put("text", Map.of("body", recortar(todo.toString(), MAX_TEXTO_META), "preview_url", false));
            return cuerpo;
        }

        Map<String, Object> interactivo = new LinkedHashMap<>();
        boolean botones = lista.size() <= MAX_BOTONES && lista.stream().allMatch(o -> o.length() <= MAX_TITULO_BOTON);
        interactivo.put("type", botones ? "button" : "list");
        interactivo.put("body", Map.of("text", recortar(texto, MAX_CUERPO_INTERACTIVO)));
        if (botones) {
            List<Map<String, Object>> botonesLista = new ArrayList<>();
            for (int i = 0; i < lista.size(); i++) {
                botonesLista.add(Map.of("type", "reply", "reply", Map.of("id", "op:" + i, "title", lista.get(i))));
            }
            interactivo.put("action", Map.of("buttons", botonesLista));
        } else {
            List<Map<String, Object>> filas = new ArrayList<>();
            for (int i = 0; i < lista.size(); i++) {
                String opcion = lista.get(i);
                Map<String, Object> fila = new LinkedHashMap<>();
                fila.put("id", "op:" + i);
                fila.put("title", recortar(opcion, MAX_TITULO_FILA));
                if (opcion.length() > MAX_TITULO_FILA) {
                    fila.put("description", recortar(opcion, MAX_DESCRIPCION_FILA));
                }
                filas.add(fila);
            }
            interactivo.put("action", Map.of("button", "Ver opciones",
                    "sections", List.of(Map.of("title", "Opciones", "rows", filas))));
        }
        cuerpo.put("type", "interactive");
        cuerpo.put("interactive", interactivo);
        return cuerpo;
    }

    /** Texto de Twilio con las opciones numeradas: «1. Quiero cotizar». */
    static String cuerpoTwilio(String texto, List<String> opciones) {
        StringBuilder todo = new StringBuilder(texto == null ? "" : texto);
        List<String> lista = opciones == null ? List.of() : opciones;
        if (!lista.isEmpty()) {
            todo.append("\n\nResponde con el número o escribe tu respuesta:");
        }
        for (int i = 0; i < lista.size(); i++) {
            todo.append('\n').append(i + 1).append(". ").append(lista.get(i));
        }
        return recortar(todo.toString(), MAX_TEXTO_TWILIO);
    }

    // ------------------------------------------------------------------ utilidades

    /** «51955777888», «+51955777888» o «whatsapp:+51955777888» → «whatsapp:+51955777888». */
    static String normalizarNumeroTwilio(String numero) {
        String valor = limpio(numero);
        if (valor.regionMatches(true, 0, PREFIJO, 0, PREFIJO.length())) {
            valor = valor.substring(PREFIJO.length()).trim();
        }
        return PREFIJO + "+" + soloDigitos(valor);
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
        for (String secreto : new String[]{metaToken, twilioToken, twilioCuenta}) {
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
