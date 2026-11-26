package pe.captabot.api.whatsapp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pe.captabot.api.chat.ConversacionService;
import pe.captabot.api.chat.PreguntasAzure;
import pe.captabot.api.chat.PreguntasLocales;
import pe.captabot.api.servicio.ProspectoService;
import pe.captabot.api.web.ProspectoRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** HU02 por WhatsApp: el bot sigue la misma conversación que la página web y Telegram. */
class WhatsAppBotTest {

    private static final String CLIENTE = "51955777888";

    /** Guarda lo que el bot enviaría a WhatsApp, sin conectarse. */
    static class WhatsAppFalso extends WhatsAppApi {
        record Enviado(String para, String texto, List<String> opciones) {
        }

        final List<Enviado> enviados = new ArrayList<>();

        WhatsAppFalso() {
            super("AC123", "tok", "whatsapp:+14155238886", "");
        }

        @Override
        public void enviar(String para, String texto, List<String> opciones) {
            enviados.add(new Enviado(para, texto, opciones));
        }

        Enviado ultimo() {
            return enviados.get(enviados.size() - 1);
        }
    }

    private WhatsAppFalso whatsapp;
    private ProspectoService prospectos;
    private WhatsAppBot bot;

    @BeforeEach
    void preparar() {
        whatsapp = new WhatsAppFalso();
        prospectos = mock(ProspectoService.class);
        ConversacionService chat = new ConversacionService(prospectos, new PreguntasAzure("", "", ""),
                new PreguntasLocales());
        bot = new WhatsAppBot(whatsapp, chat, Runnable::run);
    }

    /** Campos del formulario que envía Twilio al webhook. */
    private static Map<String, String> msg(String sid, String texto) {
        return Map.of("From", "whatsapp:+" + CLIENTE, "To", "whatsapp:+14155238886", "MessageSid", sid, "Body", texto);
    }

    @Test
    void saludaConElMenu() {
        bot.recibir(msg("m1", "Hola"));

        assertThat(whatsapp.ultimo().para()).isEqualTo(CLIENTE);
        assertThat(whatsapp.ultimo().texto()).contains("CaptaBot");
        assertThat(whatsapp.ultimo().opciones()).isEqualTo(ConversacionService.MENU);
    }

    @Test
    void registraAlProspectoConElCanalYElNumeroDeWhatsapp() {
        bot.recibir(msg("m1", "Quiero cotizar"));
        bot.recibir(msg("m2", "Sí, acepto"));
        bot.recibir(msg("m3", "Rosa Vega"));
        assertThat(whatsapp.ultimo().opciones()).containsExactly(WhatsAppBot.USAR_NUMERO);

        bot.recibir(msg("m4", "1"));
        bot.recibir(msg("m5", "Diseño web"));
        bot.recibir(msg("m6", "3000"));
        // El cliente responde con el número de la opción (1 = Alta: esta semana)
        bot.recibir(msg("m7", "1"));
        assertThat(whatsapp.ultimo().texto()).contains("Revisa tus datos", "955777888");
        bot.recibir(msg("m8", "1"));

        ArgumentCaptor<ProspectoRequest> datos = ArgumentCaptor.forClass(ProspectoRequest.class);
        verify(prospectos).registrar(datos.capture(), eq(ConversacionService.CANAL_WHATSAPP), eq(CLIENTE));
        assertThat(datos.getValue().telefono()).isEqualTo("955777888");
        assertThat(datos.getValue().urgencia()).isEqualTo("ALTA");
        assertThat(whatsapp.enviados.get(whatsapp.enviados.size() - 2).texto())
                .startsWith("Gracias, Rosa. Registramos tus datos");
    }

    @Test
    void ignoraLosMensajesRepetidosQueReenviaTwilio() {
        bot.recibir(msg("m1", "Hola"));
        bot.recibir(msg("m1", "Hola"));

        assertThat(whatsapp.enviados).hasSize(1);
    }

    @Test
    void avisaQueSoloEntiendeTexto() {
        bot.recibir(Map.of("From", "whatsapp:+" + CLIENTE, "MessageSid", "m9", "NumMedia", "1", "Body", ""));

        assertThat(whatsapp.ultimo().texto()).isEqualTo(WhatsAppBot.SOLO_TEXTO);
    }

    @Test
    void ignoraLosCamposSinRemitente() {
        bot.recibir(Map.of("MessageSid", "s1", "Body", "Hola"));

        assertThat(whatsapp.enviados).isEmpty();
    }

    @Test
    void elNumeroQueNoEsUnaOpcionSeTrataComoTexto() {
        bot.recibir(msg("m1", "Quiero cotizar"));
        bot.recibir(msg("m2", "Sí, acepto"));
        bot.recibir(msg("m3", "Rosa Vega"));
        bot.recibir(msg("m4", "1"));
        bot.recibir(msg("m5", "Diseño web"));
        bot.recibir(msg("m6", "3000"));

        assertThat(whatsapp.ultimo().texto()).doesNotContain("Revisa tus datos");
        assertThat(whatsapp.ultimo().opciones()).isNotEmpty();
    }

    @Test
    void usaElNumeroLocalSiEsPeruano() {
        assertThat(WhatsAppBot.numeroLocal("51955777888")).isEqualTo("955777888");
        assertThat(WhatsAppBot.numeroLocal("5491112345678")).isEqualTo("5491112345678");
    }
}
