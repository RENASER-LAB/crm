/**
 * Registrar en el CRM a quien se inscribe por la landing, en el mismo momento en que se escribe
 * su fila en la hoja. Se pega en el Apps Script que recibe el formulario (el de
 * script.google.com/macros/s/…/exec) y se llama desde doPost DESPUÉS de guardar la fila:
 *
 *   function doPost(e) {
 *     // … lo que ya hace hoy: escribir la fila en la hoja …
 *     enviarAlCrm(e.parameter);   // ← añadir esta línea al final
 *     // … lo que ya devuelve hoy …
 *   }
 *
 * Si el CRM falla o tarda, la fila en la hoja ya está guardada: esto nunca rompe el formulario.
 * El CRM es idempotente por teléfono y evento, así que un doble envío no duplica a nadie.
 *
 * Las inscripciones entran como IMPORTACION: el CRM no les escribe por WhatsApp (ni confirmación
 * ni QR), porque a esta gente la atiende otro número. Cuando el evento se publique y el bot se
 * reactive, cambiar CANAL a 'LANDING' para que reciban su confirmación y su entrada.
 */

var CRM_URL = 'https://crm.23-21-173-90.sslip.io/api/intake';
var CANAL = 'IMPORTACION';

/**
 * Qué evento del CRM corresponde a cada sesión del formulario. La clave es un trozo del texto de
 * la sesión, tal como llega de la landing. Una sesión que no esté aquí no se envía al CRM (se queda
 * solo en la hoja) y se anota en el registro de ejecuciones.
 */
var EVENTOS_POR_SESION = [
  { contiene: 'miércoles 30', slug: 'renaser-alto-rendimiento-aqp-30' },
  { contiene: 'viernes 2', slug: 'renaser-alto-rendimiento-cusco-02' },
];

var CONSENTIMIENTO = {
  aceptado: true,
  textoVersion: 'hoja-google-2026-09',
  textoAceptado: 'Al enviar aceptas que RENASER te contacte por WhatsApp para confirmar tu lugar.',
  canalOrigen: CANAL,
};

/**
 * @param {Object} p los campos del formulario (e.parameter en doPost)
 * @return {number} el código HTTP del CRM (201 nuevo, 200 ya estaba), o 0 si no se envió
 */
function enviarAlCrm(p) {
  try {
    var sesion = String(campo(p, ['sesion', 'Sesion']) || '');
    var slug = slugDeSesion(sesion);
    if (!slug) {
      console.warn('CRM: sesión sin evento en el CRM, no se envía: ' + sesion);
      return 0;
    }
    var nombre = String(campo(p, ['nombre_completo']) ||
        [campo(p, ['nombre', 'Nombre']), campo(p, ['apellido', 'Apellido'])].join(' ')).replace(/\s+/g, ' ').trim();
    var telefono = String(campo(p, ['telefono', 'whatsapp', 'WhatsApp']) || '').trim();
    if (!nombre || !telefono) {
      console.warn('CRM: falta nombre o teléfono, no se envía');
      return 0;
    }
    var cuerpo = {
      eventoSlug: slug,
      nombre: nombre,
      telefono: telefono,
      consentimiento: CONSENTIMIENTO,
    };
    var correo = String(campo(p, ['email', 'correo', 'Correo']) || '').trim();
    if (correo) cuerpo.email = correo;
    var origen = String(campo(p, ['origen', 'Origen']) || '').trim();
    if (origen) cuerpo.origen = { utm_source: origen };

    var r = UrlFetchApp.fetch(CRM_URL, {
      method: 'post',
      contentType: 'application/json',
      payload: JSON.stringify(cuerpo),
      muteHttpExceptions: true, // un error del CRM no tumba el formulario
    });
    var codigo = r.getResponseCode();
    if (codigo === 200 || codigo === 201) {
      console.log('CRM: ' + (codigo === 201 ? 'registrado' : 'ya estaba') + ' en ' + slug);
    } else {
      console.error('CRM: ' + codigo + ' ' + r.getContentText().slice(0, 300));
    }
    return codigo;
  } catch (err) {
    console.error('CRM: no se pudo enviar: ' + err);
    return 0;
  }
}

function slugDeSesion(sesion) {
  var s = String(sesion).toLowerCase();
  for (var i = 0; i < EVENTOS_POR_SESION.length; i++) {
    if (s.indexOf(EVENTOS_POR_SESION[i].contiene) >= 0) return EVENTOS_POR_SESION[i].slug;
  }
  return null;
}

/** El primer campo que venga con valor, probando varios nombres: cada landing los llama distinto. */
function campo(p, nombres) {
  for (var i = 0; i < nombres.length; i++) {
    var v = p[nombres[i]];
    if (v !== undefined && v !== null && String(v).trim() !== '') return v;
  }
  return null;
}

/**
 * Prueba desde el editor (Ejecutar → probarEnvioAlCrm). Crea un registro REAL en el CRM con el
 * número que pongas: usa uno del equipo y bórralo después desde la ficha del asistente.
 */
function probarEnvioAlCrm() {
  var codigo = enviarAlCrm({
    nombre: 'Prueba',
    apellido: 'Apps Script',
    telefono: '+519XXXXXXXX', // ← un número del equipo
    sesion: 'Sistema de Alto Rendimiento — Arequipa · Miércoles 30 · 6:00 PM',
    origen: 'prueba apps script',
  });
  console.log('Respuesta del CRM: ' + codigo + ' (201 = registrado, 200 = ya estaba)');
}
