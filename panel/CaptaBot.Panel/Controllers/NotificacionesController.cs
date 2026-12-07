using CaptaBot.Panel.Ayudas;
using CaptaBot.Panel.Modelos;
using CaptaBot.Panel.Servicios;
using Microsoft.AspNetCore.Mvc;

namespace CaptaBot.Panel.Controllers;

/// <summary>
/// Puente para la campana de la cabecera: el navegador consulta aquí cada 20 segundos
/// y el panel pregunta a /api/prospectos/recientes (con la clave de la API, que el navegador no conoce).
/// </summary>
public sealed class NotificacionesController(ICaptabotApi api) : Controller
{
    [HttpGet]
    public async Task<IActionResult> Recientes([FromQuery] long? despuesDe, CancellationToken ct)
    {
        ProspectosRecientes recientes;
        try
        {
            recientes = await api.ProspectosRecientesAsync(despuesDe is > 0 ? despuesDe : null, ct);
        }
        catch (Exception ex) when (ex is HttpRequestException or TaskCanceledException or ApiException)
        {
            // La campana se calla y reintenta en el siguiente ciclo; no debe mostrar una página de error.
            return StatusCode(StatusCodes.Status503ServiceUnavailable, new { error = "La API no respondió" });
        }
        return Json(new
        {
            ultimoId = recientes.UltimoId,
            prospectos = recientes.Prospectos.Select(p => new
            {
                id = p.Id,
                nombre = Presentacion.Nombre(p.Nombre),
                calificacion = p.Calificacion,
                canal = Etiquetas.TextoCanal(p.Canal),
                url = Url.Action("Detalle", "Prospectos", new { id = p.Id })
            })
        });
    }
}
