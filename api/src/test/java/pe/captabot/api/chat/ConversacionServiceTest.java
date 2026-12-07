package pe.captabot.api.chat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pe.captabot.api.modelo.Prospecto;
import pe.captabot.api.servicio.ProspectoService;
import pe.captabot.api.web.ProspectoRequest;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pruebas de la conversación del asistente (HU01, HU02, HU04 y HU05). */
class ConversacionServiceTest {

    private ProspectoService prospectos;
    private ConversacionService chat;

    @BeforeEach
    void preparar() {
        prospectos = mock(ProspectoService.class);
        Prospecto guardado = new Prospecto();
        when(prospectos.registrar(any(), any(), any())).thenReturn(guardado);
        chat = new ConversacionService(prospectos, new PreguntasAzure("", "", ""), new PreguntasLocales());
    }

    @Test
    void saludaYMuestraElMenuAlAbrirElChat() {
        RespuestaChat r = chat.procesar(null, "");

        assertThat(r.sesionId()).isNotBlank();
        assertThat(r.mensajes().get(0)).contains("asistente de CaptaBot");
        assertThat(r.opciones()).containsExactly("Ver cómo funciona", "Ver planes", "Quiero una demo")
                .allSatisfy(o -> assertThat(o.length()).isLessThanOrEqualTo(20));
    }

    @Test
    void capturaLosDatosYRegistraAlProspecto() {
        String s = chat.procesar(null, "").sesionId();

        assertThat(chat.procesar(s, "Quiero cotizar").mensajes().get(0))
                .contains("¿Está de acuerdo?", "Ley 29733", ConversacionService.PRIVACIDAD);
        assertThat(chat.procesar(s, "Sí, acepto").mensajes().get(0)).contains("¿Cuál es su nombre?");
        assertThat(chat.procesar(s, "me llamo maría quispe").mensajes().get(0)).startsWith("Gracias, María.");
        chat.procesar(s, "Bodega Quispe");
        assertThat(chat.procesar(s, "Comercio").pideTelefono()).isTrue();
        chat.procesar(s, "987 654 321");
        assertThat(chat.procesar(s, "maria@bodega.pe").opciones())
                .containsExactly("Básico", "Profesional", "Empresa", "Aún no lo sé");
        chat.procesar(s, "Profesional");
        assertThat(chat.procesar(s, "S/ 6,000").opciones()).contains("Esta semana");
        RespuestaChat resumen = chat.procesar(s, "Esta semana");
        assertThat(resumen.mensajes().get(0)).contains("Revise sus datos", "maría quispe", "Bodega Quispe", "Comercio",
                "987654321", "maria@bodega.pe", "Plan Profesional", "S/ 6,000.00", "Esta semana");
        assertThat(resumen.opciones()).isEqualTo(ConversacionService.CONFIRMAR);
        assertThat(resumen.registrado()).isFalse();
        verify(prospectos, never()).registrar(any(), any(), any());
        RespuestaChat fin = chat.procesar(s, "Sí, registrar");

        assertThat(fin.registrado()).isTrue();
        assertThat(fin.mensajes().get(0)).contains("María, registramos su solicitud", "menos de 24 horas hábiles")
                .containsPattern("Código de referencia: CB-[2-9A-Z]{6}");
        ArgumentCaptor<ProspectoRequest> datos = ArgumentCaptor.forClass(ProspectoRequest.class);
        verify(prospectos).registrar(datos.capture(), eq(ConversacionService.CANAL_WEB), isNull());
        assertThat(datos.getValue().nombre()).isEqualTo("maría quispe");
        assertThat(datos.getValue().telefono()).isEqualTo("987654321");
        assertThat(datos.getValue().servicioInteres()).isEqualTo("Plan Profesional");
        assertThat(datos.getValue().empresa()).isEqualTo("Bodega Quispe");
        assertThat(datos.getValue().rubro()).isEqualTo("Comercio");
        assertThat(datos.getValue().correo()).isEqualTo("maria@bodega.pe");
        assertThat(datos.getValue().presupuesto()).isEqualByComparingTo(new BigDecimal("6000"));
        assertThat(datos.getValue().urgencia()).isEqualTo("ALTA");
    }

    @Test
    void corregirDatosVuelveAPedirElNombreSinRegistrar() {
        String s = llegarAlResumen();

        RespuestaChat r = chat.procesar(s, "Corregir datos");

        assertThat(r.mensajes().get(0)).contains("¿Cuál es su nombre?");
        verify(prospectos, never()).registrar(any(), any(), any());
        assertThat(chat.procesar(s, "Luis Rojas").mensajes().get(0)).startsWith("Gracias, Luis.");
    }

    @Test
    void siNoConfirmaNoRegistraYVuelveAlMenu() {
        String s = llegarAlResumen();

        RespuestaChat r = chat.procesar(s, "No");

        assertThat(r.mensajes().get(0)).contains("no registramos sus datos");
        assertThat(r.opciones()).isEqualTo(ConversacionService.MENU);
        verify(prospectos, never()).registrar(any(), any(), any());
    }

    @Test
    void enElResumenInsisteSiLaRespuestaNoEsClara() {
        String s = llegarAlResumen();

        RespuestaChat r = chat.procesar(s, "mmm");

        assertThat(r.opciones()).isEqualTo(ConversacionService.CONFIRMAR);
        verify(prospectos, never()).registrar(any(), any(), any());
    }

    @Test
    void vuelveAPedirElCelularSiNoTiene9Digitos() {
        String s = llegarAlCelular();

        RespuestaChat r = chat.procesar(s, "12345");

        assertThat(r.mensajes().get(0)).contains("9 dígitos");
        assertThat(chat.procesar(s, "+51 912 345 678").mensajes().get(0)).contains("correo");
    }

    @Test
    void sinConsentimientoNoGuardaNada() {
        String s = chat.procesar(null, "").sesionId();
        chat.procesar(s, "Quiero que me llame un asesor");

        RespuestaChat r = chat.procesar(s, "no");

        assertThat(r.mensajes().get(0)).contains("no guardaremos sus datos");
        verify(prospectos, never()).registrar(any(), any(), any());
    }

    @Test
    void respondeUnaPreguntaFrecuenteYOfreceUnAsesor() {
        String s = chat.procesar(null, "").sesionId();

        RespuestaChat r = chat.procesar(s, "¿Cuál es su horario?");

        assertThat(r.mensajes()).hasSize(2);
        assertThat(r.mensajes().get(0)).contains("lunes a viernes");
        assertThat(r.opciones()).containsExactly("Sí", "No");
        assertThat(chat.procesar(s, "No").opciones()).isEqualTo(ConversacionService.MENU);
    }

    @Test
    void despuesDeUnaRespuestaPuedeAceptarElContacto() {
        String s = chat.procesar(null, "").sesionId();
        chat.procesar(s, "¿Cuánto cuesta?");

        assertThat(chat.procesar(s, "sí").mensajes().get(0)).contains("¿Está de acuerdo?");
    }

    @Test
    void avisaCuandoNoEntiende() {
        String s = chat.procesar(null, "").sesionId();

        assertThat(chat.procesar(s, "¿Venden pizzas?").mensajes().get(0)).isEqualTo(ConversacionService.NO_ENTIENDO);
    }

    @Test
    void usaLaRespuestaDeAzureCuandoEstaConfigurado() {
        PreguntasAzure azure = new PreguntasAzure("", "", "") {
            @Override
            public Optional<String> responder(String pregunta) {
                return Optional.of("Respuesta desde Azure AI Language");
            }
        };
        ConversacionService conAzure = new ConversacionService(prospectos, azure, new PreguntasLocales());
        String s = conAzure.procesar(null, "").sesionId();

        assertThat(conAzure.procesar(s, "¿Cuál es su horario?").mensajes().get(0))
                .isEqualTo("Respuesta desde Azure AI Language");
    }

    @Test
    void escribirMenuReiniciaLaConversacion() {
        String s = llegarAlCelular();

        RespuestaChat r = chat.procesar(s, "menú");

        assertThat(r.opciones()).isEqualTo(ConversacionService.MENU);
        verify(prospectos, never()).registrar(any(), any(), any());
    }

    @Test
    void unaSesionDesconocidaEmpiezaDeNuevo() {
        RespuestaChat r = chat.procesar("sesion-que-no-existe", "hola");

        assertThat(r.sesionId()).isNotEqualTo("sesion-que-no-existe");
        assertThat(r.mensajes().get(0)).contains("asistente de CaptaBot");
    }

    @Test
    void muestraLosPlanesSinPreciosYComoFunciona() {
        String s = chat.procesar(null, "").sesionId();

        RespuestaChat planes = chat.procesar(s, "Ver planes");
        assertThat(planes.mensajes().get(0))
                .contains("Básico", "Profesional ⭐ (recomendado)", "Empresa", "10 preguntas", "30 preguntas",
                        "100 preguntas", "Precio según cotización. Incluye implementación con pago único")
                .containsOnlyOnce("(recomendado)")
                .doesNotContain("S/")
                // WhatsApp recorta el texto con botones a partir de 1024 caracteres
                .hasSizeLessThanOrEqualTo(1024);
        assertThat(planes.mensajes().get(0).split("se facturan aparte, al costo", -1)).hasSize(3);
        assertThat(planes.opciones()).containsExactly("Quiero una demo", "Hablar con asesor");
        assertThat(chat.procesar(s, "Ver cómo funciona").mensajes().get(0)).contains("Ya lo está probando");
        assertThat(chat.procesar(s, "Hablar con asesor").mensajes().get(0)).contains("¿Está de acuerdo?");
    }

    @Test
    void guardaElPlanElegidoConSuNombreCompleto() {
        assertThat(Planes.interes("empresa")).isEqualTo("Plan Empresa");
        assertThat(Planes.interes("Plan Básico")).isEqualTo("Plan Básico");
        assertThat(Planes.interes("Aún no lo sé")).isEqualTo("Plan por definir");
        assertThat(Planes.interes("Algo para mi empresa")).isEqualTo("Algo para mi empresa");
        assertThat(Planes.opciones()).allSatisfy(o -> assertThat(o.length()).isLessThanOrEqualTo(24));
    }

    @Test
    void siPideUnAsesorAMitadDelRegistroNoLoTomaComoDato() {
        String s = llegarAlCelular();

        RespuestaChat r = chat.procesar(s, "asesor");

        assertThat(r.mensajes().get(1)).contains("celular");
        assertThat(r.pideTelefono()).isTrue();
    }

    @Test
    void vuelveAPedirElCorreoSiNoEsValido() {
        String s = llegarAlCelular();
        chat.procesar(s, "912345678");

        assertThat(chat.procesar(s, "ana arroba correo").mensajes().get(0)).contains("Revise el correo");
    }

    @Test
    void usaElNombreDeLaMarcaConfigurado() {
        ConversacionService otra = new ConversacionService(prospectos, new PreguntasAzure("", "", ""),
                new PreguntasLocales(), "MiMarca");

        RespuestaChat r = otra.procesar(null, "");

        assertThat(r.mensajes().get(0)).contains("asistente de MiMarca").doesNotContain("{marca}");
        assertThat(r.marca()).isEqualTo("MiMarca");
    }

    @Test
    void entiendeLaUrgenciaConPalabrasComunes() {
        assertThat(ConversacionService.leerUrgencia("la necesito esta semana")).hasToString("ALTA");
        assertThat(ConversacionService.leerUrgencia("Media: este mes")).hasToString("MEDIA");
        assertThat(ConversacionService.leerUrgencia("solo estoy averiguando")).hasToString("BAJA");
        assertThat(ConversacionService.leerUrgencia("cuando sea")).isNull();
    }

    @Test
    void avisaCuandoEsperaElCelular() {
        String s = chat.procesar(null, "").sesionId();
        chat.procesar(s, "Quiero cotizar");
        chat.procesar(s, "Sí");

        chat.procesar(s, "Ana");
        chat.procesar(s, "Ferretería Ana");
        assertThat(chat.procesar(s, "Comercio").pideTelefono()).isTrue();
        assertThat(chat.procesar(s, "987654321").pideTelefono()).isFalse();
    }

    private String llegarAlCelular() {
        String s = chat.procesar(null, "").sesionId();
        chat.procesar(s, "Quiero cotizar");
        chat.procesar(s, "Sí");
        chat.procesar(s, "Ana");
        chat.procesar(s, "Ferretería Ana");
        chat.procesar(s, "Comercio");
        return s;
    }

    private String llegarAlResumen() {
        String s = llegarAlCelular();
        chat.procesar(s, "912345678");
        chat.procesar(s, "ana@ferreteria.pe");
        chat.procesar(s, "Plan Básico");
        chat.procesar(s, "800");
        chat.procesar(s, "Baja: solo estoy averiguando");
        return s;
    }
}
