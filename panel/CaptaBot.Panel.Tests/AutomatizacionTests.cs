using System.Net;
using System.Net.Http.Json;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using CaptaBot.Panel.Ayudas;
using CaptaBot.Panel.Controllers;
using CaptaBot.Panel.Modelos;
using CaptaBot.Panel.Servicios;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Options;

namespace CaptaBot.Panel.Tests;

/// <summary>Los métodos nuevos del cliente (HU13) llaman bien a la API y leen sus respuestas.</summary>
public class AutomatizacionClienteTests
{
    private static CaptabotApiClient Cliente(ManejadorFalso manejador) =>
        new(new HttpClient(manejador),
            Options.Create(new CaptabotApiOptions { UrlBase = "http://api.prueba", ClaveApi = "clave-secreta" }));

    private static HttpResponseMessage Json(HttpStatusCode estado, string json) =>
        new(estado) { Content = new StringContent(json, Encoding.UTF8, "application/json") };

    [Fact]
    public async Task ResumenProspectos_LeeLosTotalesYLosCanales()
    {
        var manejador = new ManejadorFalso(_ => Json(HttpStatusCode.OK, """
            {"total":11,"porCanal":{"CHAT_WEB":8,"TELEGRAM":2,"WHATSAPP":1},
             "porCalificacion":{"CALIENTE":5,"TIBIO":3,"FRIO":3},"calientesSinContactar":4,"nuevosHoy":2}
            """));

        var resumen = await Cliente(manejador).ResumenProspectosAsync();

        var solicitud = Assert.Single(manejador.Solicitudes);
        Assert.Equal("http://api.prueba/api/prospectos/resumen", solicitud.RequestUri!.ToString());
        Assert.Equal("clave-secreta", solicitud.Headers.GetValues(CaptabotApiClient.CabeceraClave).Single());
        Assert.Equal(11, resumen.Total);
        Assert.Equal(4, resumen.CalientesSinContactar);
        Assert.Equal(2, resumen.NuevosHoy);
        Assert.Equal(2, resumen.DelCanal("TELEGRAM"));
        Assert.Equal(1, resumen.DelCanal("WHATSAPP"));
        Assert.Equal(0, resumen.DelCanal("OTRO"));
        Assert.Equal(5, resumen.PorCalificacion["CALIENTE"]);
    }

    [Fact]
    public async Task ProspectosRecientes_SinDespuesDe_NoEnviaElParametro()
    {
        var manejador = new ManejadorFalso(_ => Json(HttpStatusCode.OK, """{"ultimoId":42,"prospectos":[]}"""));

        var recientes = await Cliente(manejador).ProspectosRecientesAsync(null);

        Assert.Equal("http://api.prueba/api/prospectos/recientes", manejador.Solicitudes[0].RequestUri!.ToString());
        Assert.Equal(42, recientes.UltimoId);
        Assert.Empty(recientes.Prospectos);
    }

    [Fact]
    public async Task ProspectosRecientes_ConDespuesDe_LeeLosProspectosYSusFechasDeAutomatizacion()
    {
        var manejador = new ManejadorFalso(_ => Json(HttpStatusCode.OK, """
            {"ultimoId":44,"prospectos":[{"id":43,"nombre":"Rosa","telefono":"934567812","servicioInteres":"Diseño web",
              "presupuesto":3000,"urgencia":"ALTA","puntaje":85,"calificacion":"CALIENTE","etapa":"NUEVO",
              "canal":"WHATSAPP","vendedorId":null,"creadoEn":"2026-11-18T15:00:00Z",
              "avisoEnviadoEn":"2026-11-18T15:00:02Z","recordatorioEn":null,"seguimientoClienteEn":null}]}
            """));

        var recientes = await Cliente(manejador).ProspectosRecientesAsync(40);

        Assert.Equal("http://api.prueba/api/prospectos/recientes?despuesDe=40", manejador.Solicitudes[0].RequestUri!.ToString());
        var prospecto = Assert.Single(recientes.Prospectos);
        Assert.Equal("WHATSAPP", prospecto.Canal);
        Assert.NotNull(prospecto.AvisoEnviadoEn);
        Assert.Null(prospecto.RecordatorioEn);
        Assert.Null(prospecto.SeguimientoClienteEn);
    }

    [Fact]
    public async Task Prospecto_SinLosCamposDeAutomatizacion_SigueLeyendose()
    {
        var manejador = new ManejadorFalso(_ => Json(HttpStatusCode.OK, """
            {"id":1,"nombre":"Ana","telefono":"987654321","servicioInteres":"Web","presupuesto":1,"urgencia":"BAJA",
             "puntaje":10,"calificacion":"FRIO","etapa":"NUEVO","canal":"CHAT_WEB","vendedorId":null,
             "creadoEn":"2026-11-18T15:00:00Z"}
            """));

        var prospecto = await Cliente(manejador).ObtenerProspectoAsync(1);

        Assert.NotNull(prospecto);
        Assert.Null(prospecto.AvisoEnviadoEn);
    }

    [Fact]
    public async Task EstadoAutomatizacion_LeeLosCanalesLosTiemposYLosVendedores()
    {
        var manejador = new ManejadorFalso(_ => Json(HttpStatusCode.OK, """
            {"telegram":"activo","whatsapp":"apagado","whatsappWebhook":"apagado","avisosVendedores":"activo",
             "codigoConfigurado":true,"recordatorioMinutos":1,"seguimientoClienteMinutos":2,
             "seguimientoWhatsappDisponible":false,
             "vendedores":[{"chatId":555,"nombre":"ana ruiz","vinculadoEn":"2026-11-18T14:00:00Z"}],
             "enviadosHoy":{"avisos":3,"recordatorios":1,"seguimientos":0}}
            """));

        var estado = await Cliente(manejador).EstadoAutomatizacionAsync();

        Assert.Equal("http://api.prueba/api/automatizacion", manejador.Solicitudes[0].RequestUri!.ToString());
        Assert.True(estado.AvisosActivos);
        Assert.Equal("apagado", estado.Whatsapp);
        Assert.Equal(1, estado.RecordatorioMinutos);
        Assert.Equal(2, estado.SeguimientoClienteMinutos);
        var vendedor = Assert.Single(estado.Vendedores);
        Assert.Equal(555, vendedor.ChatId);
        Assert.Equal(3, estado.EnviadosHoy.Avisos);
    }

    [Fact]
    public async Task QuitarVendedor_Con204_DevuelveTrueYUsaDelete()
    {
        var manejador = new ManejadorFalso(_ => new HttpResponseMessage(HttpStatusCode.NoContent));

        var quitado = await Cliente(manejador).QuitarVendedorAsync(555);

        Assert.True(quitado);
        var solicitud = Assert.Single(manejador.Solicitudes);
        Assert.Equal(HttpMethod.Delete, solicitud.Method);
        Assert.Equal("http://api.prueba/api/automatizacion/vendedores/555", solicitud.RequestUri!.ToString());
        Assert.Equal("clave-secreta", solicitud.Headers.GetValues(CaptabotApiClient.CabeceraClave).Single());
    }

    [Fact]
    public async Task QuitarVendedor_Con404_DevuelveFalse()
    {
        var manejador = new ManejadorFalso(_ => new HttpResponseMessage(HttpStatusCode.NotFound));

        Assert.False(await Cliente(manejador).QuitarVendedorAsync(999));
    }

    [Fact]
    public async Task QuitarVendedor_ConUnErrorDeLaApi_LanzaApiException()
    {
        var manejador = new ManejadorFalso(_ => Json(HttpStatusCode.Unauthorized, """{"error":"Falta la clave de la API"}"""));

        var error = await Assert.ThrowsAsync<ApiException>(() => Cliente(manejador).QuitarVendedorAsync(555));

        Assert.Equal("Falta la clave de la API", error.Message);
    }
}

/// <summary>La tarjeta «Automatización» del detalle explica qué pasó o qué pasará con cada aviso.</summary>
public class FilasAutomatizacionTests
{
    private static readonly DateTimeOffset Ahora = new(2026, 11, 18, 20, 30, 0, TimeSpan.Zero); // 15:30 en Perú

    private static Prospecto Prospecto(string canal = "CHAT_WEB", string calificacion = "CALIENTE", string etapa = "NUEVO",
        DateTimeOffset? aviso = null, DateTimeOffset? recordatorio = null, DateTimeOffset? seguimiento = null) =>
        new(1, "Rosa Huamán", "934567812", "Diseño web", 3000m, "ALTA", 85, calificacion, etapa, canal, null,
            Ahora.AddMinutes(-5), aviso, recordatorio, seguimiento);

    private static EstadoAutomatizacion Estado(int vendedores = 1, bool whatsappSeguimiento = false) =>
        ApiFalsa.EstadoDePrueba(Enumerable.Range(1, vendedores)
            .Select(i => new VendedorAviso(i, "Ana", Ahora)).ToArray()) with { SeguimientoWhatsappDisponible = whatsappSeguimiento };

    [Fact]
    public void Aviso_Enviado_MuestraLaHoraEnHoraDePeru()
    {
        var fila = FilasAutomatizacion.AvisoAlEquipo(Prospecto(aviso: Ahora.AddMinutes(-4)), Estado(), Ahora);

        Assert.Equal("Enviado a las 15:26", fila.Texto);
        Assert.Equal(FilasAutomatizacion.Enviado, fila.Estado);
    }

    [Fact]
    public void Aviso_SinVendedores_LoDice()
    {
        var fila = FilasAutomatizacion.AvisoAlEquipo(Prospecto(), Estado(vendedores: 0), Ahora);

        Assert.Equal("Sin vendedores vinculados", fila.Texto);
    }

    [Fact]
    public void Aviso_ConVendedoresPeroSinEnviar_EstaPendiente()
    {
        var fila = FilasAutomatizacion.AvisoAlEquipo(Prospecto(), Estado(), Ahora);

        Assert.Equal(FilasAutomatizacion.Pendiente, fila.Estado);
    }

    [Theory]
    [InlineData("CALIENTE")]
    [InlineData("TIBIO")]
    public void Recordatorio_CalienteOTibioEnNuevo_EstaProgramadoConLosMinutosConfigurados(string calificacion)
    {
        var fila = FilasAutomatizacion.Recordatorio(Prospecto(calificacion: calificacion), Estado(), Ahora);

        // creado a las 15:25 + 1 minuto
        Assert.Equal("Programado para las 15:26", fila.Texto);
        Assert.Equal(FilasAutomatizacion.Programado, fila.Estado);
    }

    [Fact]
    public void Recordatorio_Enviado_MuestraLaHora()
    {
        var fila = FilasAutomatizacion.Recordatorio(Prospecto(recordatorio: Ahora.AddMinutes(-3)), Estado(), Ahora);

        Assert.Equal("Enviado a las 15:27", fila.Texto);
    }

    [Theory]
    [InlineData("FRIO", "NUEVO")]
    [InlineData("CALIENTE", "CONTACTADO")]
    public void Recordatorio_FrioOYaContactado_NoAplica(string calificacion, string etapa)
    {
        var fila = FilasAutomatizacion.Recordatorio(Prospecto(calificacion: calificacion, etapa: etapa), Estado(), Ahora);

        Assert.Equal("No aplica", fila.Texto);
        Assert.Equal(FilasAutomatizacion.NoAplica, fila.Estado);
    }

    [Fact]
    public void Seguimiento_PorTelegram_EstaProgramado()
    {
        var fila = FilasAutomatizacion.SeguimientoAlCliente(Prospecto(canal: "TELEGRAM"), Estado(), Ahora);

        Assert.Equal("Programado para las 15:27", fila.Texto); // 15:25 + 2 minutos
    }

    [Fact]
    public void Seguimiento_PorWhatsApp_DependeDeQueEsteDisponible()
    {
        var conSeguimiento = FilasAutomatizacion.SeguimientoAlCliente(Prospecto(canal: "WHATSAPP"), Estado(whatsappSeguimiento: true), Ahora);
        var sinSeguimiento = FilasAutomatizacion.SeguimientoAlCliente(Prospecto(canal: "WHATSAPP"), Estado(whatsappSeguimiento: false), Ahora);

        Assert.Equal(FilasAutomatizacion.Programado, conSeguimiento.Estado);
        Assert.Equal(FilasAutomatizacion.NoAplica, sinSeguimiento.Estado);
    }

    [Fact]
    public void Seguimiento_PorElChatWeb_ElVendedorLoContactaPorWhatsApp()
    {
        var fila = FilasAutomatizacion.SeguimientoAlCliente(Prospecto(canal: "CHAT_WEB"), Estado(), Ahora);

        Assert.Equal("El vendedor lo contacta por WhatsApp", fila.Texto);
    }

    [Fact]
    public void Seguimiento_Enviado_MuestraLaHora()
    {
        var fila = FilasAutomatizacion.SeguimientoAlCliente(Prospecto(canal: "TELEGRAM", seguimiento: Ahora.AddMinutes(-1)), Estado(), Ahora);

        Assert.Equal("Enviado a las 15:29", fila.Texto);
    }

    [Fact]
    public void LaHoraDeOtroDia_IncluyeLaFecha()
    {
        Assert.Equal("17/11 17:30", FilasAutomatizacion.Hora(Ahora.AddDays(-1).AddHours(2), Ahora));
    }

    [Fact]
    public void SinEstadoDeLaAutomatizacion_NoSeRompe()
    {
        var filas = FilasAutomatizacion.Crear(Prospecto(canal: "TELEGRAM"), null, Ahora);

        Assert.Equal(3, filas.Count);
        Assert.All(filas, f => Assert.Equal(FilasAutomatizacion.NoAplica, f.Estado));
    }
}

public class AutomatizacionControllerTests
{
    [Fact]
    public void LaPaginaEsSoloParaElAdministrador()
    {
        var atributo = typeof(AutomatizacionController).GetCustomAttributes(typeof(AuthorizeAttribute), true)
            .Cast<AuthorizeAttribute>().Single();

        Assert.Equal(Sesion.RolAdministrador, atributo.Roles);
    }

    [Fact]
    public async Task Index_MuestraElEstadoQueDevuelveLaApi()
    {
        var api = new ApiFalsa();
        var controlador = Preparar.ConSesion(new AutomatizacionController(api), rol: "ADMINISTRADOR");

        var resultado = await controlador.Index(default);

        var vista = Assert.IsType<ViewResult>(resultado);
        Assert.Same(api.Estado, vista.Model);
    }

    [Fact]
    public async Task QuitarVendedor_LlamaALaApiYConfirma()
    {
        var api = new ApiFalsa { ResultadoDeQuitar = true };
        var controlador = Preparar.ConSesion(new AutomatizacionController(api), rol: "ADMINISTRADOR");

        var resultado = await controlador.QuitarVendedor(555, default);

        Assert.Equal([555L], api.VendedoresQuitados);
        Assert.NotNull(controlador.TempData[ProspectosController.ClaveExito]);
        Assert.Equal(nameof(AutomatizacionController.Index), Assert.IsType<RedirectToActionResult>(resultado).ActionName);
    }

    [Fact]
    public async Task QuitarVendedor_QueYaNoEstaba_AvisaSinFallar()
    {
        var api = new ApiFalsa { ResultadoDeQuitar = false };
        var controlador = Preparar.ConSesion(new AutomatizacionController(api), rol: "ADMINISTRADOR");

        await controlador.QuitarVendedor(999, default);

        Assert.NotNull(controlador.TempData[ProspectosController.ClaveError]);
        Assert.Null(controlador.TempData[ProspectosController.ClaveExito]);
    }

    [Fact]
    public async Task QuitarVendedor_ConUnErrorDeLaApi_MuestraElMensaje()
    {
        var api = new ApiFalsa
        {
            ErrorAlQuitar = new ApiException(HttpStatusCode.BadRequest, "Falta la clave de la API", new Dictionary<string, string>())
        };
        var controlador = Preparar.ConSesion(new AutomatizacionController(api), rol: "ADMINISTRADOR");

        await controlador.QuitarVendedor(1, default);

        Assert.Equal("Falta la clave de la API", controlador.TempData[ProspectosController.ClaveError]);
    }
}

public class NotificacionesControllerTests
{
    [Fact]
    public async Task Recientes_PasaElUltimoIdYDevuelveLosDatosMinimosParaLaCampana()
    {
        var api = new ApiFalsa
        {
            Recientes = new ProspectosRecientes(8, [new Prospecto(8, "rosa huamán", "934567812", "Web", 1m, "ALTA", 85,
                "CALIENTE", "NUEVO", "TELEGRAM", null, DateTimeOffset.UtcNow)])
        };
        var controlador = Preparar.ConSesion(new NotificacionesController(api));
        controlador.Url = new UrlFalsa();

        var resultado = await controlador.Recientes(5, default);

        Assert.Equal(5, api.UltimoDespuesDe);
        var json = JsonSerializer.Serialize(Assert.IsType<JsonResult>(resultado).Value, new JsonSerializerOptions(JsonSerializerDefaults.Web));
        using var documento = JsonDocument.Parse(json);
        Assert.Equal(8, documento.RootElement.GetProperty("ultimoId").GetInt64());
        var prospecto = documento.RootElement.GetProperty("prospectos")[0];
        Assert.Equal("Rosa Huamán", prospecto.GetProperty("nombre").GetString());
        Assert.Equal("CALIENTE", prospecto.GetProperty("calificacion").GetString());
        Assert.Equal("Telegram", prospecto.GetProperty("canal").GetString());
        Assert.Equal("/Prospectos/Detalle/8", prospecto.GetProperty("url").GetString());
        // No expone el teléfono ni otros datos del cliente
        Assert.False(prospecto.TryGetProperty("telefono", out _));
    }

    [Fact]
    public async Task Recientes_SinParametro_PideSoloElUltimoId()
    {
        var api = new ApiFalsa();
        var controlador = Preparar.ConSesion(new NotificacionesController(api));
        controlador.Url = new UrlFalsa();

        await controlador.Recientes(null, default);

        Assert.Null(api.UltimoDespuesDe);
    }

    [Fact]
    public async Task Recientes_CuandoLaApiFalla_ResponderConUn503EnJson()
    {
        var api = new ApiFalsa { ErrorAlPedirRecientes = new HttpRequestException("sin conexión") };
        var controlador = Preparar.ConSesion(new NotificacionesController(api));

        var resultado = await controlador.Recientes(1, default);

        var objeto = Assert.IsType<ObjectResult>(resultado);
        Assert.Equal(503, objeto.StatusCode);
    }

    private sealed class UrlFalsa : IUrlHelper
    {
        public ActionContext ActionContext { get; } = new();
        public string? Action(Microsoft.AspNetCore.Mvc.Routing.UrlActionContext c) =>
            "/" + c.Controller + "/" + c.Action + "/" + c.Values?.GetType().GetProperty("id")?.GetValue(c.Values);
        public string? Content(string? contentPath) => contentPath;
        public bool IsLocalUrl(string? url) => true;
        public string? RouteUrl(Microsoft.AspNetCore.Mvc.Routing.UrlRouteContext routeContext) => null;
        public string? Link(string? routeName, object? values) => null;
    }
}

/// <summary>Con la aplicación completa: quién puede abrir la página y cómo se ve para cada rol.</summary>
public class AutomatizacionPaginaTests(WebApplicationFactory<Program> fabrica) : IClassFixture<WebApplicationFactory<Program>>
{
    private HttpClient ClienteCon(ApiFalsa api) => fabrica
        .WithWebHostBuilder(b => b.ConfigureServices(s => s.AddSingleton<ICaptabotApi>(api)))
        .CreateClient(new WebApplicationFactoryClientOptions { AllowAutoRedirect = false });

    private static async Task IniciarSesion(HttpClient cliente, string rol)
    {
        var login = await cliente.GetStringAsync("/Cuenta/Login");
        var token = Regex.Match(login, "__RequestVerificationToken\"[^>]*value=\"([^\"]+)\"").Groups[1].Value;
        var respuesta = await cliente.PostAsync("/Cuenta/Login", new FormUrlEncodedContent(new Dictionary<string, string>
        {
            ["Correo"] = "usuario@captabot.pe",
            ["Contrasena"] = "Demo2026!",
            ["__RequestVerificationToken"] = token
        }));
        Assert.Equal(HttpStatusCode.Redirect, respuesta.StatusCode);
        Assert.Contains(rol, "ADMINISTRADOR VENDEDOR");
    }

    private static ApiFalsa ApiCon(string rol) => new()
    {
        UsuarioDelLogin = new Usuario(rol == "ADMINISTRADOR" ? 1 : 2, "Ana Ruiz", "usuario@captabot.pe", rol, true, null),
        Estado = ApiFalsa.EstadoDePrueba(new VendedorAviso(555, "carlos mendoza", new DateTimeOffset(2026, 11, 18, 14, 0, 0, TimeSpan.Zero)))
    };

    [Theory]
    [InlineData("/Automatizacion")]
    [InlineData("/Notificaciones/Recientes")]
    public async Task SinSesion_RedirigeAlInicioDeSesion(string ruta)
    {
        var respuesta = await ClienteCon(new ApiFalsa()).GetAsync(ruta);

        Assert.Equal(HttpStatusCode.Redirect, respuesta.StatusCode);
        Assert.Contains("/Cuenta/Login", respuesta.Headers.Location!.ToString());
    }

    [Fact]
    public async Task ElVendedor_NoPuedeAbrirLaPaginaDeAutomatizacion()
    {
        var cliente = ClienteCon(ApiCon("VENDEDOR"));
        await IniciarSesion(cliente, "VENDEDOR");

        var respuesta = await cliente.GetAsync("/Automatizacion");

        Assert.Equal(HttpStatusCode.Redirect, respuesta.StatusCode);
        Assert.Contains("/Cuenta/AccesoDenegado", respuesta.Headers.Location!.ToString());
    }

    [Fact]
    public async Task ElVendedor_NoVeElEnlaceDelMenu_PeroSiLaCampana()
    {
        var cliente = ClienteCon(ApiCon("VENDEDOR"));
        await IniciarSesion(cliente, "VENDEDOR");

        var html = await cliente.GetStringAsync("/Prospectos");

        Assert.DoesNotContain("/Automatizacion", html);
        Assert.Contains("id=\"campana\"", html);
    }

    [Fact]
    public async Task ElAdministrador_VeLaPaginaConSusVendedoresYSinElCodigo()
    {
        var cliente = ClienteCon(ApiCon("ADMINISTRADOR"));
        await IniciarSesion(cliente, "ADMINISTRADOR");

        var respuesta = await cliente.GetAsync("/Automatizacion");

        respuesta.EnsureSuccessStatusCode();
        var html = await respuesta.Content.ReadAsStringAsync();
        Assert.Contains("Automatización", html);
        Assert.Contains("Carlos Mendoza", html);          // nombre con mayúscula inicial solo en pantalla
        Assert.Contains("Quitar", html);
        Assert.Contains("__RequestVerificationToken", html);
        Assert.Contains("/vendedor &lt;código&gt;", html);
        Assert.DoesNotContain("SU_CODIGO_DE_VENTAS", html);
        Assert.Contains("/Automatizacion", html);         // enlace del menú
    }

    [Fact]
    public async Task ElAdministrador_PuedeQuitarUnVendedor_ConElTokenAntifalsificacion()
    {
        var api = ApiCon("ADMINISTRADOR");
        var cliente = ClienteCon(api);
        await IniciarSesion(cliente, "ADMINISTRADOR");
        var html = await cliente.GetStringAsync("/Automatizacion");
        var token = Regex.Match(html, "__RequestVerificationToken\"[^>]*value=\"([^\"]+)\"").Groups[1].Value;

        var sinToken = await cliente.PostAsync("/Automatizacion/QuitarVendedor?chatId=555", new FormUrlEncodedContent([]));
        var conToken = await cliente.PostAsync("/Automatizacion/QuitarVendedor?chatId=555", new FormUrlEncodedContent(
            new Dictionary<string, string> { ["__RequestVerificationToken"] = token }));

        Assert.Equal(HttpStatusCode.BadRequest, sinToken.StatusCode);
        Assert.Equal(HttpStatusCode.Redirect, conToken.StatusCode);
        Assert.Equal([555L], api.VendedoresQuitados);
    }

    [Fact]
    public async Task LaCampana_EsUnPuenteJsonConLaApi()
    {
        var api = ApiCon("VENDEDOR");
        api.Recientes = new ProspectosRecientes(9, []);
        var cliente = ClienteCon(api);
        await IniciarSesion(cliente, "VENDEDOR");

        var respuesta = await cliente.GetAsync("/Notificaciones/Recientes?despuesDe=7");

        respuesta.EnsureSuccessStatusCode();
        Assert.Equal("application/json", respuesta.Content.Headers.ContentType!.MediaType);
        var cuerpo = await respuesta.Content.ReadFromJsonAsync<JsonElement>();
        Assert.Equal(9, cuerpo.GetProperty("ultimoId").GetInt64());
        Assert.Equal(7, api.UltimoDespuesDe);
    }
}
