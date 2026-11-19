/* Tema claro/oscuro, menú lateral y campana de nuevos prospectos del panel (solo presentación). */
(function () {
    "use strict";
    var raiz = document.documentElement;

    document.querySelectorAll("[data-cambiar-tema]").forEach(function (boton) {
        boton.addEventListener("click", function () {
            var nuevo = raiz.getAttribute("data-tema") === "claro" ? "oscuro" : "claro";
            raiz.setAttribute("data-tema", nuevo);
            try { localStorage.setItem("captabot-tema", nuevo); } catch (e) { /* no se guarda; el tema sigue aplicado */ }
        });
    });

    var cuerpo = document.body;
    var abrir = document.getElementById("abrir-menu");
    var velo = document.getElementById("velo-menu");
    function menu(visible) {
        cuerpo.classList.toggle("menu-abierto", visible);
        if (abrir) abrir.setAttribute("aria-expanded", visible ? "true" : "false");
    }
    if (abrir) abrir.addEventListener("click", function () { menu(!cuerpo.classList.contains("menu-abierto")); });
    if (velo) velo.addEventListener("click", function () { menu(false); });
    document.addEventListener("keydown", function (e) { if (e.key === "Escape") menu(false); });
    // ---------------------------------------------------------------- campana de nuevos prospectos
    var campana = document.getElementById("campana");
    if (campana && window.fetch) iniciarCampana(campana);

    function iniciarCampana(raizCampana) {
        var url = raizCampana.getAttribute("data-url");
        var boton = document.getElementById("campana-boton");
        var contador = document.getElementById("campana-contador");
        var lista = document.getElementById("campana-lista");
        var items = document.getElementById("campana-items");
        var vacio = document.getElementById("campana-vacio");
        var flotantes = document.getElementById("avisos-flotantes");
        var CLAVE = "captabot-campana";
        var INTERVALO = 20000;
        var MAXIMO = 10;
        var consultando = false;
        var detenida = false;

        // Estado compartido entre pestañas: último id visto, nuevos sin leer y los últimos prospectos.
        var estado = leer();
        pintar();

        boton.addEventListener("click", function (e) {
            e.stopPropagation();
            abrir(lista.hidden);
        });
        document.addEventListener("click", function (e) { if (!raizCampana.contains(e.target)) abrir(false); });
        document.addEventListener("keydown", function (e) {
            if (e.key === "Escape" && !lista.hidden) { abrir(false); boton.focus(); }
        });

        consultar();
        window.setInterval(consultar, INTERVALO);

        function abrir(mostrar) {
            lista.hidden = !mostrar;
            boton.setAttribute("aria-expanded", mostrar ? "true" : "false");
            if (mostrar && estado.noLeidos > 0) {
                estado.noLeidos = 0;
                guardar();
                pintar();
            }
        }

        function consultar() {
            if (consultando || detenida || document.hidden) return;
            consultando = true;
            var ruta = url + (estado.ultimoId ? "?despuesDe=" + encodeURIComponent(estado.ultimoId) : "");
            fetch(ruta, { headers: { "Accept": "application/json" }, credentials: "same-origin" })
                .then(function (r) {
                    var tipo = r.headers.get("content-type") || "";
                    // Sesión vencida (redirige al inicio de sesión): deja de consultar.
                    if (r.redirected || tipo.indexOf("application/json") === -1) { detenida = true; return null; }
                    return r.ok ? r.json() : null;
                })
                .then(function (datos) { if (datos) recibir(datos); })
                .catch(function () { /* sin conexión: se reintenta en el siguiente ciclo */ })
                .then(function () { consultando = false; });
        }

        function recibir(datos) {
            var nuevos = datos.prospectos || [];
            if (!estado.ultimoId) {
                // Primera vez en este navegador: solo se toma el punto de partida, sin avisar de lo antiguo.
                estado.ultimoId = datos.ultimoId || 0;
                guardar();
                return;
            }
            if (nuevos.length === 0) {
                if (datos.ultimoId > estado.ultimoId) { estado.ultimoId = datos.ultimoId; guardar(); }
                return;
            }
            nuevos.forEach(function (p) {
                estado.items.unshift(p);
                avisoFlotante(p);
            });
            estado.items = estado.items.slice(0, MAXIMO);
            estado.noLeidos += nuevos.length;
            estado.ultimoId = Math.max(datos.ultimoId || 0, estado.ultimoId);
            guardar();
            pintar();
        }

        function pintar() {
            while (items.firstChild) items.removeChild(items.firstChild);
            estado.items.forEach(function (p) {
                var li = document.createElement("li");
                var a = document.createElement("a");
                a.href = p.url;
                var texto = document.createElement("span");
                texto.className = "campana-item-texto";
                var nombre = document.createElement("strong");
                nombre.textContent = p.nombre;
                var detalle = document.createElement("span");
                detalle.textContent = "Llegó por " + p.canal;
                texto.appendChild(nombre);
                texto.appendChild(detalle);
                var chip = document.createElement("span");
                chip.className = "chip " + claseCalificacion(p.calificacion);
                chip.textContent = etiquetaCalificacion(p.calificacion);
                a.appendChild(texto);
                a.appendChild(chip);
                li.appendChild(a);
                items.appendChild(li);
            });
            vacio.hidden = estado.items.length > 0;
            contador.hidden = estado.noLeidos === 0;
            contador.textContent = estado.noLeidos > 9 ? "9+" : String(estado.noLeidos);
            boton.setAttribute("aria-label", estado.noLeidos > 0
                ? "Notificaciones: " + estado.noLeidos + " nuevos prospectos"
                : "Notificaciones de nuevos prospectos");
        }

        function avisoFlotante(p) {
            if (!flotantes) return;
            var caliente = p.calificacion === "CALIENTE";
            var a = document.createElement("a");
            a.className = "aviso-flotante" + (caliente ? " es-caliente" : "");
            a.href = p.url;
            a.setAttribute("role", "status");
            a.innerHTML = '<span class="aviso-icono"><svg class="ico" aria-hidden="true"><use href="' + (caliente ? "#i-llama" : "#i-chispa") + '"/></svg></span>';
            var texto = document.createElement("span");
            texto.className = "aviso-texto";
            var titulo = document.createElement("strong");
            titulo.textContent = (caliente ? "Nuevo prospecto caliente: " : "Nuevo prospecto: ") + p.nombre;
            var sub = document.createElement("span");
            sub.textContent = "Llegó por " + p.canal + " · toca para verlo";
            texto.appendChild(titulo);
            texto.appendChild(sub);
            a.appendChild(texto);
            var cerrar = document.createElement("button");
            cerrar.type = "button";
            cerrar.className = "aviso-cerrar";
            cerrar.setAttribute("aria-label", "Cerrar aviso");
            cerrar.innerHTML = '<svg class="ico" aria-hidden="true"><use href="#i-equis"/></svg>';
            cerrar.addEventListener("click", function (e) { e.preventDefault(); e.stopPropagation(); quitar(); });
            a.appendChild(cerrar);
            flotantes.appendChild(a);
            var temporizador = window.setTimeout(quitar, 9000);
            function quitar() { window.clearTimeout(temporizador); if (a.parentNode) a.parentNode.removeChild(a); }
            while (flotantes.children.length > 3) flotantes.removeChild(flotantes.firstChild);
        }

        function claseCalificacion(c) { return c === "CALIENTE" ? "chip-caliente" : c === "TIBIO" ? "chip-tibio" : "chip-frio"; }
        function etiquetaCalificacion(c) { return c === "CALIENTE" ? "Caliente" : c === "TIBIO" ? "Tibio" : "Frío"; }

        function leer() {
            var inicial = { ultimoId: 0, noLeidos: 0, items: [] };
            try {
                var crudo = localStorage.getItem(CLAVE);
                if (!crudo) return inicial;
                var e = JSON.parse(crudo);
                return {
                    ultimoId: Number(e.ultimoId) || 0,
                    noLeidos: Number(e.noLeidos) || 0,
                    items: Array.isArray(e.items) ? e.items.slice(0, MAXIMO) : []
                };
            } catch (err) { return inicial; }
        }

        function guardar() {
            try { localStorage.setItem(CLAVE, JSON.stringify(estado)); } catch (err) { /* sin almacenamiento: sigue en memoria */ }
        }
    }
})();
