package pe.captabot.api.chat;

import java.util.ArrayList;
import java.util.List;

/**
 * Planes de CaptaBot. Este es el único lugar donde se definen: de aquí salen la respuesta de «Ver planes», las
 * opciones al pedir los datos y las respuestas locales sobre precios y soporte. Son solo textos: el sistema no aplica
 * límites ni cobros. Si cambian, actualicen también asistente/preguntas-frecuentes.md y el .tsv de Azure.
 */
final class Planes {

    /** nombre: máximo 24 caracteres, el límite de una fila de lista en WhatsApp. */
    record Plan(String nombre, boolean recomendado, String incluye, String soporte, boolean metaAparte) {
    }

    static final List<Plan> TODOS = List.of(
            new Plan("Básico", false,
                    "chat web, hasta 10 preguntas frecuentes, registro de prospectos con consentimiento y código de "
                            + "referencia y panel para 1 usuario",
                    "soporte por correo", false),
            new Plan("Profesional", true,
                    "todo lo del Básico, más WhatsApp y Telegram, calificación de prospectos, aviso inmediato al "
                            + "vendedor por Telegram, hasta 30 preguntas frecuentes y 3 usuarios",
                    "soporte por correo y WhatsApp", true),
            new Plan("Empresa", false,
                    "todo lo del Profesional, más seguimiento automático al cliente, recordatorios al vendedor, "
                            + "reportes y exportación a Excel, hasta 100 preguntas frecuentes y 10 usuarios",
                    "soporte prioritario", true));

    static final String SIN_DECIDIR = "Aún no lo sé";
    static final String PRECIO = "Precio según cotización. Incluye implementación con pago único.";
    static final String META_APARTE = "Los mensajes de WhatsApp que cobra Meta se facturan aparte, al costo.";

    private Planes() {
    }

    /** Respuesta de «Ver planes». */
    static String detalle() {
        StringBuilder texto = new StringBuilder("Nuestros planes:\n\n");
        for (Plan p : TODOS) {
            texto.append("• ").append(p.nombre()).append(p.recomendado() ? " ⭐ (recomendado)" : "").append(": ")
                    .append(p.incluye()).append("; ").append(p.soporte()).append('.');
            if (p.metaAparte()) {
                texto.append(' ').append(META_APARTE);
            }
            texto.append("\n\n");
        }
        return texto.append(PRECIO).toString();
    }

    /** Opciones de la pregunta «¿Qué plan le interesa?». */
    static List<String> opciones() {
        List<String> opciones = new ArrayList<>(TODOS.stream().map(Plan::nombre).toList());
        opciones.add(SIN_DECIDIR);
        return List.copyOf(opciones);
    }

    /** Lo que se guarda en el prospecto: «Profesional» → «Plan Profesional». Otro texto se guarda tal cual. */
    static String interes(String respuesta) {
        String limpio = Textos.normalizar(respuesta).replaceFirst("^(el )?plan ", "");
        if (limpio.equals(Textos.normalizar(SIN_DECIDIR))) {
            return "Plan por definir";
        }
        return TODOS.stream()
                .filter(p -> Textos.normalizar(p.nombre()).equals(limpio))
                .map(p -> "Plan " + p.nombre())
                .findFirst()
                .orElse(respuesta);
    }

    static String respuestaPrecios() {
        List<String> nombres = TODOS.stream()
                .map(p -> p.nombre() + (p.recomendado() ? " (recomendado)" : ""))
                .toList();
        return "{marca} tiene tres planes: " + String.join(", ", nombres.subList(0, nombres.size() - 1)) + " y "
                + nombres.get(nombres.size() - 1) + ". " + PRECIO
                + " En Profesional y Empresa, l" + META_APARTE.substring(1);
    }

    static String respuestaSoporte() {
        return "El soporte depende del plan: " + String.join("; ", TODOS.stream()
                .map(p -> p.nombre() + ", " + p.soporte())
                .toList()) + ".";
    }
}
