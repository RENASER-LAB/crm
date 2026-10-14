// Kit mínimo de prueba: Pixel stub, estado del evento y un motor de cuestionario que cumple el contrato.
(function () {
  var html = document.documentElement, fin = Number(html.dataset.fin), pref = html.dataset.prefijo;
  html.dataset.rnEstado = Date.now() > fin ? 'pasado' : 'activo';
  window.__eventosPixel = window.__eventosPixel || [];
  var ESTANDAR = ['PageView', 'ViewContent', 'Lead', 'CompleteRegistration', 'Contact', 'InitiateCheckout'];
  window.fbq = function (tipo, nombre, datos, opciones) { window.__eventosPixel.push({ tipo: tipo, nombre: nombre, datos: datos || {}, opciones: opciones || {} }); };
  window.rn = { evento: function (n, d, id) { if (ESTANDAR.indexOf(n) >= 0) fbq('track', n, d, id ? { eventID: id } : {}); else fbq('trackCustom', pref ? pref + '_' + n : n, d, id ? { eventID: id } : {}); } };
  var pagina = document.body.dataset.pagina;
  // Etapas del embudo por defecto de la marca (contratos/src/embudo.ts).
  var etapa = function (n) { fbq('trackCustom', 'Etapa_' + (pref ? pref + '_' : '') + n, {}); };
  if (pagina === 'landing' || pagina === 'registro') etapa('Entro');
  rn.evento('PageView');
  if (pagina === 'landing') { rn.evento('ViewContent', { content_name: 'Alquimia de Prueba' }); rn.evento('Info_View'); }
  if (pagina === 'registro') rn.evento('Formulario_Iniciado');
  var raiz = document.querySelector('[data-kit="registro"]');
  if (!raiz || pagina !== 'registro') return;
  var url = (document.querySelector('meta[name="rn-registro-url"]') || {}).content || '/__receptor/registro';
  var pasos = Array.prototype.slice.call(raiz.querySelectorAll('[data-paso]')), i = 0;
  var id = crypto.randomUUID(), ids = { lead: crypto.randomUUID(), complete_registration: crypto.randomUUID() };
  function respuestas() {
    var r = {};
    raiz.querySelectorAll('input').forEach(function (e) {
      if (!e.name || e.name === 'web') return;
      if (e.type === 'radio') { if (e.checked) r[e.name] = e.value; } else if (e.type === 'checkbox') { if (e.checked) r[e.name] = true; } else r[e.name] = e.value;
    });
    return r;
  }
  function descalificado() { return !!raiz.querySelector('input[data-descalifica]:checked'); }
  function enviar(completo) {
    var cal = completo ? !descalificado() : null;
    var cuerpo = { registro_id: id, evento: 'prueba', pagina: 'registro', version_cuestionario: 1, paso: i + 1, completo: completo, calificado: cal,
      puntaje: completo ? 0 : null, respuestas: respuestas(), utm: {}, fbclid: null, fbp: null, fbc: null, event_ids: ids, enviado_en: new Date().toISOString() };
    return fetch(url, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(cuerpo) }).catch(function () {});
  }
  function mostrar() { pasos.forEach(function (p, k) { p.hidden = k !== i; }); raiz.querySelector('[data-boton]').textContent = i === pasos.length - 1 ? 'Enviar' : 'Siguiente'; }
  raiz.querySelector('[data-boton]').addEventListener('click', function () {
    var paso = pasos[i], faltan = Array.prototype.slice.call(paso.querySelectorAll('input[required]')).filter(function (e) {
      if (e.type === 'radio') return !paso.querySelector('input[name="' + e.name + '"]:checked');
      if (e.type === 'checkbox') return !e.checked;
      if (e.dataset.palabra) return e.value.normalize('NFD').replace(/[̀-ͯ]/g, '').toUpperCase() !== e.dataset.palabra;
      return !e.value;
    });
    if (faltan.length) return;
    if (i === 0) enviar(false);
    if (i < pasos.length - 1) { i++; mostrar(); return; }
    var nc = descalificado();
    enviar(true).then(function () {
      etapa('Se_Registro');
      if (nc) rn.evento('No_Calificado'); else { rn.evento('Lead', {}, ids.lead); rn.evento('CompleteRegistration', {}, ids.complete_registration); if (pref) fbq('trackCustom', pref + '_Lead', {}, {}); }
      setTimeout(function () { location.href = '../gracias/' + (nc ? '?r=nc' : ''); }, 50);
    });
  });
  mostrar();
})();
