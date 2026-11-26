package pe.captabot.api.whatsapp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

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
        WhatsAppApi api = new WhatsAppApi("twilio", "AC123", TOKEN, "whatsapp:+14155238886", URL, "", "", "", "", "", RestClient.builder());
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
    void conTwilioNoExisteLaVerificacionGetDeMeta() throws Exception {
        mvc.perform(get("/api/whatsapp/webhook").param("hub.mode", "subscribe").param("hub.challenge", "1"))
                .andExpect(status().isNotFound());
    }

    @Test
    void conTwilioUnJsonDeMetaSeRechaza() throws Exception {
        mvc.perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content("{\"entry\":[]}")
                .header("X-Hub-Signature-256", "sha256=00")).andExpect(status().isUnsupportedMediaType());

        verify(bot, never()).recibirMeta(anyMap());
    }

    // ------------------------------------------------------------------ Meta

    private static final String CUERPO_META = "{\"entry\":[]}";

    private MockMvc mvcMeta() {
        WhatsAppApi api = new WhatsAppApi("meta", "", "", "", "", "tok", "999", "v26.0", "verif-123", "secreto-app",
                RestClient.builder());
        return MockMvcBuilders.standaloneSetup(new WhatsAppWebhookController(api, bot)).build();
    }

    private static String firmaMeta(String secreto, String cuerpo) throws Exception {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(secreto.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + java.util.HexFormat.of().formatHex(mac.doFinal(cuerpo.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void metaDevuelveElRetoSiElTokenCoincide() throws Exception {
        mvcMeta().perform(get("/api/whatsapp/webhook").param("hub.mode", "subscribe")
                        .param("hub.verify_token", "verif-123").param("hub.challenge", "98765"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().string("98765"));
        mvcMeta().perform(get("/api/whatsapp/webhook").param("hub.mode", "subscribe")
                        .param("hub.verify_token", "otro").param("hub.challenge", "98765"))
                .andExpect(status().isForbidden());
    }

    @Test
    void metaAceptaUnaNotificacionConFirmaValida() throws Exception {
        mvcMeta().perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(CUERPO_META)
                        .header("X-Hub-Signature-256", firmaMeta("secreto-app", CUERPO_META)))
                .andExpect(status().isOk());

        verify(bot).recibirMeta(anyMap());
    }

    @Test
    void metaRechazaUnaFirmaIncorrectaOAusente() throws Exception {
        mvcMeta().perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(CUERPO_META)
                        .header("X-Hub-Signature-256", firmaMeta("otro", CUERPO_META)))
                .andExpect(status().isUnauthorized());
        mvcMeta().perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(CUERPO_META))
                .andExpect(status().isUnauthorized());

        verify(bot, never()).recibirMeta(anyMap());
    }

    @Test
    void conMetaUnFormularioDeTwilioSeRechaza() throws Exception {
        mvcMeta().perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", "whatsapp:+51955777888")).andExpect(status().isUnsupportedMediaType());

        verify(bot, never()).recibir(anyMap());
    }

    @Test
    void metaSinClaveSecretaElWebhookEstaApagado() throws Exception {
        WhatsAppApi sinSecreto = new WhatsAppApi("meta", "", "", "", "", "tok", "999", "v26.0", "verif-123", "",
                RestClient.builder());
        MockMvc mvcSinSecreto = MockMvcBuilders.standaloneSetup(new WhatsAppWebhookController(sinSecreto, bot)).build();

        mvcSinSecreto.perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_JSON).content(CUERPO_META))
                .andExpect(status().isNotFound());
        assertThat(WhatsAppWebhookController.firmaMetaValida(new byte[0], CUERPO_META.getBytes(), "sha256=00")).isFalse();
    }

    @Test
    void sinAuthTokenElWebhookEstaApagado() throws Exception {
        WhatsAppApi apagado = new WhatsAppApi("twilio", "", "", "whatsapp:+", "", "", "", "", "", "", RestClient.builder());
        MockMvc sinWebhook = MockMvcBuilders.standaloneSetup(new WhatsAppWebhookController(apagado, bot)).build();

        sinWebhook.perform(post("/api/whatsapp/webhook").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("From", "x")).andExpect(status().isNotFound());
        assertThat(WhatsAppWebhookController.firmaTwilioValida("", URL, CAMPOS, "x")).isFalse();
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
