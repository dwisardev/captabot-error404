using CaptaBot.Panel.Ayudas;
using CaptaBot.Panel.Servicios;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace CaptaBot.Panel.Controllers;

/// <summary>HU13: estado de la automatización por Telegram y WhatsApp. Solo para el administrador.</summary>
[Authorize(Roles = Sesion.RolAdministrador)]
public sealed class AutomatizacionController(ICaptabotApi api) : Controller
{
    [HttpGet]
    public async Task<IActionResult> Index(CancellationToken ct) => View(await api.EstadoAutomatizacionAsync(ct));

    [HttpPost]
    public async Task<IActionResult> QuitarVendedor(long chatId, CancellationToken ct)
    {
        try
        {
            var quitado = await api.QuitarVendedorAsync(chatId, ct);
            TempData[quitado ? ProspectosController.ClaveExito : ProspectosController.ClaveError] = quitado
                ? "El vendedor ya no recibirá avisos."
                : "Ese vendedor ya no estaba vinculado.";
        }
        catch (ApiException ex) when (ex.EsErrorDelUsuario)
        {
            TempData[ProspectosController.ClaveError] = ex.Message;
        }
        return RedirectToAction(nameof(Index));
    }
}
