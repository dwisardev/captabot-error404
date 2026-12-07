package pe.captabot.api.whatsapp;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pe.captabot.api.chat.ConversacionService;
import pe.captabot.api.chat.PreguntasAzure;
import pe.captabot.api.chat.PreguntasLocales;
import pe.captabot.api.modelo.Prospecto;
import pe.captabot.api.servicio.ProspectoService;
import pe.captabot.api.web.ProspectoRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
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
            super("twilio", "AC123", "tok", "whatsapp:+14155238886", "", "", "", "", "", "", org.springframework.web.client.RestClient.builder());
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
        when(prospectos.registrar(any(), any(), any())).thenReturn(new Prospecto());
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
        bot.recibir(msg("e1", "Textiles Vega"));
        bot.recibir(msg("e2", "Comercio"));
        assertThat(whatsapp.ultimo().opciones()).containsExactly(WhatsAppBot.USAR_NUMERO);

        bot.recibir(msg("m4", "1"));
        bot.recibir(msg("e3", "rosa@textiles.pe"));
        bot.recibir(msg("m5", "Plan Básico"));
        bot.recibir(msg("m6", "3000"));
        // El cliente responde con el número de la opción (1 = Esta semana)
        bot.recibir(msg("m7", "1"));
        assertThat(whatsapp.ultimo().texto()).contains("Revise sus datos", "955777888");
        bot.recibir(msg("m8", "1"));

        ArgumentCaptor<ProspectoRequest> datos = ArgumentCaptor.forClass(ProspectoRequest.class);
        verify(prospectos).registrar(datos.capture(), eq(ConversacionService.CANAL_WHATSAPP), eq(CLIENTE));
        assertThat(datos.getValue().telefono()).isEqualTo("955777888");
        assertThat(datos.getValue().urgencia()).isEqualTo("ALTA");
        assertThat(whatsapp.enviados.get(whatsapp.enviados.size() - 2).texto())
                .contains("Rosa, registramos su solicitud", "Código de referencia: CB-");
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
        bot.recibir(msg("e1", "Textiles Vega"));
        bot.recibir(msg("e2", "Comercio"));
        bot.recibir(msg("m4", "1"));
        bot.recibir(msg("e3", "rosa@textiles.pe"));
        bot.recibir(msg("m5", "Plan Básico"));
        bot.recibir(msg("m6", "3000"));

        assertThat(whatsapp.ultimo().texto()).doesNotContain("Revise sus datos");
        assertThat(whatsapp.ultimo().opciones()).isNotEmpty();
    }

    @Test
    void usaElNumeroLocalSiEsPeruano() {
        assertThat(WhatsAppBot.numeroLocal("51955777888")).isEqualTo("955777888");
        assertThat(WhatsAppBot.numeroLocal("5491112345678")).isEqualTo("5491112345678");
    }

    // ------------------------------------------------------------------ formato de Meta (botones y listas)

    private static Map<String, Object> notificacionMeta(Map<String, Object> mensaje) {
        return Map.of("object", "whatsapp_business_account", "entry", List.of(Map.of("changes", List.of(
                Map.of("field", "messages", "value", Map.of("messaging_product", "whatsapp",
                        "messages", List.of(mensaje)))))));
    }

    private static Map<String, Object> textoMeta(String id, String texto) {
        return Map.of("from", CLIENTE, "id", id, "type", "text", "text", Map.of("body", texto));
    }

    private static Map<String, Object> botonMeta(String id, String opcion, String titulo) {
        return Map.of("from", CLIENTE, "id", id, "type", "interactive",
                "interactive", Map.of("type", "button_reply", "button_reply", Map.of("id", opcion, "title", titulo)));
    }

    @Test
    void metaRegistraAlProspectoConBotones() {
        bot.recibirMeta(notificacionMeta(textoMeta("m1", "Quiero cotizar")));
        bot.recibirMeta(notificacionMeta(textoMeta("m2", "Sí, acepto")));
        bot.recibirMeta(notificacionMeta(textoMeta("m3", "Rosa Vega")));
        bot.recibirMeta(notificacionMeta(textoMeta("e1", "Textiles Vega")));
        bot.recibirMeta(notificacionMeta(textoMeta("e2", "Comercio")));
        assertThat(whatsapp.ultimo().opciones()).containsExactly(WhatsAppBot.USAR_NUMERO);

        bot.recibirMeta(notificacionMeta(botonMeta("m4", "op:0", "📱 Usar este número")));
        bot.recibirMeta(notificacionMeta(textoMeta("e3", "rosa@textiles.pe")));
        bot.recibirMeta(notificacionMeta(textoMeta("m5", "Plan Básico")));
        bot.recibirMeta(notificacionMeta(textoMeta("m6", "3000")));
        // La urgencia llega como botón: el id indica la opción
        bot.recibirMeta(notificacionMeta(botonMeta("m7", "op:0", "Esta semana")));
        assertThat(whatsapp.ultimo().texto()).contains("Revise sus datos", "955777888");
        bot.recibirMeta(notificacionMeta(botonMeta("m8", "op:0", "Sí, registrar")));

        ArgumentCaptor<ProspectoRequest> datos = ArgumentCaptor.forClass(ProspectoRequest.class);
        verify(prospectos).registrar(datos.capture(), eq(ConversacionService.CANAL_WHATSAPP), eq(CLIENTE));
        assertThat(datos.getValue().telefono()).isEqualTo("955777888");
        assertThat(datos.getValue().urgencia()).isEqualTo("ALTA");
    }

    @Test
    void metaIgnoraLosMensajesRepetidosYLasNotificacionesSinMensajes() {
        bot.recibirMeta(notificacionMeta(textoMeta("m1", "Hola")));
        bot.recibirMeta(notificacionMeta(textoMeta("m1", "Hola")));
        bot.recibirMeta(Map.of("entry", List.of(Map.of("changes", List.of(Map.of("value",
                Map.of("statuses", List.of(Map.of("id", "s1", "status", "read")))))))));

        assertThat(whatsapp.enviados).hasSize(1);
    }

    @Test
    void metaSoloAtiendeLosMensajesDirigidosAlNumeroDelBot() {
        WhatsAppFalso propio = new WhatsAppFalso() {
            @Override
            String numeroIdMeta() {
                return "111";
            }
        };
        WhatsAppBot filtrado = new WhatsAppBot(propio,
                new ConversacionService(prospectos, new PreguntasAzure("", "", ""), new PreguntasLocales()),
                Runnable::run);

        filtrado.recibirMeta(notificacionPara("222", textoMeta("m1", "Hola")));
        filtrado.recibirMeta(notificacionMeta(textoMeta("m2", "Hola")));
        assertThat(propio.enviados).isEmpty();

        filtrado.recibirMeta(notificacionPara("111", textoMeta("m3", "Hola")));
        assertThat(propio.enviados).hasSize(1);
    }

    private static Map<String, Object> notificacionPara(String numeroId, Map<String, Object> mensaje) {
        return Map.of("entry", List.of(Map.of("changes", List.of(Map.of("value",
                Map.of("metadata", Map.of("phone_number_id", numeroId), "messages", List.of(mensaje)))))));
    }

    @Test
    void metaAvisaQueSoloEntiendeTexto() {
        bot.recibirMeta(notificacionMeta(Map.of("from", CLIENTE, "id", "m9", "type", "image", "image", Map.of("id", "x"))));

        assertThat(whatsapp.ultimo().texto()).isEqualTo(WhatsAppBot.SOLO_TEXTO);
    }
}
