package pe.captabot.api.whatsapp;

import org.junit.jupiter.api.Test;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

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

    private static WhatsAppApi twilio() {
        return twilio(RestClient.builder());
    }

    private static WhatsAppApi twilio(RestClient.Builder builder) {
        return new WhatsAppApi("twilio", "AC123", "token", "whatsapp:+14155238886", "", "", "", "", "", "", builder);
    }

    private static WhatsAppApi meta(RestClient.Builder builder) {
        return new WhatsAppApi("meta", "", "", "", "", "tok-123", "999", "v26.0", "verif", "secreto", builder);
    }

    @Test
    void sinOpcionesEnviaSoloElTexto() {
        assertThat(WhatsAppApi.cuerpoTwilio("Hola", List.of())).isEqualTo("Hola");
    }

    @Test
    void numeraLasOpciones() {
        String cuerpo = WhatsAppApi.cuerpoTwilio("¿En qué te ayudo?", List.of("Quiero cotizar", "Ver servicios"));

        assertThat(cuerpo).startsWith("¿En qué te ayudo?").endsWith("1. Quiero cotizar\n2. Ver servicios");
    }

    @Test
    void recortaLosTextosMuyLargos() {
        assertThat(WhatsAppApi.cuerpoTwilio("x".repeat(3000), List.of())).hasSize(WhatsAppApi.MAX_TEXTO_TWILIO).endsWith("…");
    }

    @Test
    void normalizaElNumeroConElPrefijoDeTwilio() {
        assertThat(WhatsAppApi.normalizarNumeroTwilio("51955777888")).isEqualTo("whatsapp:+51955777888");
        assertThat(WhatsAppApi.normalizarNumeroTwilio("whatsapp:+51955777888")).isEqualTo("whatsapp:+51955777888");
        assertThat(WhatsAppApi.soloDigitos("whatsapp:+51955777888")).isEqualTo("51955777888");
    }

    @Test
    void enviaPorLaApiRestConElNumeroDelSandbox() {
        record Llamada(String para, String cuerpo) {
        }
        java.util.List<Llamada> llamadas = new java.util.ArrayList<>();
        WhatsAppApi api = new WhatsAppApi("twilio", "AC123", "token", "whatsapp:+14155238886", "", "", "", "", "", "",
                RestClient.builder()) {
            @Override
            void crearTwilio(String para, String cuerpo) {
                llamadas.add(new Llamada(para, cuerpo));
            }
        };

        api.enviar("51955777888", "Hola", List.of("Sí"));

        assertThat(llamadas).containsExactly(new Llamada("whatsapp:+51955777888", "Hola\n\nResponde con el número o escribe tu respuesta:\n1. Sí"));
        assertThat(api.estaConfigurado()).isTrue();
    }

    @Test
    void sinCredencialesNoEnvia() {
        WhatsAppApi api = new WhatsAppApi("twilio", "", "", "whatsapp:+", "", "", "", "", "", "", RestClient.builder()) {
            @Override
            void crearTwilio(String para, String cuerpo) {
                throw new AssertionError("no debe enviar");
            }
        };

        api.enviar("51955777888", "Hola", List.of());

        assertThat(api.estaConfigurado()).isFalse();
    }

    @Test
    void ocultaLasCredencialesDelLog() {
        WhatsAppApi api = new WhatsAppApi("twilio", "ACsecreto", "tok-secreto", "whatsapp:+1", "", "tok-meta", "9", "", "", "", RestClient.builder());

        assertThat(api.ocultar("fallo con tok-secreto, ACsecreto y tok-meta")).isEqualTo("fallo con ***, *** y ***");
    }

    @Test
    void enviaUnFormularioAMessagesJsonConAutenticacionBasica() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        WhatsAppApi api = twilio(builder);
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
        WhatsAppApi api = twilio(builder);
        servidor.expect(requestTo("https://api.twilio.com/2010-04-01/Accounts/AC123/Messages.json"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .body("{\"code\":21211,\"message\":\"Invalid 'To' Phone Number\"}"));

        assertThatThrownBy(() -> api.enviar("51955777888", "Hola", List.of()))
                .hasMessageContaining("HTTP 400").hasMessageContaining("21211");
    }

    // ------------------------------------------------------------------ Meta

    @Test
    void metaHastaTresOpcionesCortasSonBotones() {
        Map<String, Object> cuerpo = WhatsAppApi.cuerpoMeta("51955777888", "¿Los registro?",
                List.of("Sí, registrar", "Corregir datos"));

        assertThat(cuerpo).containsEntry("type", "interactive");
        String interactivo = cuerpo.get("interactive").toString();
        assertThat(interactivo).contains("type=button", "id=op:0", "title=Sí, registrar", "id=op:1");
    }

    @Test
    void metaOpcionesLargasSonUnaListaConTitulosRecortados() {
        Map<String, Object> cuerpo = WhatsAppApi.cuerpoMeta("51955777888", "¿Qué urgencia?",
                List.of("Alta: esta semana", "Media: este mes", "Baja: solo estoy averiguando"));

        String interactivo = cuerpo.get("interactive").toString();
        assertThat(interactivo).contains("type=list", "button=Ver opciones", "title=Alta: esta semana",
                "title=Baja: solo estoy averig…", "description=Baja: solo estoy averiguando");
    }

    @Test
    void metaSinOpcionesOConMasDeDiezVaComoTexto() {
        assertThat(WhatsAppApi.cuerpoMeta("51955777888", "Hola", List.of())).containsEntry("type", "text");
        List<String> once = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");

        Map<String, Object> cuerpo = WhatsAppApi.cuerpoMeta("51955777888", "Elige", once);

        assertThat(cuerpo).containsEntry("type", "text");
        assertThat(cuerpo.get("text").toString()).contains("1. 1", "11. 11");
    }

    @Test
    void metaPublicaEnLaGraphApiConElToken() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        WhatsAppApi api = meta(builder);
        servidor.expect(requestTo("https://graph.facebook.com/v26.0/999/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer tok-123"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                        .jsonPath("$.messaging_product").value("whatsapp"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers
                        .jsonPath("$.to").value("51955777888"))
                .andRespond(withSuccess());

        api.enviar("whatsapp:+51955777888", "Hola", List.of());

        servidor.verify();
        assertThat(api.proveedor()).isEqualTo(WhatsAppApi.Proveedor.META);
        assertThat(api.ocultar("error con tok-123")).isEqualTo("error con ***");
    }

    // ------------------------------------------------------------------ proveedor activo

    @Test
    void soloUnProveedorEstaActivoALaVez() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        // Meta elegido, con credenciales de Twilio también presentes: no se envía nada a Twilio
        WhatsAppApi api = new WhatsAppApi("meta", "AC123", "token", "whatsapp:+14155238886", "", "", "", "", "v", "s", builder);

        api.enviar("51955777888", "Hola", List.of());

        servidor.verify();
        assertThat(api.estaConfigurado()).isFalse();
        assertThat(api.webhookActivo()).isTrue();
    }

    @Test
    void unProveedorDesconocidoApagaElCanal() {
        WhatsAppApi api = new WhatsAppApi("whatsapp-web", "AC123", "token", "whatsapp:+1", "", "tok", "9", "", "v", "s",
                RestClient.builder());

        assertThat(api.proveedor()).isEqualTo(WhatsAppApi.Proveedor.NINGUNO);
        assertThat(api.estaConfigurado()).isFalse();
        assertThat(api.webhookActivo()).isFalse();
    }

    @Test
    void sinProveedorSeUsaTwilio() {
        WhatsAppApi api = new WhatsAppApi("", "AC123", "token", "whatsapp:+1", "", "", "", "", "", "", RestClient.builder());

        assertThat(api.proveedor()).isEqualTo(WhatsAppApi.Proveedor.TWILIO);
    }
}
