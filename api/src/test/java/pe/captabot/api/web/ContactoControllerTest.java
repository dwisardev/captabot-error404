package pe.captabot.api.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import pe.captabot.api.modelo.Prospecto;
import pe.captabot.api.servicio.SeguimientoService;
import pe.captabot.api.telegram.EnlaceContacto;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** El botón del aviso de Telegram marca «Contactado» y abre WhatsApp con el mensaje escrito. */
class ContactoControllerTest {

    private final EnlaceContacto enlaces = new EnlaceContacto("https://ejemplo.test/", "token");
    private SeguimientoService seguimiento;
    private ContactoController controlador;
    private Prospecto prospecto;

    @BeforeEach
    void preparar() {
        seguimiento = mock(SeguimientoService.class);
        controlador = new ContactoController(enlaces, seguimiento);
        prospecto = new Prospecto();
        prospecto.setId(5L);
        prospecto.setNombre("rosa vega");
        prospecto.setTelefono("945123678");
        prospecto.setServicioInteres("Diseño web");
    }

    private static String firma(long id) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec("token".getBytes(), "HmacSHA256"));
            return java.util.HexFormat.of().formatHex(mac.doFinal(("contacto:" + id).getBytes()));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Test
    void conFirmaValidaMarcaContactadoYRedirigeAWhatsapp() {
        when(seguimiento.marcarContactado(5L)).thenReturn(prospecto);

        var respuesta = controlador.contactar(5L, firma(5), new MockHttpServletRequest("GET", "/api/contacto/5"));

        assertThat(respuesta.getStatusCode().value()).isEqualTo(302);
        URI destino = respuesta.getHeaders().getLocation();
        assertThat(destino.toString()).startsWith("https://wa.me/51945123678?text=");
        assertThat(destino.getQuery()).contains("Hola, Rosa", "Diseño web");
        verify(seguimiento).marcarContactado(5L);
    }

    @Test
    void sinFirmaValidaNoCambiaNada() {
        for (String mala : new String[]{null, "", "abc", firma(6)}) {
            var respuesta = controlador.contactar(5L, mala, new MockHttpServletRequest("GET", "/api/contacto/5"));
            assertThat(respuesta.getStatusCode().value()).isEqualTo(403);
        }
        assertThat(enlaces.firmaValida(5L, firma(5))).isTrue();
        verifyNoInteractions(seguimiento);
    }

    @Test
    void unaConsultaHeadNoCambiaLaEtapa() {
        when(seguimiento.buscar(5L)).thenReturn(prospecto);

        controlador.contactar(5L, firma(5), new MockHttpServletRequest("HEAD", "/api/contacto/5"));

        verify(seguimiento).buscar(5L);
        org.mockito.Mockito.verify(seguimiento, org.mockito.Mockito.never()).marcarContactado(5L);
    }
}
