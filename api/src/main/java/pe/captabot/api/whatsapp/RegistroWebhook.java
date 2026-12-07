package pe.captabot.api.whatsapp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Deja en el log una línea por cada petición que llega al webhook de WhatsApp (o que Twilio envía a otra ruta):
 * método, ruta, Content-Type, User-Agent, si la firma fue válida y el código de respuesta. Nunca registra el
 * cuerpo, la firma ni las credenciales.
 */
@Component
public class RegistroWebhook extends OncePerRequestFilter {

    /** El webhook deja aquí el resultado de validar X-Twilio-Signature (Boolean). */
    static final String FIRMA_VALIDA = "captabot.whatsapp.firmaValida";

    private static final Logger log = LoggerFactory.getLogger(RegistroWebhook.class);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/whatsapp/") && !agente(request).startsWith("Twilio");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } finally {
            Object firma = request.getAttribute(FIRMA_VALIDA);
            log.info("Webhook WhatsApp: {} {} | Content-Type={} | User-Agent={} | firma válida={} | respuesta={}",
                    request.getMethod(), limpiar(request.getRequestURI()), limpiar(request.getContentType()),
                    limpiar(agente(request)), firma == null ? "no evaluada" : firma, response.getStatus());
        }
    }

    private static String agente(HttpServletRequest request) {
        String agente = request.getHeader("User-Agent");
        return agente == null ? "" : agente;
    }

    /** Evita saltos de línea inyectados en el log y recorta lo muy largo. */
    private static String limpiar(String valor) {
        if (valor == null) {
            return "-";
        }
        String limpio = valor.replaceAll("[\\r\\n\\t]", " ");
        return limpio.length() > 120 ? limpio.substring(0, 120) + "…" : limpio;
    }
}
