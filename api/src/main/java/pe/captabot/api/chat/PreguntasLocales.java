package pe.captabot.api.chat;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Responde las preguntas frecuentes sin servicios externos: busca las palabras clave de cada tema.
 * Para cambiar las respuestas de la demo, edita la lista PREGUNTAS.
 */
@Component
public class PreguntasLocales implements MotorPreguntas {

    static final List<PreguntaFrecuente> PREGUNTAS = List.of(
            new PreguntaFrecuente("Horario",
                    Set.of("horari", "hora", "atiend", "abre", "abiert", "cierr", "sabad", "doming", "feriad"),
                    "El asistente de {marca} responde las 24 horas. Nuestros asesores atienden de lunes a "
                            + "viernes de 9:00 a. m. a 6:00 p. m. y los sábados de 9:00 a. m. a 1:00 p. m."),
            new PreguntaFrecuente("Ubicación",
                    Set.of("ubic", "direcc", "donde", "local", "oficin", "distrit", "llego", "queda"),
                    "Atendemos de forma virtual a empresas de todo el Perú."),
            new PreguntaFrecuente("Precios",
                    Set.of("preci", "cuest", "cobr", "tarif", "costo", "vale"),
                    Planes.respuestaPrecios(), 2),
            new PreguntaFrecuente("Servicios",
                    Set.of("servici", "ofrec", "dedic", "hacen", "pagina", "web", "marketing", "redes", "soport", "whatsapp", "telegram", "asistent", "bot"),
                    "{marca} es un asistente virtual para su empresa: responde consultas por chat web, WhatsApp "
                            + "y Telegram, capta y califica prospectos y avisa a su equipo de ventas."),
            new PreguntaFrecuente("Formas de pago",
                    Set.of("pago", "pagar", "pagu", "yape", "plin", "tarjet", "transfer", "cuota", "efectiv", "deposit"),
                    "{marca} se contrata por suscripción. Las formas y condiciones de pago se detallan en su "
                            + "cotización."),
            new PreguntaFrecuente("Tiempo de entrega",
                    Set.of("demor", "tiempo", "plazo", "entreg", "dias", "rapid", "tard", "listo"),
                    "El plazo de puesta en marcha depende de los canales y de sus preguntas frecuentes. Se lo "
                            + "indicamos en su cotización."),
            new PreguntaFrecuente("Garantía",
                    Set.of("garant", "falla", "mantenim", "despues", "problem", "arregl"),
                    Planes.respuestaSoporte()));

    @Override
    public Optional<String> responder(String pregunta) {
        PreguntaFrecuente mejor = null;
        int mejorPuntaje = 0;
        for (PreguntaFrecuente p : PREGUNTAS) {
            int puntaje = Textos.contar(pregunta, p.raices()) * p.peso();
            if (puntaje > mejorPuntaje) {
                mejor = p;
                mejorPuntaje = puntaje;
            }
        }
        return Optional.ofNullable(mejor).map(PreguntaFrecuente::respuesta);
    }
}
