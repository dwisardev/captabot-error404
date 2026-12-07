package pe.captabot.api.telegram;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;
import pe.captabot.api.modelo.Prospecto;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Enlaces del botón «Escribir por WhatsApp» de los avisos a ventas. El enlace de WhatsApp lleva el texto ya escrito
 * (el vendedor lo revisa y lo envía). Con CAPTABOT_URL_PUBLICA el botón pasa antes por la API, que marca al
 * prospecto como «Contactado»; ese enlace va firmado con una clave derivada del token del bot.
 */
@Component
public class EnlaceContacto {

    static final String RUTA = "/api/contacto/";

    private final String urlPublica;
    private final byte[] clave;

    private final String marca;

    public EnlaceContacto(String urlPublica, String claveFirma) {
        this(urlPublica, claveFirma, "CaptaBot");
    }

    @Autowired
    public EnlaceContacto(@Value("${captabot.url-publica:}") String urlPublica,
                          @Value("${captabot.telegram.token:}") String claveFirma,
                          @Value("${captabot.marca:CaptaBot}") String marca) {
        this.marca = marca == null || marca.isBlank() ? "CaptaBot" : marca.trim();
        this.urlPublica = urlPublica == null ? "" : urlPublica.trim().replaceAll("/+$", "");
        this.clave = claveFirma == null ? new byte[0] : claveFirma.trim().getBytes(StandardCharsets.UTF_8);
    }

    /** URL del botón: pasa por la API si hay dirección pública; si no, abre WhatsApp directamente. */
    String boton(Prospecto p) {
        if (urlPublica.isEmpty() || clave.length == 0 || p.getId() == null) {
            return whatsapp(p);
        }
        return urlPublica + RUTA + p.getId() + "?firma=" + firma(p.getId());
    }

    /** Enlace wa.me al celular del prospecto, con el mensaje de saludo ya escrito. */
    public String whatsapp(Prospecto p) {
        return "https://wa.me/51" + p.getTelefono() + "?text="
                + UriUtils.encodeQueryParam(texto(p), StandardCharsets.UTF_8).replace("+", "%2B");
    }

    String texto(Prospecto p) {
        String primero = AvisosService.nombre(p.getNombre()).split(" ")[0];
        return "Hola, " + primero + " 👋 Le saluda el equipo de " + marca + ". Recibimos su solicitud sobre "
                + p.getServicioInteres() + ". ¿Tiene un momento para conversar sobre lo que su empresa necesita?";
    }

    public boolean firmaValida(long prospectoId, String firma) {
        return clave.length > 0 && firma != null && MessageDigest.isEqual(
                firma(prospectoId).getBytes(StandardCharsets.UTF_8), firma.getBytes(StandardCharsets.UTF_8));
    }

    String firma(long prospectoId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave, "HmacSHA256"));
            return HexFormat.of().formatHex(
                    mac.doFinal(("contacto:" + prospectoId).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("No se pudo firmar el enlace de contacto", ex);
        }
    }
}
