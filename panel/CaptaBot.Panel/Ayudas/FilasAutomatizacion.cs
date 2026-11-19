using CaptaBot.Panel.Modelos;

namespace CaptaBot.Panel.Ayudas;

/// <summary>Una fila de la tarjeta «Automatización» del detalle: qué pasó (o pasará) y con qué estilo mostrarlo.</summary>
public sealed record FilaAutomatizacion(string Titulo, string Texto, string Estado);

/// <summary>
/// Arma las tres filas de la tarjeta «Automatización» (HU13) con los datos que ya entrega la API:
/// las fechas de envío del prospecto y los tiempos configurados.
/// </summary>
public static class FilasAutomatizacion
{
    public const string Enviado = "enviado";
    public const string Programado = "programado";
    public const string Pendiente = "pendiente";
    public const string NoAplica = "no-aplica";

    public static IReadOnlyList<FilaAutomatizacion> Crear(Prospecto p, EstadoAutomatizacion? estado, DateTimeOffset ahora) =>
    [
        AvisoAlEquipo(p, estado, ahora),
        Recordatorio(p, estado, ahora),
        SeguimientoAlCliente(p, estado, ahora)
    ];

    public static FilaAutomatizacion AvisoAlEquipo(Prospecto p, EstadoAutomatizacion? estado, DateTimeOffset ahora)
    {
        const string titulo = "Aviso al equipo";
        if (p.AvisoEnviadoEn is { } enviado)
            return new(titulo, "Enviado a las " + Hora(enviado, ahora), Enviado);
        if (estado is null)
            return new(titulo, "Sin información de la automatización", NoAplica);
        if (estado.Vendedores.Count == 0)
            return new(titulo, "Sin vendedores vinculados", NoAplica);
        return new(titulo, "Pendiente de envío", Pendiente);
    }

    public static FilaAutomatizacion Recordatorio(Prospecto p, EstadoAutomatizacion? estado, DateTimeOffset ahora)
    {
        const string titulo = "Recordatorio";
        if (p.RecordatorioEn is { } enviado)
            return new(titulo, "Enviado a las " + Hora(enviado, ahora), Enviado);
        var aplica = p.Etapa == "NUEVO" && p.Calificacion is "CALIENTE" or "TIBIO";
        if (aplica && estado is not null)
            return new(titulo, "Programado para las " + Hora(p.CreadoEn.AddMinutes(estado.RecordatorioMinutos), ahora), Programado);
        return new(titulo, "No aplica", NoAplica);
    }

    public static FilaAutomatizacion SeguimientoAlCliente(Prospecto p, EstadoAutomatizacion? estado, DateTimeOffset ahora)
    {
        const string titulo = "Seguimiento al cliente";
        if (p.SeguimientoClienteEn is { } enviado)
            return new(titulo, "Enviado a las " + Hora(enviado, ahora), Enviado);
        var porBot = p.Canal == "TELEGRAM" || (p.Canal == "WHATSAPP" && estado?.SeguimientoWhatsappDisponible == true);
        if (porBot && estado is not null)
            return new(titulo, "Programado para las " + Hora(p.CreadoEn.AddMinutes(estado.SeguimientoClienteMinutos), ahora), Programado);
        if (p.Canal == "CHAT_WEB")
            return new(titulo, "El vendedor lo contacta por WhatsApp", NoAplica);
        return new(titulo, "No aplica", NoAplica);
    }

    /// <summary>«HH:mm» en hora de Perú; si no es de hoy, agrega el día («dd/MM HH:mm»).</summary>
    public static string Hora(DateTimeOffset fecha, DateTimeOffset ahora)
    {
        var local = fecha.ToOffset(Etiquetas.HoraPeru);
        var hoy = ahora.ToOffset(Etiquetas.HoraPeru).Date;
        var formato = local.Date == hoy ? "HH:mm" : "dd/MM HH:mm";
        return local.ToString(formato, System.Globalization.CultureInfo.InvariantCulture);
    }
}
