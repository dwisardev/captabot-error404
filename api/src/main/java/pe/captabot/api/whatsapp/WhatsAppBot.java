package pe.captabot.api.whatsapp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import pe.captabot.api.chat.ConversacionService;
import pe.captabot.api.chat.RespuestaChat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Canal de WhatsApp del asistente: cada número sigue la misma conversación que la página web y Telegram.
 * Con Meta las opciones salen como botones o lista; con Twilio (Sandbox, sin botones) salen numeradas y el cliente
 * responde con el número. Al pedir el celular se ofrece «Usar este número». Los mensajes llegan por el webhook
 * (formato de Meta o de Twilio) y se atienden en orden, en un hilo aparte, para responder 200 enseguida.
 */
@Service
public class WhatsAppBot implements DisposableBean {

    static final String USAR_NUMERO = "📱 Usar este número";
    static final String SOLO_TEXTO = "Disculpe, por ahora solo puedo leer mensajes de texto. Escriba su consulta, "
            + "«menú» para ver las opciones o «asesor» para hablar con una persona.";
    private static final int MAXIMO_RECORDADOS = 1000;

    private static final Logger log = LoggerFactory.getLogger(WhatsAppBot.class);

    /**
     * Mensaje recibido de WhatsApp: id del mensaje, número del cliente (solo dígitos) y texto. idOpcion es el id
     * del botón o de la fila elegida (solo Meta), si eligió una.
     */
    record MensajeEntrante(String id, String de, String texto, String idOpcion) {
        boolean entendible() {
            return (texto != null && !texto.isBlank()) || idOpcion != null;
        }
    }

    private final WhatsAppApi api;
    private final ConversacionService conversaciones;
    private final Map<String, String> sesiones = new ConcurrentHashMap<>();
    private final Map<String, List<String>> ultimasOpciones = new ConcurrentHashMap<>();
    private final Set<String> recibidos = Collections.synchronizedSet(Collections.newSetFromMap(
            new LinkedHashMap<>() {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> mayor) {
                    return size() > MAXIMO_RECORDADOS;
                }
            }));
    private final Executor atencion;
    private final ExecutorService hiloPropio;

    @Autowired
    public WhatsAppBot(WhatsAppApi api, ConversacionService conversaciones) {
        this(api, conversaciones, null);
    }

    /** Para las pruebas: atención en el mismo hilo. */
    WhatsAppBot(WhatsAppApi api, ConversacionService conversaciones, Executor atencion) {
        this.api = api;
        this.conversaciones = conversaciones;
        if (atencion == null) {
            hiloPropio = Executors.newSingleThreadExecutor(tarea -> {
                Thread hilo = new Thread(tarea, "whatsapp-bot");
                hilo.setDaemon(true);
                return hilo;
            });
            this.atencion = hiloPropio;
        } else {
            hiloPropio = null;
            this.atencion = atencion;
        }
    }

    @Override
    public void destroy() {
        if (hiloPropio != null) {
            hiloPropio.shutdown();
        }
    }

    /** Webhook de Twilio: recibe los campos del formulario y deja en cola el mensaje. */
    public void recibir(Map<String, String> campos) {
        encolar(mensaje(campos));
    }

    /** Webhook de Meta: recibe la notificación y deja en cola cada mensaje nuevo dirigido al número del bot. */
    public void recibirMeta(Map<String, Object> notificacion) {
        mensajesMeta(notificacion, api.numeroIdMeta()).forEach(this::encolar);
    }

    /** Deja el mensaje en cola; el proveedor puede reenviar el mismo, y se atiende una sola vez. */
    private void encolar(MensajeEntrante mensaje) {
        if (mensaje == null || (mensaje.id() != null && !recibidos.add(mensaje.id()))) {
            return;
        }
        atencion.execute(() -> {
            try {
                atender(mensaje);
            } catch (RuntimeException ex) {
                log.warn("No se pudo atender el mensaje de WhatsApp: {}", api.ocultar(ex.getMessage()));
            }
        });
    }

    void atender(MensajeEntrante mensaje) {
        String de = mensaje.de();
        if (!mensaje.entendible()) {
            api.enviar(de, SOLO_TEXTO, List.of());
            return;
        }
        String texto = opcionElegida(de, mensaje);
        if (USAR_NUMERO.equals(texto)) {
            texto = numeroLocal(de);
        }
        RespuestaChat respuesta = conversaciones.procesar(sesiones.get(de), texto,
                ConversacionService.CANAL_WHATSAPP, de);
        sesiones.put(de, respuesta.sesionId());

        List<String> opciones = respuesta.pideTelefono() ? List.of(USAR_NUMERO) : respuesta.opciones();
        ultimasOpciones.put(de, opciones);
        List<String> textos = respuesta.mensajes();
        for (int i = 0; i < textos.size(); i++) {
            boolean ultimo = i == textos.size() - 1;
            api.enviar(de, textos.get(i), ultimo ? opciones : List.of());
        }
    }

    /**
     * Convierte la respuesta en el texto de la opción mostrada: «op:N» (botón o fila de Meta) o el número escrito
     * («2», con Twilio). Si no corresponde a ninguna opción, usa el texto recibido.
     */
    private String opcionElegida(String de, MensajeEntrante mensaje) {
        List<String> opciones = ultimasOpciones.getOrDefault(de, List.of());
        String texto = mensaje.texto() == null ? "" : mensaje.texto().trim();
        String id = mensaje.idOpcion();
        if (id != null && id.startsWith("op:")) {
            Integer posicion = posicion(id.substring(3));
            if (posicion != null && posicion >= 0 && posicion < opciones.size()) {
                return opciones.get(posicion);
            }
        }
        if (id == null && !opciones.isEmpty() && texto.matches("\\d{1,2}")) {
            int posicion = Integer.parseInt(texto) - 1;
            if (posicion >= 0 && posicion < opciones.size()) {
                return opciones.get(posicion);
            }
        }
        return texto;
    }

    private static Integer posicion(String valor) {
        try {
            return Integer.parseInt(valor);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** 51987654321 → 987654321 (celular peruano); otros números se dejan igual. */
    static String numeroLocal(String waId) {
        if (waId != null && waId.matches("51\\d{9}")) {
            return waId.substring(2);
        }
        return waId == null ? "" : waId;
    }

    /** Twilio: lee From («whatsapp:+51...»), Body y MessageSid del formulario; null si no trae remitente. */
    static MensajeEntrante mensaje(Map<String, String> campos) {
        if (campos == null) {
            return null;
        }
        String de = WhatsAppApi.soloDigitos(campos.get("From"));
        if (de.isEmpty()) {
            return null;
        }
        String id = campos.get("MessageSid");
        return new MensajeEntrante(id == null || id.isBlank() ? null : id, de, campos.get("Body"), null);
    }

    /**
     * Meta: extrae los mensajes de la notificación (entry → changes → value → messages). El webhook de la app recibe
     * los eventos de todos sus números: si se fijó numeroPropio (WHATSAPP_PHONE_NUMBER_ID), solo se leen los
     * mensajes dirigidos a él (value → metadata → phone_number_id).
     */
    static List<MensajeEntrante> mensajesMeta(Map<String, Object> notificacion, String numeroPropio) {
        List<MensajeEntrante> resultado = new ArrayList<>();
        for (Object entrada : lista(notificacion == null ? null : notificacion.get("entry"))) {
            if (!(entrada instanceof Map<?, ?> e)) {
                continue;
            }
            for (Object cambio : lista(e.get("changes"))) {
                if (!(cambio instanceof Map<?, ?> c) || !(c.get("value") instanceof Map<?, ?> valor)
                        || !esPara(valor, numeroPropio)) {
                    continue;
                }
                for (Object m : lista(valor.get("messages"))) {
                    if (m instanceof Map<?, ?> mensaje && mensaje.get("from") instanceof String de) {
                        resultado.add(leerMeta(mensaje, WhatsAppApi.soloDigitos(de)));
                    }
                }
            }
        }
        return resultado;
    }

    private static boolean esPara(Map<?, ?> valor, String numeroPropio) {
        return numeroPropio.isEmpty()
                || valor.get("metadata") instanceof Map<?, ?> datos && numeroPropio.equals(datos.get("phone_number_id"));
    }

    private static MensajeEntrante leerMeta(Map<?, ?> mensaje, String de) {
        String id = mensaje.get("id") instanceof String i ? i : null;
        Object tipo = mensaje.get("type");
        if ("text".equals(tipo) && mensaje.get("text") instanceof Map<?, ?> t && t.get("body") instanceof String cuerpo) {
            return new MensajeEntrante(id, de, cuerpo, null);
        }
        if ("interactive".equals(tipo) && mensaje.get("interactive") instanceof Map<?, ?> interactivo) {
            Object elegido = interactivo.get("button_reply") != null
                    ? interactivo.get("button_reply") : interactivo.get("list_reply");
            if (elegido instanceof Map<?, ?> opcion) {
                return new MensajeEntrante(id, de, texto(opcion.get("title")), texto(opcion.get("id")));
            }
        }
        if ("button".equals(tipo) && mensaje.get("button") instanceof Map<?, ?> boton) {
            return new MensajeEntrante(id, de, texto(boton.get("text")), null);
        }
        return new MensajeEntrante(id, de, null, null);
    }

    private static List<?> lista(Object valor) {
        return valor instanceof List<?> l ? l : List.of();
    }

    private static String texto(Object valor) {
        return valor instanceof String s ? s : null;
    }
}
