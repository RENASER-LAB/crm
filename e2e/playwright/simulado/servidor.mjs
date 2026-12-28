// Servidor simulado de Conversaciones: sirve la consola ya compilada y contesta como el CRM, con datos inventados.
// Lo levanta `playwright.pantalla.config.ts`. No llama a ningún servicio real ni manda nada.
// Uso a mano: node servidor.mjs <carpeta-dist-browser> <puerto> [cantidad-de-numeros: 1 a 8, por omisión 3]
//
//   /__reinicia?numeros=<n>              vuelve a los datos del principio, con esa cantidad de números
//   /__llega?i=<n.º de chat>&t=<texto>   la persona escribe un mensaje nuevo; con &sticker=<nombre>, manda uno de `stickers/`
//   /__stickers?guardados=<a,b>          los del equipo, el primero arriba: nombres de `stickers/` (sin nada, ninguno)
//   /__enviados                          lo que se mandó desde la consola: a qué chat y qué texto (y qué archivo)
//   /__archivos?modo=<modo>              cómo van los archivos: normal, lento, corta (la subida se corta), falla (WhatsApp no lo entrega),
//                                        bot-anterior, bot-sin-stickers, ventana (se cerró mientras se elegía) o duda (no se sabe si llegó el próximo)
//   /__archivo?id=<id>                   los bytes que llegaron, tal cual
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { createHash, randomUUID } from 'node:crypto';

const DIST = path.resolve(process.argv[2] ?? '.');
const PUERTO = +(process.argv[3] ?? 4401);

const MIN = 60e3, H = 60 * MIN, D = 24 * H;
const hace = (ms) => new Date(Date.now() - ms).toISOString();
const uuid = (grupo, n) => grupo + '-0000-4000-8000-' + String(n).padStart(12, '0');
const N = (i) => uuid('11111111', i + 1);
const IG = uuid('44444444', 1);

const crearNumeros = (cuantos) => [['Eventos', '51900000482'], ['Ventas', '51900000736'], ['Soporte', '51900000159'], ['Consultoría', '51900000104'], ['Postulantes', '51900000871'], ['Arequipa', '51900000230'], ['Lima Norte', '51900000645'], ['Cobranzas', '51900000318']]
  .slice(0, Math.min(8, Math.max(1, cuantos)))
  .map(([nombre, v], i) => ({ id: N(i), nombre, numeroVisible: v, proposito: 'EVENTOS', bienvenida: null, guia: null, estado: 'ACTIVO', principal: !i, coexistencia: i === 1, ultimoAviso: null, revision: 1 }));
let numeros = crearNumeros(+(process.argv[4] ?? 3));
let enviados = [];
/** Lo que se subió: por su id, a qué chat, sus datos y sus bytes. */
const archivos = new Map();
let modo = 'normal';
/** Dibujados para esto: `late` se mueve. */
const deMuestra = (nombre) => fs.readFileSync(path.join(import.meta.dirname, 'stickers', path.basename(nombre) + '.webp'));
/** Los del equipo, el último guardado primero, y los que se quitaron, que se pueden recuperar. */
let stickers = [], quitados = [];
const MUESTRAS = ['feliz', 'corazon', 'late', 'listo', 'taza', 'estrella', 'escribe'];
const ponerStickers = (nombres) => { quitados = []; stickers = nombres.map((n) => hacerSticker(deMuestra(n))).map((s, i, l) => ({ ...s, _n: l.length - i })); };
const hacerSticker = (b) => ({ id: randomUUID(), huella: createHash('sha256').update(b).digest('hex'), animado: b.toString('latin1', 12, 16) === 'VP8X' && !!(b[20] & 2), bytes: b.length, _b: b });
const comoSticker = ({ _b, _n, ...s }) => s;
/** El lienzo de un WebP, si lo dice su cabecera: VP8X, VP8L o VP8. */
function medidas(b) {
  const tipo = b.toString('latin1', 12, 16);
  if (tipo === 'VP8X') return [b.readUIntLE(24, 3) + 1, b.readUIntLE(27, 3) + 1];
  if (tipo === 'VP8L') { const n = b.readUInt32LE(21); return [(n & 0x3fff) + 1, ((n >>> 14) & 0x3fff) + 1]; }
  return [b.readUInt16LE(26) & 0x3fff, b.readUInt16LE(28) & 0x3fff];
}
/** Lo mismo que contesta el CRM: el que ya está, o el motivo. Los bytes que sobran no se guardan. */
function guardarSticker(res, b) {
  if (b.length < 30 || b.toString('latin1', 0, 4) !== 'RIFF' || b.readUInt32LE(4) + 8 > b.length) return json(res, 422, { code: 'contenido_distinto' });
  b = b.subarray(0, b.readUInt32LE(4) + 8);
  const s = { ...hacerSticker(b), _n: Math.max(0, ...[...stickers, ...quitados].map((x) => x._n)) + 1 };
  if (medidas(b).some((n) => n !== 512)) return json(res, 422, { code: 'sticker_medidas' });
  if (b.length > (s.animado ? 500 : 100) * 1024) return json(res, 422, { code: 'sticker_pesado' });
  const ya = stickers.find((x) => x.huella === s.huella);
  if (!ya) stickers.unshift(s);
  return json(res, 200, comoSticker(ya ?? s));
}
ponerStickers(MUESTRAS);

const E = 'ENTRANTE', S = 'SALIENTE';
const EQUIPO = { source: 'MANUAL' };
let chats = [];

/** Un chat: nombre, número de la línea a la que escribió, datos sueltos y sus mensajes [quién, texto o contenido, hace cuánto, extras]. */
function chat(nombre, linea, o = {}, msgs = []) {
  const n = chats.length + 1;
  const { tel, ...resto } = o;
  const cuenta = numeros[linea % numeros.length];
  const c = {
    conversation_id: uuid('aaaaaaaa', n), account_id: N(0), interlocutor: tel ?? '519' + String(87000000 + n * 1234567).slice(-8), nombre, contacto: nombre ? { id: uuid('cccccccc', n), nombre } : null,
    state: 'AUTOMATICA', revision: 3, responsable: null, operador_id: null, pending: false, canal: 'WHATSAPP', cuentaId: cuenta.id, numeroVisible: cuenta.numeroVisible,
    no_leidos: 0, marcada_no_leida: false, archivada: false, fijada: false, ...resto,
  };
  c._m = msgs.map(([d, t, ms, x = {}], k) => ({
    message_id: uuid('bbbbbbbb', n * 1000 + k), sequence: k + 1, direction: d, content: typeof t === 'string' ? { type: 'text', body: t } : t, occurred_at: hace(ms),
    source: d === E ? 'WHATSAPP' : 'RESPUESTA', execution: d === E ? null : 'ACEPTADO', delivery: d === E ? null : 'read', ...x,
  }));
  chats.push(c);
  return c;
}
const espera = (motivo_texto) => ({ state: 'PENDIENTE_HUMANO', pending: true, pase: { motivo: 'menu_pide_persona', motivo_texto } });
const equipo = { state: 'TOMADA', responsable: 'CONSOLA' };

function sembrar() {
  chats = [];
  // 1. Espera a una persona, con captura de pago y nota de voz
  chat('Lucía Paredes', 1, { ...espera('Pidió hablar con alguien por el pago'), no_leidos: 2, fijada: true, tel: '51900100267' }, [
    [E, 'Hola, vi el taller de oratoria. ¿Todavía hay cupos?', 57 * MIN],
    [S, 'Hola, Lucía. Sí, quedan cupos para el sábado 24 de enero. La entrada cuesta S/ 120.', 56 * MIN],
    [E, '¿Puedo pagar con Yape?', 50 * MIN],
    [S, 'Claro. Puedes yapear al 900 000 736, a nombre de Renaser. Cuando lo hagas, mándame la captura por aquí.', 49 * MIN],
    [E, { type: 'image', image: { id: 'i', caption: 'Ya hice el Yape, ¿me confirman?' } }, 35 * MIN],
    [E, { type: 'audio', audio: { id: 'a' } }, 18 * MIN]]);
  // 2. Lo atiende el equipo
  chat('Marco Quispe', 0, { ...equipo }, [
    [E, 'Buenas tardes, ¿puedo llevar a mi hermano a la conferencia?', 39 * MIN], [S, 'Claro, Marco. Solo necesito su nombre para separar la entrada.', 28 * MIN, EQUIPO],
    [E, 'Se llama Iván Quispe', 25 * MIN], [S, 'Listo, los dos quedaron inscritos. Les llegará su entrada por aquí.', 23 * MIN, { ...EQUIPO, delivery: 'delivered' }]]);
  // 3. Espera a una persona
  chat('Carmen Flores', 0, { ...espera('Su entrada salió con otra fecha'), no_leidos: 1 }, [
    [S, 'Hola, Carmen. Esta es tu entrada para la conferencia del viernes.', 3 * H], [E, 'Me llegó la entrada, pero dice otro día. ¿Me ayudan?', 44 * MIN],
    [S, 'Le paso tu caso a una persona del equipo. Te escribirá por aquí.', 44 * MIN], [E, 'Gracias, espero', 42 * MIN]]);
  // 4. Lo atiende el bot, con historia de varios días
  chat('Rosa Huamán', 0, {}, [
    [E, 'Hola, quiero información de la conferencia', 3 * D + 2 * H], [S, 'Hola, Rosa. La conferencia «Renacer con propósito» es el viernes 23 de enero, a las 7 p. m. La entrada es libre.', 3 * D + 2 * H - MIN],
    [E, '¿Hay que inscribirse?', 3 * D + H], [S, 'Sí, para separar tu lugar. Solo necesito tu nombre completo y tu correo.', 3 * D + H - MIN],
    [E, 'Rosa Huamán Ccori, rosa@ejemplo.pe', 3 * D], [S, 'Listo, Rosa. Ya tienes tu lugar separado. Un día antes te enviaré la entrada.', 3 * D - MIN],
    [E, 'Muchas gracias', 3 * D - 3 * MIN], [E, 'Buenas, ¿dónde será la conferencia?', 62 * MIN],
    [S, 'Será en el auditorio principal, en la avenida Ejército 710, Arequipa. ¿Quieres que te mande la ubicación?', 61 * MIN, { delivery: 'delivered' }]]);
  // 5. Sin nombre: solo se sabe el teléfono
  chat(null, 1, { tel: '51999001004' }, [[E, 'Buenas, información por favor', 108 * MIN], [S, 'Hola, gracias por escribir. ¿Sobre qué evento quieres información?', 107 * MIN, { delivery: 'sent' }]]);
  // 6. La misma Lucía del chat 1, pero escribió al otro número
  chat('Lucía Paredes', 0, { ...equipo, tel: '51900100267' }, [
    [E, 'Hola, ¿todavía hay cupos para la masterclass?', 2 * H + 40 * MIN], [S, 'Sí, Lucía, todavía quedan vacantes.', 2 * H + 36 * MIN, EQUIPO], [E, 'Gracias, ya le escribí a Ventas.', 2 * H + 20 * MIN]]);
  // 7. Le quedan menos de 2 horas para poder escribirle con normalidad
  chat('Ana Belén Ríos', 2, { ...equipo }, [[E, '¿Me mandan la propuesta para 30 personas?', 23 * H + 8 * MIN], [S, 'Hola, Ana. La estamos preparando y te la envío hoy.', 22 * H + 50 * MIN, EQUIPO]]);
  // 8. Pasaron las 24 horas: solo se le puede mandar una plantilla
  chat('Diego Salas', 1, { ...equipo }, [[E, '¿La cotización incluye los materiales?', 3 * D], [S, 'Sí, incluye materiales y certificados. ¿La aprobamos para enero?', 3 * D - 15 * MIN, EQUIPO]]);
  // 9. Resuelta
  chat('Jorge Medina', 2, { state: 'CERRADA' }, [[E, 'No me deja entrar a la clase', 3 * D + 5 * H], [S, 'Prueba con este enlace, Jorge. Ya lo corregimos.', 3 * D + 4.5 * H, EQUIPO], [E, 'Ya pude entrar, gracias', 3 * D + 4 * H], [S, 'Qué bueno, Jorge. Aquí estamos para lo que necesites.', 3 * D + 4 * H - 2 * MIN, EQUIPO]]);
  // 10. De Instagram
  chat('Lucía Torres', 0, { canal: 'INSTAGRAM', cuentaId: IG, numeroVisible: null, usuario: 'lucia.torres', contacto: null, origen: { tipo: 'COMENTARIO', red: 'INSTAGRAM', usuario: 'renaser.pe', titulo: 'Taller de liderazgo' } }, [[E, 'Info por favor 🙏', 5 * H]]);
  // 11. Un mensaje del equipo que no salió
  chat('Elena Vargas', 2, { ...equipo }, [[E, '¿Me pasan el número de cuenta?', 4 * H], [S, 'Claro, Elena. Te lo envío por aquí.', 3.5 * H, { ...EQUIPO, execution: 'RECHAZADO', delivery: 'failed' }]]);
  // 12. Postulante a un trabajo
  chat('Iván Soto', 0, { postulante: true }, [[E, 'Hola, envié mi CV para el puesto de asesor', 4 * D], [S, 'Lo recibimos, Iván. Te avisamos en estos días.', 4 * D - MIN]]);
  // 13 en adelante: el día a día
  const dia = [
    ['Patricia Mamani', 0, { ...espera('Tiene un reclamo'), no_leidos: 3 }, [[E, 'Buenas, pagué dos entradas y solo me llegó una', 26 * MIN], [E, 'Es para mi mamá', 25 * MIN], [E, '¿Me pueden ayudar por favor?', 9 * MIN]]],
    ['Fernando Chávez', 1, { no_leidos: 1 }, [[S, 'Hola, Fernando. El taller de liderazgo empieza el 7 de febrero. ¿Te separo un cupo?', 80 * MIN], [E, 'Sí, para dos personas', 4 * MIN]]],
    ['Gloria Apaza', 0, {}, [[E, '¿La masterclass es virtual?', 3 * H], [S, 'Sí, Gloria. Es por Zoom y el enlace te llega ese mismo día.', 3 * H - MIN]]],
    ['Raúl Benavides', 1, { ...equipo }, [[E, '¿Hacen factura?', 4.2 * H], [S, 'Sí, Raúl. Pásame el RUC y la razón social, por favor.', 4.1 * H, EQUIPO]]],
    ['Milagros Rivas', 0, {}, [[E, 'Ya me inscribí ✅', 6 * H], [S, '¡Qué bueno, Milagros! Te esperamos el viernes a las 7 p. m.', 6 * H - MIN]]],
    [null, 0, { tel: '51987650021' }, [[E, 'Hola', 7 * H], [S, 'Hola, gracias por escribir. ¿En qué te ayudo?', 7 * H - MIN]]],
    ['Teresa Condori', 2, { ...equipo }, [[E, 'No encuentro mi certificado', 8 * H], [S, 'Te lo acabo de mandar al correo, Teresa.', 7.8 * H, EQUIPO], [E, 'Sí, ya lo vi. Muy amable', 7.5 * H]]],
    ['Óscar Villanueva', 1, {}, [[E, '¿Cuánto cuesta el taller?', 21 * H], [S, 'La entrada cuesta S/ 120 y la VIP, S/ 200. ¿Cuál te interesa?', 21 * H - MIN]]],
    ['Nancy Quiroz', 0, {}, [[E, '¿Puedo ir con mi hija de 12 años?', 22 * H], [S, 'Sí, Nancy. Los menores entran con un adulto.', 22 * H - MIN]]],
    ['Julio Espinoza', 1, { ...equipo }, [[E, 'Mañana hago el depósito', 1.2 * D], [S, 'Perfecto, Julio. Te guardo el cupo hasta mañana.', 1.19 * D, EQUIPO]]],
    ['Sofía Delgado', 0, {}, [[E, '¿A qué hora abren puertas?', 1.4 * D], [S, 'Desde las 6 p. m., Sofía.', 1.4 * D - MIN]]],
    ['Hugo Ramírez', 2, { state: 'CERRADA' }, [[E, 'Gracias por la ayuda', 2.1 * D], [S, 'Con gusto, Hugo.', 2.1 * D - MIN, EQUIPO]]],
    ['Verónica Luna', 1, {}, [[E, 'Me interesa el taller, pero viajo ese día', 2.4 * D], [S, 'Te aviso cuando tengamos otra fecha, Verónica.', 2.4 * D - MIN]]],
    ['Andrés Palomino', 0, {}, [[E, '¿Hay estacionamiento?', 2.8 * D], [S, 'Hay uno al frente del auditorio, Andrés.', 2.8 * D - MIN]]],
    ['Claudia Herrera', 1, { ...equipo }, [[E, 'Quiero una cotización para mi empresa', 3.3 * D], [S, 'Claro, Claudia. ¿Para cuántas personas sería?', 3.2 * D, EQUIPO]]],
    ['Wilmer Tapia', 0, {}, [[E, 'Listo, nos vemos allá', 4.5 * D], [S, 'Te esperamos, Wilmer.', 4.5 * D - MIN]]],
    ['Maribel Soto', 2, {}, [[E, '¿Dan certificado?', 5.2 * D], [S, 'Sí, Maribel. Llega a tu correo a los tres días.', 5.2 * D - MIN]]],
    ['Edwin Cáceres', 0, {}, [[E, '¿Transmiten en vivo?', 6.1 * D], [S, 'Esta vez solo es presencial, Edwin.', 6.1 * D - MIN]]],
    ['Yolanda Pinto', 1, {}, [[E, 'Muy linda la charla, gracias', 7.4 * D], [S, 'Gracias a ti por venir, Yolanda.', 7.4 * D - MIN]]],
    ['Percy Aguilar', 0, {}, [[E, '¿Cuándo es la próxima?', 8.6 * D], [S, 'En enero, Percy. Te aviso por aquí.', 8.6 * D - MIN]]],
  ];
  for (const f of dia) chat(...f);
  // Suficientes para probar «Cargar más»
  const nombres = ['Alberto', 'Beatriz', 'César', 'Dora', 'Efraín', 'Flor', 'Gustavo', 'Hilda', 'Ismael', 'Jenny'], apellidos = ['Rojas', 'Salazar', 'Tello', 'Ugarte'];
  const dudas = ['¿Me mandan la información del evento?', '¿Hasta cuándo son las inscripciones?', '¿Se puede pagar en dos partes?', 'Quiero separar un lugar, por favor', '¿Dónde recojo mi entrada?'];
  for (let i = 0; i < 24; i++) chat(nombres[i % 10] + ' ' + apellidos[i % 4], i % 3, {}, [[E, dudas[i % 5], 9 * D + i * 9 * H], [S, 'Te ayudo con eso. ¿Me dices tu nombre completo?', 9 * D + i * 9 * H - MIN]]);
  chat('Pedro Ccori', 2, { archivada: true }, [[S, 'Hola, Pedro. Tu constancia ya está lista.', 4 * D, EQUIPO], [E, 'Gracias', 4 * D - H]]);
  chat('Silvia Montes', 0, { archivada: true }, [[E, 'Ya no podré ir, disculpen', 11 * D], [S, 'No te preocupes, Silvia. Gracias por avisar.', 11 * D - MIN]]);
  // Historia larga en el chat 4, para probar el desplazamiento y «mensajes anteriores»
  const rosa = chats[3], temas = [['¿Qué temas tratarán?', 'Propósito, hábitos y manejo del miedo.'], ['¿Quién da la charla?', 'La doctora Renata Salas, con dos invitados.'], ['¿Dan refrigerio?', 'Sí, hay café y algo ligero en el intermedio.'], ['¿Puedo invitar a una amiga?', 'Claro. Pídele que se inscriba por aquí.'], ['¿Cuánto dura?', 'Dos horas, de 7 a 9 p. m.']];
  const viejos = [];
  for (let i = 0; i < 60; i++) { const [p, r] = temas[i % 5]; const t = 4 * D + (60 - i) * 5 * H; viejos.push([E, p, t], [S, r, t - MIN]); }
  rosa._m.unshift(...viejos.map(([d, t, ms], k) => ({ message_id: uuid('dddddddd', k), direction: d, content: { type: 'text', body: t }, occurred_at: hace(ms), source: d === E ? 'WHATSAPP' : 'RESPUESTA', execution: d === E ? null : 'ACEPTADO', delivery: d === E ? null : 'read' })));
  rosa._m.forEach((m, k) => (m.sequence = k + 1));
}
sembrar();

const FOTO = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 260 300" width="520" height="600"><rect width="260" height="300" fill="#6d1f86"/><rect x="34" y="34" width="192" height="232" rx="16" fill="#fff"/><circle cx="130" cy="82" r="20" fill="#12a594"/><path d="m120 82 7 7 13-14" stroke="#fff" stroke-width="4" fill="none" stroke-linecap="round" stroke-linejoin="round"/><g font-family="Arial, sans-serif" text-anchor="middle"><text x="130" y="128" font-size="15" font-weight="700" fill="#2b1745">¡Yapeaste!</text><text x="130" y="164" font-size="28" font-weight="700" fill="#6d1f86">S/ 120.00</text><text x="130" y="190" font-size="12" fill="#5b5566">Renaser Eventos</text><text x="130" y="208" font-size="11" fill="#5b5566">Operación 0184 2297</text></g><path d="M58 226h144" stroke="#e4dfea" stroke-width="2" stroke-dasharray="5 5"/><rect x="82" y="238" width="96" height="9" rx="4.5" fill="#e4dfea"/></svg>';
/** Un tono suave de 14 segundos, para la nota de voz. */
const VOZ = (() => { const r = 8000, n = r * 14, b = Buffer.alloc(44 + n); b.write('RIFF', 0); b.writeUInt32LE(36 + n, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(r, 24); b.writeUInt32LE(r, 28); b.writeUInt16LE(1, 32); b.writeUInt16LE(8, 34); b.write('data', 36); b.writeUInt32LE(n, 40); for (let k = 0; k < n; k++) b[44 + k] = 128 + 18 * Math.sin(k / 6) * Math.sin(k / 900); return b; })();

const PLANTILLAS = [
  ['retomar_conversacion', 'Hola, {{1}}. Queremos continuar con tu consulta. ¿Te parece si seguimos por aquí?'],
  ['documento_listo', 'Hola, {{1}}. Ya tenemos listo el documento que pediste. Responde a este mensaje y te lo enviamos.'],
  ['recordatorio_de_evento', 'Hola, {{1}}. Tu evento se acerca. Responde a este mensaje si necesitas ayuda.'],
];
const PASES = {
  [uuid('aaaaaaaa', 1)]: { hace: 36 * MIN, resumen: ['Quiere ir al taller de oratoria del 24 de enero.', 'Ya pagó S/ 120 por Yape y mandó la captura.', 'Espera que le confirmen el pago.'] },
  [uuid('aaaaaaaa', 3)]: { hace: 44 * MIN, resumen: ['Está inscrita en la conferencia del viernes.', 'Su entrada salió con otra fecha.', 'Pide que se la corrijan.'] },
  [uuid('aaaaaaaa', 13)]: { hace: 24 * MIN, resumen: ['Pagó dos entradas y le llegó una.', 'La otra es para su mamá.', 'Pide ayuda.'] },
};

const resumen = (c) => { const { _m, ...r } = c; const u = _m.at(-1), e = [..._m].reverse().find((m) => m.direction === E); return { ...r, ultimo_mensaje: u, last_activity: u.occurred_at, last_inbound: e?.occurred_at, window_until: e ? new Date(Date.parse(e.occurred_at) + D).toISOString() : null }; };
const texto = (m) => m.content.body ?? m.content.image?.caption ?? '';
const json = (res, st, b) => { res.writeHead(st, { 'content-type': 'application/json' }); res.end(JSON.stringify(b)); };
const TIPOS = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html; charset=utf-8', '.svg': 'image/svg+xml', '.woff2': 'font/woff2', '.json': 'application/json', '.png': 'image/png', '.ico': 'image/x-icon', '.webmanifest': 'application/manifest+json', '.wasm': 'application/wasm' };
/** Entra sola: guarda una sesión inventada antes de que arranque la app. */
const SESION = '<script>try{sessionStorage.setItem("renaser.sesion","Basic ZGVtbzpkZW1v")}catch(e){}</script>';

/** Sirve unos bytes enteros o el tramo que se pida, como hace falta para adelantar un audio o un video. */
function servir(req, res, cont, cabeceras) {
  const r = req.headers.range?.match(/bytes=(\d+)-(\d*)/);
  if (!r) { res.writeHead(200, { ...cabeceras, 'content-length': cont.length, 'accept-ranges': 'bytes' }); return res.end(cont); }
  const de = +r[1], a = r[2] ? Math.min(+r[2], cont.length - 1) : cont.length - 1;
  res.writeHead(206, { ...cabeceras, 'content-range': 'bytes ' + de + '-' + a + '/' + cont.length, 'content-length': a - de + 1, 'accept-ranges': 'bytes' });
  return res.end(cont.subarray(de, a + 1));
}

/** Los bytes de un archivo ya anotado en ese chat. */
async function recibir(req, res, chat, id) {
  const a = archivos.get(id), partes = [], como = modo;
  if (!a || a.chat !== chat) { req.resume(); return json(res, 404, { code: 'archivo_no_encontrado' }); }
  a.subidas++;
  if (como === 'corta') { req.once('data', () => req.socket.destroy()); return; }
  try {
    for await (const t of req) { partes.push(t); if (como === 'lento') await new Promise((r) => setTimeout(r, 25)); }
  } catch { return; }
  if (como === 'lento') await new Promise((r) => setTimeout(r, 1200));
  if (!archivos.has(id)) return json(res, 409, { code: 'archivo_cancelado' });
  a.bytes ??= Buffer.concat(partes);
  if (a.bytes.length !== a.datos.bytes) { a.bytes = null; return json(res, 400, { code: 'subida_incompleta' }); }
  json(res, 200, { archivo_id: id, estado: 'LISTO' });
}
const ETIQUETA = { image: 'Foto', video: 'Video', audio: 'Audio', sticker: 'Sticker' };

/** Lo que ya se mandó, por su clave. */
const contestados = new Map();

http.createServer(async (req, res) => {
  const u = new URL(req.url, 'http://x'), p = u.pathname, q = u.searchParams;
  if (!p.startsWith('/api/')) {
    if (p === '/__reinicia') { numeros = crearNumeros(+(q.get('numeros') ?? 3)); enviados = []; archivos.clear(); contestados.clear(); modo = 'normal'; ponerStickers(MUESTRAS); sembrar(); return json(res, 200, { chats: chats.length }); }
    if (p === '/__enviados') return json(res, 200, enviados);
    if (p === '/__archivos') { modo = q.get('modo') ?? modo; return json(res, 200, { modo, archivos: [...archivos].map(([id, a]) => ({ id, chat: a.chat, ...a.datos, llegaron: a.bytes?.length ?? 0, subidas: a.subidas })) }); }
    if (p === '/__archivo') { const a = archivos.get(q.get('id')); if (!a?.bytes) return json(res, 404, {}); res.writeHead(200, { 'content-type': a.datos.tipo }); return res.end(a.bytes); }
    if (p === '/__stickers') { ponerStickers((q.get('guardados') ?? '').split(',').filter(Boolean)); return json(res, 200, stickers.map(comoSticker)); }
    if (p === '/__llega') { const c = chats[+(q.get('i') ?? 0)], st = q.get('sticker'); c._m.push({ message_id: randomUUID(), sequence: c._m.length + 1, direction: E, content: st ? { type: 'sticker', sticker: { id: st, mime_type: 'image/webp' } } : { type: 'text', body: q.get('t') ?? 'Hola' }, occurred_at: hace(0), source: 'WHATSAPP' }); c.no_leidos++; c.archivada = false; c.revision++; return json(res, 200, { ok: true }); }
    // La app guarda su copia en el navegador (service worker) y enseñaría la versión anterior: la demo la borra y no guarda nada.
    if (p === '/ngsw.json') return json(res, 404, {});
    if (p === '/ngsw-worker.js') { res.writeHead(200, { 'content-type': 'text/javascript', 'cache-control': 'no-store' }); return fs.createReadStream(path.join(DIST, 'safety-worker.js')).pipe(res); }
    let f = path.join(DIST, decodeURIComponent(p));
    if (!f.startsWith(DIST) || !fs.existsSync(f) || fs.statSync(f).isDirectory()) f = path.join(DIST, 'index.html');
    res.writeHead(200, { 'content-type': TIPOS[path.extname(f)] ?? 'application/octet-stream', 'cache-control': 'no-store' });
    if (f.endsWith('index.html')) return res.end(fs.readFileSync(f, 'utf8').replace('<head>', '<head>' + SESION));
    return fs.createReadStream(f).pipe(res);
  }
  const subida = req.method === 'PUT' && p.match(/^\/api\/bandeja\/conversaciones\/([^/]+)\/archivos\/([^/]+)$/);
  if (subida) return recibir(req, res, subida[1], subida[2]);
  if (p === '/api/bandeja/stickers' && req.method === 'POST') { const partes = []; for await (const t of req) partes.push(t); return guardarSticker(res, Buffer.concat(partes)); }
  let cuerpo = ''; for await (const t of req) cuerpo += t;
  const b = cuerpo ? JSON.parse(cuerpo) : {};
  if (p === '/api/admin/numeros-whatsapp') return json(res, 200, numeros);
  if (p === '/api/bandeja/pendientes') { const l = chats.filter((c) => c.pending && !c.archivada); return json(res, 200, { total: l.length, hayMas: false, items: l.map(resumen) }); }
  if (p === '/api/bandeja/estado') return json(res, 200, { configurada: true, pausada: false });
  if (p === '/api/bandeja/cuentas-de-redes') return json(res, 200, { items: [{ id: IG, red: 'INSTAGRAM', usuario: 'renaser.pe' }] });
  if (p === '/api/bandeja/plantillas') return json(res, 200, { items: PLANTILLAS.map(([name, t]) => ({ name, language: 'es', variables: ['1'], texto: t, botones: [] })) });
  if (p === '/api/bandeja/stickers') return json(res, 200, { items: stickers.map(comoSticker), tope: 200 });
  const st = p.match(/^\/api\/bandeja\/stickers\/([^/]+)(\/\w+)?$/);
  if (st) {
    const s = [...stickers, ...quitados].find((x) => x.id === st[1]);
    if (!s) return json(res, 404, { code: 'sticker_no_encontrado' });
    if (st[2] === '/medio') { res.writeHead(200, { 'content-type': 'image/webp', 'cache-control': 'private, max-age=31536000, immutable', 'x-content-type-options': 'nosniff' }); return res.end(s._b); }
    const i = stickers.indexOf(s), j = quitados.indexOf(s);
    if (req.method === 'DELETE' && i >= 0) quitados.push(...stickers.splice(i, 1));
    if (st[2] === '/recuperar' && j >= 0) { stickers.push(...quitados.splice(j, 1)); stickers.sort((x, y) => y._n - x._n); }
    res.writeHead(204); return res.end();
  }
  if (p === '/api/bandeja/conversaciones') {
    let l = chats.map(resumen); const s = q.get('search')?.toLowerCase();
    const po = q.get('postulantes') ?? 'excluir'; if (po === 'solo') l = l.filter((c) => c.postulante); if (po === 'excluir') l = l.filter((c) => !c.postulante);
    if (q.get('state')) l = l.filter((c) => c.state === q.get('state'));
    if (q.get('pending')) l = l.filter((c) => c.pending);
    if (q.get('noLeidas')) l = l.filter((c) => c.no_leidos || c.marcada_no_leida);
    if (q.has('archivadas')) l = l.filter((c) => String(c.archivada) === q.get('archivadas'));
    if (q.get('cuenta')) l = l.filter((c) => c.cuentaId === q.get('cuenta'));
    if (q.get('red')) l = l.filter((c) => c.canal.toLowerCase() === q.get('red').toLowerCase());
    if (s) {
      const digitos = s.replace(/\D/g, '');
      l = l.map((c) => {
        if ((c.nombre ?? '').toLowerCase().includes(s) || (digitos && c.interlocutor.includes(digitos))) return c;
        const m = [...chats.find((x) => x.conversation_id === c.conversation_id)._m].reverse().find((x) => texto(x).toLowerCase().includes(s));
        return m ? { ...c, coincidencia: texto(m) } : null;
      }).filter(Boolean);
    }
    l.sort((a, z) => z.fijada - a.fijada || Date.parse(z.last_activity) - Date.parse(a.last_activity));
    const d = +(q.get('cursor') ?? 0), lim = +(q.get('limit') ?? 30);
    const visibles = chats.filter((c) => !c.archivada && !c.postulante);
    return json(res, 200, {
      items: l.slice(d, d + lim), next_cursor: l.length > d + lim ? String(d + lim) : null, total: l.length, total_en_todas: l.length, archivadas_total: chats.filter((c) => c.archivada).length,
      no_leidas_por_cuenta: [...numeros.map((n) => n.id), IG].map((id) => ({ cuentaId: id, no_leidas: visibles.filter((c) => c.cuentaId === id && (c.no_leidos || c.marcada_no_leida)).length, esperan: visibles.filter((c) => c.cuentaId === id && c.state === 'PENDIENTE_HUMANO').length })).filter((x) => x.no_leidas || x.esperan),
    });
  }
  const m = p.match(/^\/api\/bandeja\/conversaciones\/([^/]+)\/(\w[\w-]*)(?:\/([^/]+)(\/(?:medio|sticker))?)?/);
  if (m) {
    const c = chats.find((x) => x.conversation_id === m[1]); if (!c) return json(res, 404, { code: 'x' });
    // Un envío en duda detiene lo demás de su chat hasta que se confirma o se pulsa «Seguir sin esperar».
    const enDuda = c._m.find((x) => x.dudoso_desde);
    if (p.endsWith('/seguir') && req.method === 'POST') {
      const x = c._m.find((y) => y.message_id === m[3]);
      if (x) x.dudoso_desde = null;
      c._m.filter((y) => y.execution === 'PENDIENTE').forEach((y) => Object.assign(y, { execution: 'ACEPTADO', delivery: 'delivered' }));
      return x ? json(res, 200, { envio_id: x.message_id, execution: x.execution, revision: c.revision }) : json(res, 404, { code: 'envio_no_disponible' });
    }
    if (m[2] === 'marcas') { if (b.leida === true) { c.no_leidos = 0; c.marcada_no_leida = false; } if (b.leida === false) c.marcada_no_leida = true; if ('fijada' in b) c.fijada = b.fijada; if ('archivada' in b) c.archivada = b.archivada; return json(res, 200, resumen(c)); }
    if (m[2] === 'atencion') {
      if (b.expected_revision !== c.revision) return json(res, 409, { code: 'revision_obsoleta' });
      if (enDuda && b.action !== 'TOMAR') return json(res, 409, { code: 'despacho_pendiente' });
      c.revision++; c.state = { TOMAR: 'TOMADA', DEVOLVER: 'AUTOMATICA', CERRAR: 'CERRADA' }[b.action]; c.pending = false; c.responsable = b.action === 'TOMAR' ? 'CONSOLA' : null; if (b.action !== 'TOMAR') c.pase = null;
      const r = resumen(c); return json(res, 200, { conversation_id: c.conversation_id, state: c.state, revision: c.revision, operador_id: null, window_until: r.window_until, ...(c.state === 'TOMADA' ? { subject_ref: { a: 1 }, authorization_ref: { id: randomUUID(), revision: 1 } } : {}) });
    }
    if (m[2] === 'archivos') {
      if (req.method === 'DELETE') { const a = archivos.get(m[3]); if (a?.clave) return json(res, 409, { code: 'archivo_ya_enviado' }); if (a?.chat === c.conversation_id) archivos.delete(m[3]); res.writeHead(204); return res.end(); }
      if (modo === 'bot-anterior') return json(res, 409, { code: 'bot_sin_archivos' });
      if (modo === 'ventana') return json(res, 409, { code: 'ventana_cerrada' });
      if (c.canal !== 'WHATSAPP') return json(res, 422, { code: 'solo_whatsapp' });
      const previo = archivos.get(b.archivo_id);
      if (previo && previo.chat !== c.conversation_id) return json(res, 409, { code: 'archivo_distinto' });
      if (b.sticker_id) {
        const s = [...stickers, ...quitados].find((x) => x.id === b.sticker_id);
        if (modo === 'bot-sin-stickers') return json(res, 409, { code: 'bot_sin_stickers' });
        if (modo === 'corta') return req.socket.destroy();
        if (modo === 'lento') await new Promise((r) => setTimeout(r, 1500));
        if (!s) return json(res, 404, { code: 'sticker_no_encontrado' });
        // Como el CRM: el chat se queda con su copia.
        if (!previo) archivos.set(b.archivo_id, { chat: c.conversation_id, datos: { ...b, nombre: 'Sticker' }, bytes: s._b, clave: null, subidas: 0 });
        return json(res, 200, { archivo_id: b.archivo_id, estado: 'LISTO' });
      }
      if (!previo) archivos.set(b.archivo_id, { chat: c.conversation_id, datos: b, bytes: null, clave: null, subidas: 0 });
      return json(res, 200, { archivo_id: b.archivo_id, estado: previo?.bytes ? 'LISTO' : 'SUBIENDO' });
    }
    if (m[4] === '/sticker') {
      const de = q.has('archivo') ? archivos.get(m[3])?.bytes : c._m.find((x) => x.message_id === m[3])?.content.sticker;
      return de ? guardarSticker(res, q.has('archivo') ? de : deMuestra(de.id)) : json(res, 404, { code: 'sticker_no_disponible' });
    }
    if (m[4] && q.has('archivo')) {
      const a = archivos.get(m[3]);
      if (!a?.bytes || a.chat !== c.conversation_id) return json(res, 404, { code: 'medio_no_disponible' });
      return servir(req, res, a.bytes, { 'content-type': a.datos.tipo, 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', ...(a.datos.clase === 'document' ? { 'content-disposition': 'attachment' } : {}) });
    }
    if (m[4]) {
      const { type: tipo, sticker } = c._m.find((x) => x.message_id === m[3])?.content ?? {};
      if (sticker) return servir(req, res, deMuestra(sticker.id), { 'content-type': 'image/webp' });
      const cont = tipo === 'audio' ? VOZ : tipo === 'image' ? Buffer.from(FOTO) : Buffer.from('%PDF-1.4\n%%EOF'), ct = { audio: 'audio/wav', image: 'image/svg+xml' }[tipo] ?? 'application/pdf';
      return servir(req, res, cont, { 'content-type': ct });
    }
    if (m[2] === 'mensajes' && req.method === 'POST') {
      await new Promise((r) => setTimeout(r, 500));
      // Como el bot: la misma clave es el mismo envío, y contesta lo mismo sin mandarlo otra vez.
      const clave = req.headers['idempotency-key'];
      if (contestados.has(clave)) return json(res, 200, contestados.get(clave));
      if (b.expected_revision !== c.revision) return json(res, 409, { code: 'revision_obsoleta' });
      let contenido = b.content, archivo = null;
      if (b.content.type === 'archivo') {
        archivo = archivos.get(b.content.archivo_id);
        if (!archivo?.bytes || archivo.chat !== c.conversation_id) return json(res, 404, { code: 'archivo_no_encontrado' });
        if (archivo.clave && archivo.clave !== clave && !archivo.fallo) return json(res, 409, { code: 'archivo_ya_enviado' });
        archivo.clave = clave;
        const { archivo_id, clase, nombre, tipo, bytes, nota_de_voz, ancho = null, alto = null, segundos = null } = archivo.datos;
        contenido = { type: 'media', kind: clase, archivo_id, ...(b.content.caption ? { caption: b.content.caption } : {}), ...(nota_de_voz ? { voice: true } : {}), ...(clase === 'document' ? { filename: nombre } : {}), archivo: { nombre, tipo, bytes, ancho, alto, segundos } };
        archivo.fallo = modo === 'falla';
      } else if (!['text', 'template'].includes(b.content.type)) return json(res, 422, { code: 'contenido_no_permitido' });
      c.revision++;
      const plantilla = b.content.type === 'template' ? { texto: (PLANTILLAS.find(([n]) => n === b.content.name)?.[1] ?? '').replace('{{1}}', b.content.variables?.['1'] ?? ''), botones: [] } : null;
      const nuevo = { message_id: randomUUID(), sequence: c._m.length + 1, direction: S, content: contenido, occurred_at: hace(0), source: 'MANUAL', execution: 'ACEPTADO', delivery: 'sent', dudoso_desde: null, ...(plantilla ? { plantilla } : {}) };
      c._m.push(nuevo);
      enviados.push(archivo ? { chat: c.conversation_id, texto: archivo.datos.nota_de_voz ? 'Nota de voz' : ETIQUETA[archivo.datos.clase] ?? archivo.datos.nombre, archivo: archivo.datos.archivo_id, ...(b.content.caption ? { pie: b.content.caption } : {}) }
        : { chat: c.conversation_id, texto: b.content.body ?? b.content.name });
      if (modo === 'duda') { modo = 'normal'; Object.assign(nuevo, { execution: 'INCIERTO', delivery: null, dudoso_desde: hace(3 * MIN) }); }
      else if (enDuda) Object.assign(nuevo, { execution: 'PENDIENTE', delivery: null });
      else if (archivo?.fallo) setTimeout(() => (nuevo.delivery = 'failed'), 1000);
      else { setTimeout(() => (nuevo.delivery = 'delivered'), 2500); setTimeout(() => (nuevo.delivery = 'read'), 7000); }
      contestados.set(clave, { envio_id: randomUUID(), execution: 'ACEPTADO', revision: c.revision });
      return json(res, 200, contestados.get(clave));
    }
    if (m[2] === 'mensajes') { const l = [...c._m].reverse(), d = +(q.get('cursor') ?? 0); return json(res, 200, { items: l.slice(d, d + 50), next_cursor: l.length > d + 50 ? String(d + 50) : null }); }
    if (m[2] === 'pase') { const pase = PASES[c.conversation_id]; return pase && c.pase ? json(res, 200, { motivo: c.pase.motivo, motivo_texto: c.pase.motivo_texto, estado: 'ABIERTO', abierto_en: hace(pase.hace), resumen: pase.resumen, alertas: [] }) : json(res, 404, {}); }
    return json(res, 404, {});
  }
  // Lo que pide el resto del CRM alrededor del chat: vacío, sin errores.
  if (p === '/api/eventos') return json(res, 200, []);
  if (p === '/api/asistentes') return json(res, 200, { content: [], totalElements: 0 });
  if (process.env.VER_API) console.log('sin respuesta inventada:', req.method, p);
  json(res, 404, {});
}).listen(PUERTO, '127.0.0.1', () => console.log('http://127.0.0.1:' + PUERTO + '/conversaciones'));
