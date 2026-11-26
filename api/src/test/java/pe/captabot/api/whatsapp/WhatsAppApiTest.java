package pe.captabot.api.whatsapp;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Formato de los mensajes de WhatsApp por Twilio: texto con las opciones numeradas. */
class WhatsAppApiTest {

    @Test
    void sinOpcionesEnviaSoloElTexto() {
        assertThat(WhatsAppApi.cuerpo("Hola", List.of())).isEqualTo("Hola");
    }

    @Test
    void numeraLasOpciones() {
        String cuerpo = WhatsAppApi.cuerpo("¿En qué te ayudo?", List.of("Quiero cotizar", "Ver servicios"));

        assertThat(cuerpo).startsWith("¿En qué te ayudo?").endsWith("1. Quiero cotizar\n2. Ver servicios");
    }

    @Test
    void recortaLosTextosMuyLargos() {
        assertThat(WhatsAppApi.cuerpo("x".repeat(3000), List.of())).hasSize(WhatsAppApi.MAX_TEXTO).endsWith("…");
    }

    @Test
    void normalizaElNumeroConElPrefijoDeTwilio() {
        assertThat(WhatsAppApi.normalizarNumero("51955777888")).isEqualTo("whatsapp:+51955777888");
        assertThat(WhatsAppApi.normalizarNumero("whatsapp:+51955777888")).isEqualTo("whatsapp:+51955777888");
        assertThat(WhatsAppApi.soloDigitos("whatsapp:+51955777888")).isEqualTo("51955777888");
    }

    @Test
    void enviaPorLaApiRestConElNumeroDelSandbox() {
        record Llamada(String para, String cuerpo) {
        }
        java.util.List<Llamada> llamadas = new java.util.ArrayList<>();
        WhatsAppApi api = new WhatsAppApi("AC123", "token", "whatsapp:+14155238886", "") {
            @Override
            void crear(String para, String cuerpo) {
                llamadas.add(new Llamada(para, cuerpo));
            }
        };

        api.enviar("51955777888", "Hola", List.of("Sí"));

        assertThat(llamadas).containsExactly(new Llamada("whatsapp:+51955777888", "Hola\n\nResponde con el número o escribe tu respuesta:\n1. Sí"));
        assertThat(api.estaConfigurado()).isTrue();
    }

    @Test
    void sinCredencialesNoEnvia() {
        WhatsAppApi api = new WhatsAppApi("", "", "whatsapp:+", "") {
            @Override
            void crear(String para, String cuerpo) {
                throw new AssertionError("no debe enviar");
            }
        };

        api.enviar("51955777888", "Hola", List.of());

        assertThat(api.estaConfigurado()).isFalse();
    }

    @Test
    void ocultaLasCredencialesDelLog() {
        WhatsAppApi api = new WhatsAppApi("ACsecreto", "tok-secreto", "whatsapp:+1", "");

        assertThat(api.ocultar("fallo con tok-secreto y ACsecreto")).isEqualTo("fallo con *** y ***");
    }

    @Test
    void enviaUnFormularioAMessagesJsonConAutenticacionBasica() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        WhatsAppApi api = new WhatsAppApi("AC123", "token", "whatsapp:+14155238886", "", builder);
        servidor.expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Messages.json"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic QUMxMjM6dG9rZW4="))
                .andExpect(content().contentTypeCompatibleWith("application/x-www-form-urlencoded"))
                .andExpect(content().formData(new org.springframework.util.LinkedMultiValueMap<>(java.util.Map.of(
                        "To", List.of("whatsapp:+51955777888"),
                        "From", List.of("whatsapp:+14155238886"),
                        "Body", List.of("Hola")))))
                .andRespond(withSuccess("{\"sid\":\"SM1\"}", org.springframework.http.MediaType.APPLICATION_JSON));

        api.enviar("51955777888", "Hola", List.of());

        servidor.verify();
    }

    @Test
    void siTwilioRechazaElMensajeElErrorMuestraSuExplicacion() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        WhatsAppApi api = new WhatsAppApi("AC123", "token", "whatsapp:+14155238886", "", builder);
        servidor.expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Messages.json"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .body("{\"code\":21211,\"message\":\"Invalid 'To' Phone Number\"}"));

        assertThatThrownBy(() -> api.enviar("51955777888", "Hola", List.of()))
                .hasMessageContaining("HTTP 400").hasMessageContaining("21211");
    }
}
