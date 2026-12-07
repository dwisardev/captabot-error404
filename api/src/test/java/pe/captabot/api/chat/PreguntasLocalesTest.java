package pe.captabot.api.chat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** HU01: el buscador local reconoce cada tema por sus palabras clave. */
class PreguntasLocalesTest {

    private final PreguntasLocales motor = new PreguntasLocales();

    @ParameterizedTest(name = "«{0}» → {1}")
    @CsvSource(delimiter = '|', value = {
            "¿A qué hora atienden?|lunes a viernes",
            "¿Trabajan los sábados?|lunes a viernes",
            "¿Dónde están ubicados?|todo el Perú",
            "¿Qué servicios ofrecen?|asistente virtual",
            "¿Cuánto cuesta el asistente?|Profesional (recomendado)",
            "¿Puedo pagar con Yape?|suscripción",
            "¿Cuánto demoran en entregar?|puesta en marcha",
            "¿Tienen garantía?|soporte depende del plan"
    })
    void reconoceCadaPreguntaFrecuente(String pregunta, String fragmento) {
        assertThat(motor.responder(pregunta)).hasValueSatisfying(r -> assertThat(r).contains(fragmento));
    }

    @Test
    void noRespondeLoQueNoConoce() {
        assertThat(motor.responder("¿Venden pizzas?")).isEmpty();
    }
}
