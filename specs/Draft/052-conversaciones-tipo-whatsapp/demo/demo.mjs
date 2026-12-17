// Demo de la pantalla con los mismos datos inventados del diseño elegido (propuesta B): `npx ng build` en crm-ui y luego `node demo.mjs`. Se abre en http://127.0.0.1:4399/conversaciones con cualquier clave.
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path'; import { randomUUID } from 'node:crypto';
const DIST = process.argv[2] ?? path.resolve(import.meta.dirname, '../../../../crm-ui/dist/crm-ui/browser'); const PUERTO = +(process.argv[3] ?? 4399);
const MIN = 60e3, H = 60 * MIN, D = 24 * H; const hace = (ms) => new Date(Date.now() - ms).toISOString();
const N = ['11111111-1111-4111-8111-111111111111', '22222222-2222-4222-8222-222222222222', '33333333-3333-4333-8333-333333333333', '55555555-5555-4555-8555-555555555555'];
const IG = '44444444-4444-4444-8444-444444444444';
const numeros = [['Eventos', '51900000101'], ['Ventas', '51900000102'], ['Consultoría', '51900000103'], ['Soporte', '51900000104']].map(([nombre, v], i) => ({ id: N[i], nombre, numeroVisible: v, proposito: 'EVENTOS', bienvenida: null, guia: null, estado: 'ACTIVO', principal: !i, coexistencia: i === 1, ultimoAviso: null, revision: 1 }));
const chats = [];
function chat(nombre, i, o = {}, msgs = []) {
  const id = randomUUID(); const c = { conversation_id: id, account_id: N[0], interlocutor: '5199900' + String(1000 + chats.length), nombre, state: 'AUTOMATICA', revision: 3, responsable: null, operador_id: null, pending: false, canal: 'WHATSAPP', cuentaId: N[i], numeroVisible: numeros[i]?.numeroVisible, no_leidos: 0, marcada_no_leida: false, archivada: false, fijada: false, ...o };
  c._m = msgs.map(([d, t, ms, x = {}], k) => ({ message_id: randomUUID(), sequence: k + 1, direction: d, content: typeof t === 'string' ? { type: 'text', body: t } : t, occurred_at: hace(ms), source: d === 'ENTRANTE' ? 'WHATSAPP' : 'RESPUESTA', execution: d === 'ENTRANTE' ? null : 'ACEPTADO', delivery: d === 'ENTRANTE' ? null : 'read', ...x }));
  chats.push(c); return c;
}
const E = 'ENTRANTE', S = 'SALIENTE', MAN = { source: 'MANUAL' };
const F = (nombre) => ({ contacto: { id: randomUUID(), nombre } }), BOT = {};
const FOTO = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 260 170" width="520" height="340"><rect width="260" height="170" fill="#5b2a86"/><rect x="62" y="14" width="136" height="168" rx="10" fill="#fff"/><circle cx="130" cy="44" r="14" fill="#12a594"/><path d="m123 44 5 5 9-10" stroke="#fff" stroke-width="3" fill="none"/><rect x="88" y="70" width="84" height="9" rx="4" fill="#2b1745"/><rect x="100" y="87" width="60" height="16" rx="5" fill="#5b2a86"/><g fill="#cfc7da"><rect x="80" y="116" width="100" height="6" rx="3"/><rect x="80" y="130" width="72" height="6" rx="3"/><rect x="80" y="144" width="88" height="6" rx="3"/></g></svg>';
/** Un tono suave de 14 segundos, para la nota de voz. */
const VOZ = (() => { const r = 8000, n = r * 14, b = Buffer.alloc(44 + n); b.write('RIFF', 0); b.writeUInt32LE(36 + n, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(r, 24); b.writeUInt32LE(r, 28); b.writeUInt16LE(1, 32); b.writeUInt16LE(8, 34); b.write('data', 36); b.writeUInt32LE(n, 40); for (let k = 0; k < n; k++) b[44 + k] = 128 + 18 * Math.sin(k / 6) * Math.sin(k / 900); return b; })();
chat('Lucía Paredes', 1, { ...F('Lucía Paredes'), state: 'PENDIENTE_HUMANO', pending: true, no_leidos: 2, fijada: true, pase: { motivo: 'PIDE_PERSONA', motivo_texto: 'Pidió hablar con alguien por el pago' } }, [
  [E, 'Hola, vi el taller de oratoria. ¿Todavía hay cupos?', 57 * MIN], [S, 'Hola, Lucía. Sí, quedan cupos para el sábado 24 de enero. La entrada cuesta S/ 120.', 57 * MIN, BOT],
  [E, { type: 'document', document: { id: 'd', filename: 'Voucher anterior.pdf' } }, 56 * MIN],
  [E, { type: 'image', image: { id: 'i', caption: 'Ya hice el Yape, ¿me confirman?' } }, 35 * MIN], [E, { type: 'audio', audio: { id: 'a' } }, 18 * MIN]]);
chat('Marco Quispe', 0, { ...F('Marco Quispe'), state: 'TOMADA', responsable: 'CONSOLA' }, [[E, '¿Puedo llevar a mi hermano a la conferencia?', 39 * MIN], [S, 'Claro, Marco. Solo necesito su nombre para separar la entrada.', 28 * MIN, MAN], [E, 'Se llama Iván Quispe', 25 * MIN], [S, 'Listo, los dos quedaron inscritos.', 23 * MIN, { ...MAN, delivery: 'delivered' }]]);
chat('Carmen Flores', 0, { ...F('Carmen Flores'), state: 'PENDIENTE_HUMANO', pending: true, no_leidos: 1, pase: { motivo: 'PIDE_PERSONA', motivo_texto: 'El QR le salió con otra fecha' } }, [[E, 'Me llegó el QR, pero dice otro día. ¿Me ayudan?', 44 * MIN], [S, 'Le paso tu caso a una persona del equipo. Te escribirá por aquí.', 44 * MIN], [E, 'Gracias, espero', 42 * MIN]]);
chat('Rosa Huamán', 0, F('Rosa Huamán'), [[E, '¿Dónde será la conferencia?', 62 * MIN], [S, 'Será en el auditorio principal, en Arequipa. ¿Quieres que te ayude a inscribirte?', 61 * MIN, { delivery: 'delivered' }]]);
chat(null, 1, {}, [[E, 'Buenas, información por favor', 108 * MIN], [S, 'Hola, gracias por escribir. ¿Sobre qué evento quieres información?', 107 * MIN, { delivery: 'sent' }]]);
chat('Ana Belén Ríos', 2, { ...F('Ana Belén Ríos'), state: 'TOMADA', responsable: 'CONSOLA' }, [[E, '¿Me mandan la propuesta para 30 personas?', 23 * H + 8 * MIN], [S, 'Hola, Ana. La estamos preparando y te la envío mañana.', 22 * H + 50 * MIN, MAN]]);
chat('Diego Salas', 2, { ...F('Diego Salas'), state: 'TOMADA', responsable: 'CONSOLA' }, [[E, '¿La cotización incluye los materiales?', 3 * D], [S, 'Sí, incluye materiales y certificados. ¿La aprobamos para enero?', 3 * D - 15 * MIN, MAN]]);
chat('Jorge Medina', 3, { ...F('Jorge Medina'), state: 'CERRADA' }, [[E, 'Ya pude entrar, gracias', 3 * D + 4 * H], [S, 'Qué bueno, Jorge. Aquí estamos para lo que necesites.', 3 * D + 4 * H - 2 * MIN, MAN]]);
chat('Lucía Torres', null, { canal: 'INSTAGRAM', cuentaId: IG, numeroVisible: null, usuario: 'lucia.torres', origen: { tipo: 'COMENTARIO', red: 'INSTAGRAM', usuario: 'lucia.torres', titulo: 'Taller de liderazgo' } }, [[E, 'Info por favor 🙏', 4 * D]]);
chat('Elena Vargas', 3, { ...F('Elena Vargas'), state: 'TOMADA', responsable: 'CONSOLA' }, [[E, '¿Me pasan el número de cuenta?', 5 * D], [S, 'Claro, Elena. Te lo envío por aquí.', 5 * D - H, { ...MAN, execution: 'RECHAZADO', delivery: 'failed' }]]);
chat('Iván Soto', 0, { postulante: true }, [[E, 'Envié mi CV', 4 * D], [S, 'Lo recibimos, Iván. Te avisamos en estos días.', 4 * D - MIN]]);
for (let i = 0; i < 40; i++) chat(`Persona ${i + 1}`, i % 4, {}, [[E, `Consulta número ${i + 1} sobre el evento`, 6 * D + i * 7 * H]]);
chat('Pedro Ccori', 3, { archivada: true }, [[S, 'Hola, Pedro. Tu prueba del puesto ya está disponible.', 4 * D]]);
const largo = chats[3]; for (let i = 0; i < 120; i++) largo._m.unshift({ ...largo._m[0], message_id: randomUUID(), direction: i % 2 ? E : S, source: i % 2 ? 'WHATSAPP' : 'RESPUESTA', execution: i % 2 ? null : 'ACEPTADO', delivery: i % 2 ? null : 'read', content: { type: 'text', body: `Mensaje anterior ${120 - i}` }, occurred_at: hace(2 * D + i * 20 * MIN) });
largo._m.forEach((m, k) => (m.sequence = k + 1));
const resumen = (c) => { const { _m, ...r } = c; const u = _m.at(-1), e = [..._m].reverse().find((m) => m.direction === E); return { ...r, ultimo_mensaje: u, last_activity: u.occurred_at, last_inbound: e?.occurred_at, window_until: e ? new Date(Date.parse(e.occurred_at) + D).toISOString() : null }; };
const json = (res, st, b) => { res.writeHead(st, { 'content-type': 'application/json' }); res.end(JSON.stringify(b)); };
export const fallo = { modo: null };
http.createServer(async (req, res) => {
  const u = new URL(req.url, 'http://x'); const p = u.pathname; const q = u.searchParams;
  if (!p.startsWith('/api/')) {
    if (p === '/__fallo') { fallo.modo = q.get('m'); return json(res, 200, {}); }
    if (p === '/__llega') { const c = chats[+q.get('i')]; c._m.push({ message_id: randomUUID(), sequence: c._m.length + 1, direction: E, content: { type: 'text', body: q.get('t') }, occurred_at: hace(0), source: 'WHATSAPP' }); c.no_leidos++; c.revision++; return json(res, 200, {}); }
    // La app guarda su copia en el navegador (service worker) y enseñaría la versión anterior: la demo la borra y no guarda nada.
    if (p === '/ngsw.json') return json(res, 404, {});
    if (p === '/ngsw-worker.js') { res.writeHead(200, { 'content-type': 'text/javascript', 'cache-control': 'no-store' }); return fs.createReadStream(path.join(DIST, 'safety-worker.js')).pipe(res); }
    let f = path.join(DIST, p); if (!fs.existsSync(f) || fs.statSync(f).isDirectory()) f = path.join(DIST, 'index.html');
    const t = { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html', '.svg': 'image/svg+xml', '.woff2': 'font/woff2', '.json': 'application/json', '.png': 'image/png' }[path.extname(f)] ?? 'application/octet-stream';
    res.writeHead(200, { 'content-type': t, 'cache-control': 'no-store' }); return fs.createReadStream(f).pipe(res);
  }
  let cuerpo = ''; for await (const t of req) cuerpo += t; const b = cuerpo ? JSON.parse(cuerpo) : {};
  if (p === '/api/admin/numeros-whatsapp') return json(res, 200, numeros);
  if (p === '/api/bandeja/pendientes') { const l = chats.filter((c) => c.pending); return json(res, 200, { total: l.length, hayMas: false, items: l.map(resumen) }); }
  if (p === '/api/bandeja/estado') return json(res, 200, { configurada: true, pausada: false });
  if (p === '/api/bandeja/cuentas-de-redes') return json(res, 200, { items: [{ id: IG, red: 'INSTAGRAM', usuario: 'renaser.pe' }] });
  if (p === '/api/bandeja/plantillas') return json(res, 200, { items: [['retomar_conversación', 'Hola, {{1}}. Queremos continuar con tu consulta. ¿Te parece si seguimos por aquí?'], ['documento_listo', 'Hola, {{1}}. Ya tenemos listo el documento que pediste. Responde a este mensaje y te lo enviamos.'], ['recordatorio_de_evento', 'Hola, {{1}}. Tu evento se acerca. Responde a este mensaje si necesitas ayuda.']].map(([name, texto]) => ({ name, language: 'es', variables: ['1'], texto, botones: [] })) });
  if (p === '/api/bandeja/conversaciones') {
    let l = chats.map(resumen); const s = q.get('search')?.toLowerCase();
    const po = q.get('postulantes') ?? 'excluir'; if (po === 'solo') l = l.filter((c) => c.postulante); if (po === 'excluir') l = l.filter((c) => !c.postulante);
    if (q.get('state')) l = l.filter((c) => c.state === q.get('state')); if (q.get('pending')) l = l.filter((c) => c.pending);
    if (q.get('noLeidas')) l = l.filter((c) => c.no_leidos || c.marcada_no_leida); if (q.has('archivadas')) l = l.filter((c) => String(c.archivada) === q.get('archivadas'));
    if (q.get('cuenta')) l = l.filter((c) => c.cuentaId === q.get('cuenta')); if (q.get('red')) l = l.filter((c) => c.canal === q.get('red'));
    if (s) l = l.filter((c) => c.interlocutor.includes(s) || (c.nombre ?? '').toLowerCase().includes(s) || chats.find((x) => x.conversation_id === c.conversation_id)._m.some((m) => (m.content.body ?? '').toLowerCase().includes(s)));
    l.sort((a, z) => (z.fijada - a.fijada) || Date.parse(z.last_activity) - Date.parse(a.last_activity));
    const d = +(q.get('cursor') ?? 0), lim = +(q.get('limit') ?? 30); const g = {}; for (const c of chats) if (!c.archivada && !c.postulante && (c.no_leidos || c.marcada_no_leida)) g[c.cuentaId] = (g[c.cuentaId] ?? 0) + 1;
    return json(res, 200, { items: l.slice(d, d + lim), next_cursor: l.length > d + lim ? String(d + lim) : null, total: l.length, total_en_todas: l.length, archivadas_total: chats.filter((c) => c.archivada).length, no_leidas_por_cuenta: numeros.map((n) => ({ cuentaId: n.id, no_leidas: g[n.id] ?? 0, esperan: chats.filter((c) => c.cuentaId === n.id && !c.archivada && c.state === 'PENDIENTE_HUMANO').length })).filter((x) => x.no_leidas || x.esperan) });
  }
  const m = p.match(/^\/api\/bandeja\/conversaciones\/([^/]+)\/(\w[\w-]*)(?:\/([^/]+)\/medio)?/);
  if (m) {
    const c = chats.find((x) => x.conversation_id === m[1]); if (!c) return json(res, 404, { code: 'x' });
    if (m[2] === 'marcas') { if (b.leida === true) { c.no_leidos = 0; c.marcada_no_leida = false; } if (b.leida === false) c.marcada_no_leida = true; if ('fijada' in b) c.fijada = b.fijada; if ('archivada' in b) c.archivada = b.archivada; return json(res, 200, resumen(c)); }
    if (m[2] === 'atencion') { if (b.expected_revision !== c.revision) return json(res, 409, { code: 'revision_obsoleta' }); c.revision++; c.state = { TOMAR: 'TOMADA', DEVOLVER: 'AUTOMATICA', CERRAR: 'CERRADA' }[b.action]; c.pending = false; c.responsable = b.action === 'TOMAR' ? 'CONSOLA' : null; const r = resumen(c); return json(res, 200, { conversation_id: c.conversation_id, state: c.state, revision: c.revision, operador_id: null, window_until: r.window_until, ...(c.state === 'TOMADA' ? { subject_ref: { a: 1 }, authorization_ref: { id: randomUUID(), revision: 1 } } : {}) }); }
    if (m[3]) {
      const tipo = c._m.find((x) => x.message_id === m[3])?.content.type; const b = tipo === 'audio' ? VOZ : tipo === 'image' ? Buffer.from(FOTO) : Buffer.from('%PDF-1.4\n%%EOF'); const ct = { audio: 'audio/wav', image: 'image/svg+xml' }[tipo] ?? 'application/pdf';
      const r = req.headers.range?.match(/bytes=(\d+)-(\d*)/); if (!r) { res.writeHead(200, { 'content-type': ct, 'content-length': b.length, 'accept-ranges': 'bytes' }); return res.end(b); }
      const de = +r[1], a = r[2] ? +r[2] : b.length - 1; res.writeHead(206, { 'content-type': ct, 'content-range': `bytes ${de}-${a}/${b.length}`, 'content-length': a - de + 1, 'accept-ranges': 'bytes' }); return res.end(b.subarray(de, a + 1));
    }
    if (m[2] === 'mensajes' && req.method === 'POST') { await new Promise((r) => setTimeout(r, 700)); if (fallo.modo === '503') { fallo.modo = null; return json(res, 503, { code: 'bandeja_no_disponible' }); } if (b.expected_revision !== c.revision) return json(res, 409, { code: 'revision_obsoleta' }); c.revision++; c._m.push({ message_id: randomUUID(), sequence: c._m.length + 1, direction: S, content: b.content, occurred_at: hace(0), source: 'MANUAL', execution: 'ACEPTADO', delivery: 'sent' }); return json(res, 200, { envio_id: randomUUID(), execution: 'ACEPTADO', revision: c.revision }); }
    if (m[2] === 'mensajes') { const l = [...c._m].reverse(); const d = +(q.get('cursor') ?? 0); return json(res, 200, { items: l.slice(d, d + 50), next_cursor: l.length > d + 50 ? String(d + 50) : null }); }
    if (m[2] === 'pase') return c.pase ? json(res, 200, { id: randomUUID(), motivo: 'PIDE_PERSONA', motivo_texto: c.pase.motivo_texto, estado: 'ABIERTO', abierto_en: hace(36 * MIN), resumen: ['Quiere ir al taller de oratoria del 24 de enero.', 'Ya pagó por Yape y mandó la captura.', 'Espera que le confirmen el pago.'], alertas: [] }) : json(res, 404, {});
  }
  if (p.startsWith('/api/conversaciones/')) return json(res, 404, {});
  json(res, p.includes('asistentes') ? 200 : 404, {});
}).listen(PUERTO, '127.0.0.1');
