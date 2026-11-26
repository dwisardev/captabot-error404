package pe.captabot.api.whatsapp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Seguridad del webhook de WhatsApp: firma X-Twilio-Signature validada contra TWILIO_WEBHOOK_URL. */
class WhatsAppWebhookControllerTest {

    private static final String TOKEN = "auth-token-de-prueba";
    private static final String URL = "https://captabot.ngrok-free.dev/api/whatsapp/webhook";
    private static final Map<String, String> CAMPOS = Map.of(
            "From", "whatsapp:+51955777888", "To", "whatsapp:+14155238886", "Body", "Hola", "MessageSid", "SM1");

    private WhatsAppBot bot;
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        bot = mock(WhatsAppBot.class);
        WhatsAppApi api = new WhatsAppApi("AC123", TOKEN, "whatsapp:+14155238886", URL);
        mvc = MockMvcBuilders.standaloneSetup(new WhatsAppWebhookController(api, bot)).build();
    }

    private static String firma(String token, String url) {
        // Algoritmo documentado de Twilio: HMAC-SHA1 (Base64) de la URL + cada campo (nombre y valor) en orden alfabético
        try {
            StringBuilder datos = new StringBuilder(url);
            new java.util.TreeMap<>(CAMPOS).forEach((k, v) -> datos.append(k).append(v));
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA1");
            mac.init(new javax.crypto.spec.SecretKeySpec(token.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA1"));
            return java.util.Base64.getEncoder().encodeToString(
                    mac.doFinal(datos.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private org.springframework.test.web.servlet.ResultActions enviar(String firma) throws Exception {
        var peticion = post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_FORM_URLENCODED);
        CAMPOS.forEach(peticion::param);
        if (firma != null) {
            peticion.header("X-Twilio-Signature", firma);
        }
        return mvc.perform(peticion);
    }

    @Test
    void aceptaUnMensajeConFirmaValida() throws Exception {
        enviar(firma(TOKEN, URL)).andExpect(status().isOk());

        verify(bot).recibir(CAMPOS);
    }

    @Test
    void validaLaFirmaContraTwilioWebhookUrlAunqueLaPeticionLleguePorOtroHost() throws Exception {
        // El host de la petición (localhost) no importa: la firma se calculó con la URL pública de ngrok
        enviar(firma(TOKEN, URL)).andExpect(status().isOk());
        enviar(firma(TOKEN, "http://localhost/api/whatsapp/webhook")).andExpect(status().isForbidden());
    }

    @Test
    void rechazaUnaFirmaIncorrectaOAusente() throws Exception {
        enviar(firma("otro-token", URL)).andExpect(status().isForbidden());
        enviar("basura").andExpect(status().isForbidden());
        enviar(null).andExpect(status().isForbidden());

        verify(bot, never()).recibir(anyMap());
    }

    @Test
    void yaNoExisteLaVerificacionGetDeMeta() throws Exception {
        mvc.perform(get("/api/whatsapp/webhook").param("hub.mode", "subscribe").param("hub.challenge", "1"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    void sinAuthTokenElWebhookEstaApagado() throws Exception {
        WhatsAppApi apagado = new WhatsAppApi("", "", "whatsapp:+", "");
        MockMvc sinWebhook = MockMvcBuilders.standaloneSetup(new WhatsAppWebhookController(apagado, bot)).build();

        sinWebhook.perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", "x")).andExpect(status().isNotFound());
        assertThat(WhatsAppWebhookController.firmaValida("", URL, CAMPOS, "x")).isFalse();
        verify(bot, never()).recibir(any());
    }

    @Test
    void marcaSiLaFirmaFueValidaParaElRegistro() throws Exception {
        var valida = enviar(firma(TOKEN, URL)).andReturn().getRequest();
        var invalida = enviar("mala").andReturn().getRequest();

        assertThat(valida.getAttribute(RegistroWebhook.FIRMA_VALIDA)).isEqualTo(true);
        assertThat(invalida.getAttribute(RegistroWebhook.FIRMA_VALIDA)).isEqualTo(false);
    }
}
