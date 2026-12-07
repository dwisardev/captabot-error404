namespace CaptaBot.Panel.Modelos;

// Datos tal como los devuelve la API de CaptaBot (JSON en camelCase).

public sealed record Prospecto(
    long Id,
    string Nombre,
    string Telefono,
    string ServicioInteres,
    decimal Presupuesto,
    string Urgencia,
    int Puntaje,
    string Calificacion,
    string Etapa,
    string Canal,
    long? VendedorId,
    DateTimeOffset CreadoEn,
    DateTimeOffset? AvisoEnviadoEn = null,
    DateTimeOffset? RecordatorioEn = null,
    DateTimeOffset? SeguimientoClienteEn = null,
    string? Empresa = null,
    string? Rubro = null,
    string? Correo = null,
    string? Referencia = null);

/// <summary>Una página de resultados. En la API la primera página es la 0.</summary>
public sealed record PaginaResultado<T>(
    IReadOnlyList<T> Contenido,
    int Pagina,
    int Tamano,
    long TotalElementos,
    int TotalPaginas);

public sealed record Usuario(long Id, string Nombre, string Correo, string Rol, bool Activo, DateTimeOffset? CreadoEn);

public sealed record Nota(long Id, string Contenido, long AutorId, string Autor, DateTimeOffset CreadoEn,
    DateTimeOffset? EditadoEn);

public sealed record CambioEtapa(string? EtapaAnterior, string EtapaNueva, long? UsuarioId, string? Usuario,
    DateTimeOffset CambiadoEn);

public sealed record ReporteSemanal(DateOnly Semana, long Total, long Calientes, long Tibios, long Frios);

public sealed record EtapaEmbudo(string Etapa, long Total);

public sealed record TasaConversion(long TotalProspectos, long Ganados, decimal TasaPorcentaje);

/// <summary>Totales para los indicadores de la lista de prospectos (GET /api/prospectos/resumen).</summary>
public sealed record ResumenProspectos(
    long Total,
    IReadOnlyDictionary<string, long> PorCanal,
    IReadOnlyDictionary<string, long> PorCalificacion,
    long CalientesSinContactar,
    long NuevosHoy)
{
    public long DelCanal(string canal) => PorCanal is not null && PorCanal.TryGetValue(canal, out var n) ? n : 0;
}

/// <summary>Prospectos nuevos para la campana (GET /api/prospectos/recientes).</summary>
public sealed record ProspectosRecientes(long UltimoId, IReadOnlyList<Prospecto> Prospectos);

/// <summary>Chat de Telegram de un vendedor que recibe los avisos (HU13).</summary>
public sealed record VendedorAviso(long ChatId, string Nombre, DateTimeOffset VinculadoEn);

public sealed record EnviadosHoy(long Avisos, long Recordatorios, long Seguimientos);

/// <summary>Estado de la automatización por Telegram y WhatsApp (GET /api/automatizacion).</summary>
public sealed record EstadoAutomatizacion(
    string Telegram,
    string Whatsapp,
    string WhatsappWebhook,
    string AvisosVendedores,
    bool CodigoConfigurado,
    int RecordatorioMinutos,
    int SeguimientoClienteMinutos,
    bool SeguimientoWhatsappDisponible,
    IReadOnlyList<VendedorAviso> Vendedores,
    EnviadosHoy EnviadosHoy)
{
    public bool AvisosActivos => AvisosVendedores == "activo";
}

public sealed record UsuarioSolicitud(string Nombre, string Correo, string? Contrasena, string Rol);

/// <summary>Filtros de la lista de prospectos (HU08). La página empieza en 1 en el panel.</summary>
public sealed class FiltroProspectos
{
    public string? Calificacion { get; set; }
    public string? Etapa { get; set; }
    public DateOnly? Desde { get; set; }
    public DateOnly? Hasta { get; set; }
    public int Pagina { get; set; } = 1;

    public bool TieneFiltros => Calificacion is not null || Etapa is not null || Desde is not null || Hasta is not null;
}
