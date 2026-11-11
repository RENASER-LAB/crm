/* Medición de la landing (specs/025): cada etapa va al Pixel de Meta y al CRM con el mismo nombre. Lo sirve el CRM en
   /l/<código>/medicion.js con la configuración vigente; nada de la persona. La página nunca se rompe por esto. */
(function (w, d, C) {
  'use strict';
  if (!C || !C.etapas || !C.etapas.length) return;
  var guion = d.currentScript, src = (guion && guion.src) || '';
  var VISTA = /[?&]rn_vista=1(&|#|$)/;
  // Vista previa (la consola o ?rn_vista=1): no se manda nada, ni al Pixel ni al CRM.
  if (VISTA.test(src) || VISTA.test(w.location.search || '')) return;
  try { if (w.self !== w.top && /^about:/.test(w.location.href)) return; } catch (e) { return; }

  var a = d.createElement('a');
  a.href = src || C.base || '';
  var url = a.protocol + '//' + a.host + '/l/' + C.codigo + '/etapas';
  var E = C.etapas, hechas, visita = null, agregado = false;

  function ss(k, v) {
    try { if (v === undefined) return w.sessionStorage.getItem(k); w.sessionStorage.setItem(k, v); } catch (e) { }
    return null;
  }

  // Inscripción de prueba (specs/033): el CRM abre la página con ?renaser_prueba=<marca>. registro.js la guarda con la
  // misma clave para que siga al navegar dentro del sitio. Con marca, «entró» va a Meta como siempre (es lo que se
  // comprueba) y al CRM con prueba: true, que no cuenta en las cifras; «Se registró» y Lead no salen.
  var FORMA = /^[A-Za-z0-9_-]{1,64}$/, prueba = false;
  try {
    var mp = /[?&]renaser_prueba=([^&#]*)/.exec(w.location.search || ''), marca = mp ? decodeURIComponent(mp[1]) : '';
    if (FORMA.test(marca)) { ss('renaser_prueba', marca); prueba = true; } else prueba = FORMA.test(ss('renaser_prueba') || '');
  } catch (e) { }
  // Las etapas de una prueba se llevan aparte: una visita normal anterior en la pestaña no le quita el «entró».
  var clave = (prueba ? 'rn-etapas-prueba:' : 'rn-etapas:') + C.codigo, claveVisita = prueba ? 'rn-visita-prueba' : 'rn-visita';
  try { hechas = JSON.parse(ss(clave) || '[]') || []; } catch (e) { hechas = []; }

  function utms() {
    var r = {}, q = (w.location.search || '').replace(/^\?/, '').split('&');
    for (var i = 0; i < q.length; i++) {
      var p = q[i].split('='), k = decodeURIComponent(p[0] || '');
      if (/^utm_(source|medium|campaign|content)$/.test(k)) {
        try { r[k.slice(4)] = decodeURIComponent((p[1] || '').replace(/\+/g, ' ')); } catch (e) { }
      }
    }
    return r;
  }
  var utm = utms();

  function azar() {
    var c = w.crypto; if (c && c.randomUUID) return c.randomUUID();
    var h = ''; for (var i = 0; i < 32; i++) h += Math.floor(Math.random() * 16).toString(16);
    return h.slice(0, 8) + '-' + h.slice(8, 12) + '-4' + h.slice(13, 16) + '-' + '89ab'.charAt(Math.floor(Math.random() * 4))
      + h.slice(17, 20) + '-' + h.slice(20);
  }

  // ---- Pixel: si la página ya tiene fbq (su HTML o el código de cabecera de Systeme.io), se usa tal cual. Si no lo
  // tiene y el CRM eligió uno, se carga, se inicia y se manda PageView; solo entonces el CRM manda también Lead.
  if (typeof w.fbq !== 'function' && C.pixel && C.agregar) {
    try {
      !function (f, b, e, v, n, t, s) {
        if (f.fbq) return; n = f.fbq = function () { n.callMethod ? n.callMethod.apply(n, arguments) : n.queue.push(arguments); };
        if (!f._fbq) f._fbq = n; n.push = n; n.loaded = !0; n.version = '2.0'; n.queue = []; t = b.createElement(e); t.async = !0;
        t.src = v; s = b.getElementsByTagName(e)[0]; s.parentNode.insertBefore(t, s);
      }(w, d, 'script', 'https://connect.facebook.net/en_US/fbevents.js');
      w.fbq('init', C.pixel);
      w.fbq('track', 'PageView');
      agregado = true;
    } catch (e) { }
  }

  /** Los Pixel activos en la página, si el navegador deja leerlos; si no, los que se vieron en su HTML. */
  function activos() {
    var ids = [], f = w.fbq, i;
    try {
      if (f && typeof f.getState === 'function') {
        var st = f.getState(), px = (st && st.pixels) || [];
        for (i = 0; i < px.length; i++) if (px[i] && px[i].id) ids.push(String(px[i].id));
      } else if (f && f.queue) {
        for (i = 0; i < f.queue.length; i++) { var q = f.queue[i]; if (q && q[0] === 'init' && q[1]) ids.push(String(q[1])); }
      }
    } catch (e) { }
    if (!ids.length && C.pixelesHtml) ids = C.pixelesHtml.slice();
    var unicos = [];
    for (i = 0; i < ids.length; i++) if (/^\d{10,20}$/.test(ids[i]) && unicos.indexOf(ids[i]) < 0) unicos.push(ids[i]);
    return unicos;
  }

  function alCrm(s, pagina) {
    if (!visita) { visita = ss(claveVisita) || azar(); ss(claveVisita, visita); }
    var cuerpo = { v: C.v, visita: visita, evento: s.e, nombre: s.n, orden: s.o, disparador: s.d, utm: utm };
    if (pagina) cuerpo.pagina = pagina;
    if (prueba) cuerpo.prueba = true;
    var texto = JSON.stringify(cuerpo);
    try { if (w.navigator && w.navigator.sendBeacon && w.navigator.sendBeacon(url, texto)) return; } catch (e) { }
    try { if (w.fetch) w.fetch(url, { method: 'POST', body: texto, keepalive: true, mode: 'no-cors', headers: { 'Content-Type': 'text/plain' } })['catch'](function () { }); } catch (e) { }
  }

  function alPixel(s) {
    try { if (typeof w.fbq === 'function') w.fbq('trackCustom', s.e, { etapa: s.n, orden: s.o, de: E.length }); } catch (e) { }
  }

  /** Cada etapa una vez por visita, al Pixel y al CRM. Con «entró» va también dónde está publicada la página. */
  function etapa(x) {
    for (var i = 0; i < E.length; i++) {
      var s = E[i];
      if (s.d !== x || hechas.indexOf(s.e) >= 0) continue;
      hechas.push(s.e); ss(clave, JSON.stringify(hechas));
      alPixel(s);
      alCrm(s, x === 'entro' ? { dominio: w.location.host, ruta: w.location.pathname, pixeles: activos() } : null);
    }
  }
  function hay(p) { for (var i = 0; i < E.length; i++) if (E[i].d.indexOf(p) === 0) return true; return false; }
  function listo(f) { if (d.readyState === 'loading') d.addEventListener('DOMContentLoaded', f); else f(); }

  try {
    etapa('entro');

    // «Se registró»: registro.js lo avisa cuando el CRM confirma la inscripción.
    w.addEventListener('renaser:registro', function () {
      if (prueba) return; // la inscripción de prueba no es un registro: ni «Se registró» ni Lead
      etapa('registro');
      if (agregado && !ss('rn-lead:' + C.codigo)) {
        ss('rn-lead:' + C.codigo, '1');
        try { w.fbq('track', 'Lead'); } catch (e) { }
      }
    });

    if (hay('clic:')) {
      w.addEventListener('click', function (ev) {
        var t = ev.target, el = t && t.closest ? t.closest('[data-rn-clic]') : null;
        if (el) etapa('clic:' + el.getAttribute('data-rn-clic'));
      }, true);
    }

    if (hay('formulario')) {
      var empezo = function (ev) {
        var t = ev.target;
        if (!t || !t.closest || !t.closest(C.formulario || 'form')) return;
        etapa('formulario');
        d.removeEventListener('input', empezo, true);
        d.removeEventListener('change', empezo, true);
      };
      d.addEventListener('input', empezo, true);
      d.addEventListener('change', empezo, true);
    }

    var ids = {}, marcas = [], vistos = [];
    for (var i = 0; i < E.length; i++) {
      var m = /^seccion:(.+)$/.exec(E[i].d); if (m) ids[m[1]] = 1;
      m = /^bajo:(\d+)$/.exec(E[i].d); if (m) marcas.push(+m[1]);
    }
    var vio = function (el) { if (el.__rnVisto) return; el.__rnVisto = 1; etapa('seccion:' + el.getAttribute('data-seccion')); };
    var medir = function () {
      var alto = d.documentElement.scrollHeight, vh = w.innerHeight || 0, y = w.scrollY || w.pageYOffset || 0, se = alto - vh;
      var p = se > 0 ? y / se * 100 : 100;
      for (var i = 0; i < marcas.length; i++) if (p >= marcas[i] - 1) etapa('bajo:' + marcas[i]);
      if (p >= 98) for (var j = 0; j < vistos.length; j++) { var r = vistos[j].getBoundingClientRect(); if (r.top < vh && r.bottom > 0) vio(vistos[j]); }
    };
    listo(function () {
      try {
        if (w.IntersectionObserver) {
          var io = new w.IntersectionObserver(function (en) {
            for (var i = 0; i < en.length; i++) {
              var x = en[i], el = x.target;
              if (x.isIntersecting) { if (!el.__rnT) el.__rnT = setTimeout(function (el) { return function () { vio(el); io.unobserve(el); }; }(el), 1000); }
              else if (el.__rnT) { clearTimeout(el.__rnT); el.__rnT = 0; }
            }
          }, { rootMargin: '-45% 0px -45% 0px', threshold: 0 });
          var els = d.querySelectorAll('[data-seccion]');
          for (var k = 0; k < els.length; k++) if (ids[els[k].getAttribute('data-seccion')]) { vistos.push(els[k]); io.observe(els[k]); }
        }
        if (marcas.length || vistos.length) {
          var pend = false, luego = function () { pend = false; medir(); };
          w.addEventListener('scroll', function () { if (pend) return; pend = true; if (w.requestAnimationFrame) w.requestAnimationFrame(luego); else setTimeout(luego, 50); }, { passive: true });
          if (marcas.length) medir();
        }
      } catch (e) { }
    });
  } catch (e) { }
})(window, document, /*CONFIG*/null);
