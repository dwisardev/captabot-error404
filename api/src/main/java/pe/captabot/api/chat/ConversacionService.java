package pe.captabot.api.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pe.captabot.api.modelo.Prospecto;
import pe.captabot.api.modelo.Urgencia;
import pe.captabot.api.servicio.ProspectoService;
import pe.captabot.api.web.ProspectoRequest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Asistente virtual de CaptaBot (HU01, HU02, HU04 y HU05). Sigue el flujo de docs/diagramas/flujo-asistente.png:
 * responde preguntas frecuentes (con Azure AI Language si está configurado), pide consentimiento, capta los datos
 * del cliente y registra al prospecto, que la API califica como caliente, tibio o frío.
 */
@Service
public class ConversacionService {

    public static final String CANAL_WEB = "CHAT_WEB";
    public static final String CANAL_TELEGRAM = "TELEGRAM";
    public static final String CANAL_WHATSAPP = "WHATSAPP";

    static final Duration EXPIRACION = Duration.ofMinutes(30);
    static final int MAXIMO_SESIONES = 5000;

    public static final List<String> MENU = List.of("Ver cómo funciona", "Ver planes", "Quiero una demo");
    static final String ASESOR = "Hablar con asesor";
    static final List<String> SI_NO = List.of("Sí", "No");
    static final List<String> URGENCIAS = List.of("Esta semana", "Este mes", "Solo averiguando");
    static final List<String> CONFIRMAR = List.of("Sí, registrar", "Corregir datos");
    static final List<String> TRAS_PLANES = List.of("Quiero una demo", ASESOR);
    static final List<String> TRAS_FUNCIONAMIENTO = List.of("Quiero una demo", "Ver planes", ASESOR);
    static final List<String> AYUDA = List.of("Ver planes", "Quiero una demo", ASESOR);

    public static final String PRIVACIDAD = "https://dwisardev.github.io/captabot-error404/privacidad.html";
    static final String MARCA_POR_DEFECTO = "CaptaBot";

    static final String SALUDO = "¡Hola! 👋 Soy el asistente de {marca}. Atendemos a sus clientes por chat web, "
            + "WhatsApp y Telegram, y registramos cada oportunidad de venta.\n¿Por dónde desea empezar? "
            + "Para hablar con una persona, escriba «asesor».";
    static final String COMO_FUNCIONA = "{marca} responde las consultas de sus clientes a toda hora, toma sus datos "
            + "con su consentimiento, los califica y avisa a su equipo de ventas. Usted les da seguimiento desde un "
            + "panel web.\nYa lo está probando: escriba una pregunta, por ejemplo «¿Cuánto cuesta?», o pida una demo.";
    static final String NO_ENTIENDO = "Disculpe, no comprendí su mensaje. Puede elegir una opción, escribir su "
            + "consulta con otras palabras o escribir «menú» para volver al inicio.";

    private static final Set<String> CONTACTO = Set.of("cotiz", "contrat", "asesor", "llam", "contact", "vendedor",
            "persona", "humano", "comprar", "presupuest", "demo");
    private static final Set<String> PIDE_ASESOR = Set.of("asesor", "hablar con asesor", "hablar con un asesor");
    private static final Set<String> SALUDOS = Set.of("hola", "buenas", "buenos", "buen", "hey", "alo");
    private static final Set<String> REINICIO = Set.of("menu", "inicio", "cancelar", "reiniciar", "salir");

    private static final Logger log = LoggerFactory.getLogger(ConversacionService.class);

    private final Map<String, Conversacion> sesiones = new ConcurrentHashMap<>();
    private final ProspectoService prospectos;
    private final PreguntasAzure azure;
    private final PreguntasLocales locales;

    private final String marca;

    public ConversacionService(ProspectoService prospectos, PreguntasAzure azure, PreguntasLocales locales) {
        this(prospectos, azure, locales, MARCA_POR_DEFECTO);
    }

    @Autowired
    public ConversacionService(ProspectoService prospectos, PreguntasAzure azure, PreguntasLocales locales,
                               @Value("${captabot.marca:" + MARCA_POR_DEFECTO + "}") String marca) {
        this.marca = marca == null || marca.isBlank() ? MARCA_POR_DEFECTO : marca.trim();
        this.prospectos = prospectos;
        this.azure = azure;
        this.locales = locales;
    }

    /** Mensaje del chat de la página web. */
    public RespuestaChat procesar(String sesionId, String texto) {
        return procesar(sesionId, texto, CANAL_WEB);
    }

    /** Mensaje de cualquier canal (página web o Telegram). */
    public RespuestaChat procesar(String sesionId, String texto, String canal) {
        return procesar(sesionId, texto, canal, null);
    }

    /**
     * Mensaje de Telegram o WhatsApp: contacto es el chat de Telegram o el número de WhatsApp del cliente, que se
     * guarda en el prospecto para el seguimiento automático (HU13).
     */
    public RespuestaChat procesar(String sesionId, String texto, String canal, String contacto) {
        limpiarVencidas();
        String entrada = texto == null ? "" : texto.trim().replaceAll("\\s+", " ");
        Conversacion c = sesionId == null ? null : sesiones.get(sesionId);
        if (c == null) {
            c = nueva(canal);
            c.contacto = contacto;
            if (entrada.isEmpty() || esSaludo(entrada)) {
                return saludar(c);
            }
        }
        c.ultimaActividad = Instant.now();
        if (entrada.isEmpty()) {
            return responder(c, List.of("Escriba su mensaje, por favor."), opciones(c));
        }
        if (REINICIO.contains(Textos.normalizar(entrada))) {
            c.estado = EstadoConversacion.MENU;
            c.reiniciarDatos();
            return responder(c, List.of("Con gusto, empecemos de nuevo. ¿En qué puedo ayudarle? Para hablar con una "
                    + "persona, escriba «asesor»."), MENU);
        }
        if (c.estado != EstadoConversacion.MENU && c.estado != EstadoConversacion.PREGUNTA_ASESOR
                && PIDE_ASESOR.contains(Textos.normalizar(entrada))) {
            return responder(c, List.of("Con gusto. Para que un asesor le contacte, completemos primero su "
                    + "solicitud.", pregunta(c)), opciones(c));
        }
        return switch (c.estado) {
            case MENU -> enMenu(c, entrada);
            case PREGUNTA_ASESOR -> enPreguntaAsesor(c, entrada);
            case CONSENTIMIENTO -> enConsentimiento(c, entrada);
            case NOMBRE -> enNombre(c, entrada);
            case EMPRESA -> enEmpresa(c, entrada);
            case RUBRO -> enRubro(c, entrada);
            case CELULAR -> enCelular(c, entrada);
            case CORREO -> enCorreo(c, entrada);
            case SERVICIO -> enServicio(c, entrada);
            case PRESUPUESTO -> enPresupuesto(c, entrada);
            case URGENCIA -> enUrgencia(c, entrada);
            case CONFIRMACION -> enConfirmacion(c, entrada);
        };
    }

    /** Usa Azure AI Language si está configurado; si no responde, el buscador local. */
    Optional<String> buscarRespuesta(String pregunta) {
        Optional<String> deAzure = azure.responder(pregunta);
        return deAzure.isPresent() ? deAzure : locales.responder(pregunta);
    }

    int sesionesActivas() {
        return sesiones.size();
    }

    // ------------------------------------------------------------------ pasos del flujo

    private RespuestaChat enMenu(Conversacion c, String entrada) {
        String limpio = Textos.normalizar(entrada);
        if (limpio.contains("como funciona")) {
            return responder(c, List.of(conMarca(COMO_FUNCIONA)), TRAS_FUNCIONAMIENTO);
        }
        if (Textos.contiene(entrada, CONTACTO)) {
            return pedirConsentimiento(c);
        }
        List<String> palabras = Textos.palabras(entrada);
        if (palabras.contains("plan") || palabras.contains("planes")) {
            return responder(c, List.of(Planes.detalle()), TRAS_PLANES);
        }
        if (esSaludo(entrada) && palabras.size() <= 3) {
            return saludar(c);
        }
        Optional<String> respuesta = buscarRespuesta(entrada);
        if (respuesta.isPresent()) {
            c.estado = EstadoConversacion.PREGUNTA_ASESOR;
            return responder(c, List.of(conMarca(respuesta.get()), "¿Desea que un asesor le contacte?"), SI_NO);
        }
        return responder(c, List.of(NO_ENTIENDO), AYUDA);
    }

    private RespuestaChat enPreguntaAsesor(Conversacion c, String entrada) {
        Boolean quiere = Textos.siONo(entrada);
        if (Boolean.TRUE.equals(quiere)) {
            return pedirConsentimiento(c);
        }
        if (Boolean.FALSE.equals(quiere)) {
            c.estado = EstadoConversacion.MENU;
            return responder(c, List.of("De acuerdo. Si tiene otra consulta, escríbala aquí o escriba «asesor»."),
                    MENU);
        }
        c.estado = EstadoConversacion.MENU;
        return enMenu(c, entrada);
    }

    private RespuestaChat pedirConsentimiento(Conversacion c) {
        c.estado = EstadoConversacion.CONSENTIMIENTO;
        return responder(c, List.of("Con gusto. Para preparar su demo o cotización le pediremos nombre, empresa, "
                + "rubro, teléfono, correo y datos básicos de su proyecto. Los usaremos solo para atender su "
                + "solicitud (Ley 29733).\nPolítica de privacidad: " + PRIVACIDAD + "\n¿Está de acuerdo?"),
                List.of("Sí, acepto", "No"));
    }

    private RespuestaChat enConsentimiento(Conversacion c, String entrada) {
        Boolean acepta = Textos.siONo(entrada);
        if (Boolean.TRUE.equals(acepta)) {
            return avanzar(c, EstadoConversacion.NOMBRE, "Gracias. ");
        }
        if (Boolean.FALSE.equals(acepta)) {
            c.estado = EstadoConversacion.MENU;
            c.reiniciarDatos();
            return responder(c, List.of("Entendido, no guardaremos sus datos. ¿Puedo ayudarle con algo más?"), MENU);
        }
        return responder(c, List.of("Para continuar, responda «Sí» o «No», por favor."), List.of("Sí, acepto", "No"));
    }

    private RespuestaChat enNombre(Conversacion c, String entrada) {
        String nombre = entrada.replaceFirst("(?i)^(me llamo|mi nombre es|soy)\\s+", "").trim();
        if (nombre.length() > 120 || !nombre.matches(".*\\p{L}.*")) {
            return responder(c, List.of("Escriba solo su nombre, por favor."), List.of());
        }
        c.nombre = nombre;
        return avanzar(c, EstadoConversacion.EMPRESA, "Gracias, " + Textos.primerNombre(nombre) + ". ");
    }

    private RespuestaChat enEmpresa(Conversacion c, String entrada) {
        if (entrada.length() > 120) {
            return responder(c, List.of("Escriba solo el nombre de su empresa, por favor."), List.of());
        }
        c.empresa = entrada;
        return avanzar(c, EstadoConversacion.RUBRO, "");
    }

    private RespuestaChat enRubro(Conversacion c, String entrada) {
        if (entrada.length() > 80) {
            return responder(c, List.of("Indique el rubro en pocas palabras, por favor."), List.of());
        }
        c.rubro = entrada;
        return avanzar(c, EstadoConversacion.CELULAR, "");
    }

    private RespuestaChat enCelular(Conversacion c, String entrada) {
        String digitos = entrada.replaceAll("\\D", "");
        if (digitos.length() == 11 && digitos.startsWith("51")) {
            digitos = digitos.substring(2);
        }
        if (!digitos.matches("\\d{9}")) {
            return responder(c, List.of("El número debe tener 9 dígitos, por ejemplo 987654321. ¿Cuál es su celular?"),
                    List.of());
        }
        c.telefono = digitos;
        return avanzar(c, EstadoConversacion.CORREO, "");
    }

    private RespuestaChat enCorreo(Conversacion c, String entrada) {
        if (entrada.length() > 150 || !entrada.matches("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")) {
            return responder(c, List.of("Revise el correo, por favor. Ejemplo: nombre@empresa.com"), List.of());
        }
        c.correo = entrada;
        return avanzar(c, EstadoConversacion.SERVICIO, "");
    }

    private RespuestaChat enServicio(Conversacion c, String entrada) {
        if (entrada.length() > 120) {
            return responder(c, List.of("Descríbalo en pocas palabras, por favor."), Planes.opciones());
        }
        c.servicio = Planes.interes(entrada);
        return avanzar(c, EstadoConversacion.PRESUPUESTO, "");
    }

    private RespuestaChat enPresupuesto(Conversacion c, String entrada) {
        Optional<BigDecimal> monto = Montos.leer(entrada);
        if (monto.isEmpty()) {
            return responder(c, List.of("Escriba el monto en números, por ejemplo 2500, o 0 si aún no lo sabe."),
                    List.of());
        }
        c.presupuesto = monto.get();
        return avanzar(c, EstadoConversacion.URGENCIA, "");
    }

    private RespuestaChat enUrgencia(Conversacion c, String entrada) {
        Urgencia urgencia = leerUrgencia(entrada);
        if (urgencia == null) {
            return responder(c, List.of("Elija una opción, por favor: esta semana, este mes o solo averiguando."),
                    URGENCIAS);
        }
        c.urgencia = urgencia;
        c.estado = EstadoConversacion.CONFIRMACION;
        return responder(c, List.of(resumen(c)), CONFIRMAR);
    }

    /** HU04: antes de registrar, el cliente revisa sus datos y confirma o los corrige. */
    private RespuestaChat enConfirmacion(Conversacion c, String entrada) {
        if (Textos.normalizar(entrada).contains("correg")) {
            c.reiniciarDatos();
            return avanzar(c, EstadoConversacion.NOMBRE, "De acuerdo, corrijamos sus datos. ");
        }
        Boolean confirma = Textos.siONo(entrada);
        if (confirma == null) {
            return responder(c, List.of("Responda «Sí, registrar» o «Corregir datos», por favor."), CONFIRMAR);
        }
        if (!confirma) {
            c.estado = EstadoConversacion.MENU;
            c.reiniciarDatos();
            return responder(c, List.of("Entendido, no registramos sus datos. ¿Puedo ayudarle con algo más?"), MENU);
        }
        String referencia;
        try {
            Prospecto guardado = prospectos.registrar(new ProspectoRequest(c.nombre, c.telefono, c.servicio,
                    c.presupuesto, c.urgencia.name(), c.empresa, c.rubro, c.correo), c.canal, c.contacto);
            referencia = guardado.referencia();
        } catch (RuntimeException ex) {
            log.error("No se pudo registrar el prospecto del chat", ex);
            return responder(c, List.of("Disculpe, no pudimos registrar su solicitud en este momento. Inténtelo de "
                    + "nuevo en unos minutos."), CONFIRMAR);
        }
        String nombre = Textos.primerNombre(c.nombre);
        c.estado = EstadoConversacion.MENU;
        c.reiniciarDatos();
        return new RespuestaChat(c.id, List.of("✅ " + nombre + ", registramos su solicitud.\nCódigo de referencia: "
                + referencia + "\nUn asesor le responderá en menos de 24 horas hábiles.",
                "¿Puedo ayudarle con algo más?"), MENU, true, false, marca);
    }

    static String resumen(Conversacion c) {
        String urgencia = switch (c.urgencia) {
            case ALTA -> "Esta semana";
            case MEDIA -> "Este mes";
            case BAJA -> "Solo averiguando";
        };
        return "Revise sus datos:\n"
                + "• Nombre: " + c.nombre + "\n"
                + "• Empresa: " + c.empresa + "\n"
                + "• Rubro: " + c.rubro + "\n"
                + "• Celular: " + c.telefono + "\n"
                + "• Correo: " + c.correo + "\n"
                + "• Plan de interés: " + c.servicio + "\n"
                + "• Presupuesto: " + String.format(Locale.US, "S/ %,.2f", c.presupuesto) + "\n"
                + "• Plazo: " + urgencia + "\n"
                + "¿Registramos su solicitud?";
    }

    static Urgencia leerUrgencia(String entrada) {
        String t = Textos.normalizar(entrada);
        if (t.startsWith("alta") || t.contains("semana") || t.contains("urgent") || t.contains("hoy")) {
            return Urgencia.ALTA;
        }
        if (t.startsWith("media") || t.contains("este mes") || t.contains("mes")) {
            return Urgencia.MEDIA;
        }
        if (t.startsWith("baja") || t.contains("averigu") || t.contains("sin apuro") || t.contains("no hay apuro")) {
            return Urgencia.BAJA;
        }
        return null;
    }

    // ------------------------------------------------------------------ apoyo

    private static boolean esSaludo(String entrada) {
        List<String> palabras = Textos.palabras(entrada);
        return !palabras.isEmpty() && SALUDOS.contains(palabras.get(0));
    }

    private RespuestaChat saludar(Conversacion c) {
        return responder(c, List.of(conMarca(SALUDO)), MENU);
    }

    private String conMarca(String texto) {
        return texto.replace("{marca}", marca);
    }

    /** Pasa al siguiente dato y hace su pregunta. */
    private RespuestaChat avanzar(Conversacion c, EstadoConversacion siguiente, String antes) {
        c.estado = siguiente;
        return responder(c, List.of(antes + pregunta(c)), opciones(c));
    }

    private static String pregunta(Conversacion c) {
        return switch (c.estado) {
            case CONSENTIMIENTO -> "¿Está de acuerdo con el uso de sus datos?";
            case NOMBRE -> "¿Cuál es su nombre?";
            case EMPRESA -> "¿Cómo se llama su empresa?";
            case RUBRO -> "¿A qué rubro se dedica? Por ejemplo: comercio, restaurante o servicios.";
            case CELULAR -> "¿A qué número de celular le podemos llamar? (9 dígitos)";
            case CORREO -> "¿Cuál es su correo electrónico?";
            case SERVICIO -> "¿Qué plan le interesa?";
            case PRESUPUESTO -> "¿Qué presupuesto aproximado ha previsto, en soles? Si aún no lo sabe, escriba 0.";
            case URGENCIA -> "¿Para cuándo lo necesita?";
            case CONFIRMACION -> "¿Registramos su solicitud?";
            case MENU, PREGUNTA_ASESOR -> "¿En qué puedo ayudarle?";
        };
    }

    private static List<String> opciones(Conversacion c) {
        return switch (c.estado) {
            case MENU -> MENU;
            case PREGUNTA_ASESOR -> SI_NO;
            case CONSENTIMIENTO -> List.of("Sí, acepto", "No");
            case SERVICIO -> Planes.opciones();
            case URGENCIA -> URGENCIAS;
            case CONFIRMACION -> CONFIRMAR;
            default -> List.of();
        };
    }

    private RespuestaChat responder(Conversacion c, List<String> mensajes, List<String> opciones) {
        return new RespuestaChat(c.id, mensajes, opciones, false, c.estado == EstadoConversacion.CELULAR, marca);
    }

    private Conversacion nueva(String canal) {
        if (sesiones.size() >= MAXIMO_SESIONES) {
            limpiarVencidas();
            if (sesiones.size() >= MAXIMO_SESIONES) {
                // Libera la más antigua para no crecer sin límite
                sesiones.values().stream()
                        .min((a, b) -> a.ultimaActividad.compareTo(b.ultimaActividad))
                        .ifPresent(vieja -> sesiones.remove(vieja.id));
            }
        }
        Conversacion c = new Conversacion(UUID.randomUUID().toString(), canal == null ? CANAL_WEB : canal);
        sesiones.put(c.id, c);
        return c;
    }

    private void limpiarVencidas() {
        Instant limite = Instant.now().minus(EXPIRACION);
        List<String> vencidas = new ArrayList<>();
        sesiones.forEach((id, c) -> {
            if (c.ultimaActividad.isBefore(limite)) {
                vencidas.add(id);
            }
        });
        vencidas.forEach(sesiones::remove);
    }
}
