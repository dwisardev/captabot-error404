package pe.captabot.api.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.captabot.api.modelo.Prospecto;
import pe.captabot.api.servicio.SeguimientoService;
import pe.captabot.api.telegram.EnlaceContacto;

import java.net.URI;

/**
 * Botón «Escribir por WhatsApp» del aviso de Telegram: marca al prospecto como «Contactado» y redirige a WhatsApp
 * con el mensaje escrito. No pide la clave de la API porque lo abre el celular del vendedor; solo acepta enlaces
 * firmados por la API.
 */
@RestController
public class ContactoController {

    private final EnlaceContacto enlaces;
    private final SeguimientoService seguimiento;

    public ContactoController(EnlaceContacto enlaces, SeguimientoService seguimiento) {
        this.enlaces = enlaces;
        this.seguimiento = seguimiento;
    }

    @GetMapping("/api/contacto/{id}")
    public ResponseEntity<Void> contactar(@PathVariable long id,
                                          @RequestParam(name = "firma", required = false) String firma,
                                          HttpServletRequest peticion) {
        if (!enlaces.firmaValida(id, firma)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        // HEAD (revisores de enlaces) solo consulta: no cambia la etapa
        Prospecto prospecto = "GET".equals(peticion.getMethod())
                ? seguimiento.marcarContactado(id) : seguimiento.buscar(id);
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .location(URI.create(enlaces.whatsapp(prospecto)))
                .build();
    }
}
