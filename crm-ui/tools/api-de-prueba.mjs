#!/usr/bin/env node
/**
 * API de prueba para ensayar el ciclo completo sin backend.
 *
 * Sirve las landings ya empaquetadas y responde los endpoints que tocan el
 * registro y la puerta, firmando y verificando tickets con Ed25519 de verdad.
 * No simula la criptografía: usa las mismas primitivas que el TicketSigner de
 * Java, de modo que si el escáner acepta estos códigos es porque la firma
 * cuadra, no porque nadie la mire.
 *
 * Escucha en el 8080, que es a donde `ng serve` manda `/api`. Así el escáner en
 * localhost:4200 pide la clave pública aquí y valida los QR que pintó la
 * landing, que es justo lo que no se podía probar por separado.
 *
 * Uso:
 *   npm run landing -- --local     # landings apuntando a este servidor
 *   npm run api:prueba             # levanta el 8080
 *   npm start                      # el CRM en el 4200, en otra terminal
 *
 * Después: http://localhost:8080 para inscribirse, http://localhost:4200/escaner
 * para leer el código. Lo que guarda vive en memoria: al reiniciar se olvida
 * todo menos la clave, que se conserva en tools/.clave-prueba.pem para que los
 * QR de antes del reinicio sigan valiendo.
 */
import { createServer } from 'node:http';
import { existsSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  createHash, createPrivateKey, createPublicKey, generateKeyPairSync, randomUUID, sign, verify,
} from 'node:crypto';

const AQUI = dirname(fileURLToPath(import.meta.url));
const LANDINGS = resolve(AQUI, '../../Landing page/publicar');
const ARCHIVO_CLAVE = join(AQUI, '.clave-prueba.pem');
const PUERTO = Number(process.env.PUERTO ?? 8080);

// ------------------------------------------------------- claves y codificación

// La misma clave que usa generar-qr-prueba.mjs --guardar: los códigos impresos
// en el terminal y los de la landing valen para el mismo escáner.
let privateKey;
if (existsSync(ARCHIVO_CLAVE)) {
  privateKey = createPrivateKey(readFileSync(ARCHIVO_CLAVE, 'utf8'));
} else {
  privateKey = generateKeyPairSync('ed25519').privateKey;
  writeFileSync(ARCHIVO_CLAVE, privateKey.export({ type: 'pkcs8', format: 'pem' }));
}
const publicKey = createPublicKey(privateKey);
const SPKI = publicKey.export({ type: 'spki', format: 'der' });

const b64url = (b) => Buffer.from(b).toString('base64')
  .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const deB64url = (t) => Buffer.from(t.replace(/-/g, '+').replace(/_/g, '/'), 'base64');

// ------------------------------------------------------- el evento

const ZONA = '-05:00';
const config = leerConfig();
const DIAS = (config.dias ?? ['2026-09-16', '2026-09-17', '2026-09-18', '2026-09-19'])
  .map((fecha) => ({ diaEventoId: uuidDe(`dia:${fecha}`), fecha }));
// Cada sesión es un evento propio; este banco de pruebas usa el primero.
const SLUG = Object.values(config.eventosPorDia ?? {})[0] ?? 'renaser-riqueza-16';
const EVENTO = { id: uuidDe('evento'), nombre: 'RENASER WEEK', slug: SLUG };

const asistentes = new Map();     // id -> asistente
const porTelefono = new Map();    // telefono -> id
const tickets = new Map();        // token -> { ticketId, asistenteId, diaEventoId, exp }
const escaneos = new Map();       // ticketId -> { escaneadoEn, dispositivoId }

// ------------------------------------------------------- rutas

const rutas = {
  'POST /api/intake': (cuerpo) => {
    if (!cuerpo.consentimiento?.aceptado) return [422, { code: 'SIN_CONSENTIMIENTO' }];
    if (!/^\+[1-9]\d{7,14}$/.test(cuerpo.telefono ?? '')) return [400, { code: 'TELEFONO_INVALIDO' }];

    const pedidos = cuerpo.dias?.length ? cuerpo.dias : DIAS.map((d) => d.fecha);
    const dias = DIAS.filter((d) => pedidos.includes(d.fecha));
    if (dias.length === 0) return [422, { code: 'REGISTRO_CERRADO' }];

    // Idempotente por teléfono, igual que el intake real.
    const existente = porTelefono.get(cuerpo.telefono);
    const asistente = existente
      ? asistentes.get(existente)
      : nuevoAsistente(cuerpo);

    for (const dia of dias) {
      if (!asistente.dias.includes(dia.fecha)) asistente.dias.push(dia.fecha);
    }

    // Esto es lo que aún no devuelve el backend real: ver docs/P3-landing-y-entrada.md §2.
    const emitidos = dias.map((dia) => emitirSiFalta(asistente.id, dia));

    log(`intake ${existente ? '200' : '201'} ${asistente.nombre} <${cuerpo.telefono}> → ${dias.map((d) => d.fecha).join(', ')}`);
    return [existente ? 200 : 201, {
      asistenteId: asistente.id,
      estado: asistente.estado,
      diasInscritos: dias.map((d) => d.diaEventoId),
      tickets: emitidos,
    }];
  },

  'GET /api/checkin/clave-publica': () => [200, { alg: 'Ed25519', publicKey: SPKI.toString('base64') }],

  'POST /api/checkin/scan': (cuerpo) => [200, verificar(cuerpo)],

  'POST /api/checkin/scan/lote': (cuerpo) => [200, (cuerpo ?? []).map(verificar)],

  'GET /api/eventos': () => [200, [EVENTO]],

  'GET /api/asistentes': () => [200, {
    items: [...asistentes.values()].map(resumen),
    total: asistentes.size,
  }],
};

/** Verificación real: firma, caducidad y un solo uso por ticket. */
function verificar({ token, dispositivoId, escaneadoEn }) {
  const partes = (token ?? '').split('.');
  if (partes.length !== 2) return { token, resultado: 'INVALIDO' };

  const carga = deB64url(partes[0]);
  const firma = deB64url(partes[1]);
  if (firma.length !== 64 || !verify(null, carga, publicKey, firma)) {
    log(`scan INVALIDO (firma) desde ${dispositivoId}`);
    return { token, resultado: 'INVALIDO' };
  }

  let claims;
  try { claims = JSON.parse(carga.toString('utf8')); }
  catch { return { token, resultado: 'INVALIDO' }; }

  if (claims.e * 1000 <= Date.now()) {
    log(`scan VENCIDO ${claims.t}`);
    return { token, resultado: 'VENCIDO', diaEventoId: claims.d };
  }

  const asistente = asistentes.get(claims.a);
  const previo = escaneos.get(claims.t);
  if (previo) {
    log(`scan YA_ESCANEADO ${asistente?.nombre ?? claims.a} (entró ${previo.escaneadoEn})`);
    return {
      token, resultado: 'YA_ESCANEADO', nombre: asistente?.nombre,
      diaEventoId: claims.d, primerEscaneo: previo.escaneadoEn,
    };
  }

  // Se guarda la hora que mandó el dispositivo, no la del servidor: un escaneo
  // que estuvo en la cola sin red tiene que quedar con la hora en que ocurrió.
  const cuando = escaneadoEn ?? new Date().toISOString();
  escaneos.set(claims.t, { escaneadoEn: cuando, dispositivoId });
  if (asistente) {
    asistente.estado = 'ASISTIO';
    asistente.escaneos.push({ diaEventoId: claims.d, escaneadoEn: cuando, modo: 'QR' });
  }
  log(`scan VALIDO ${asistente?.nombre ?? claims.a} a las ${cuando}`);
  return { token, resultado: 'VALIDO', nombre: asistente?.nombre, diaEventoId: claims.d };
}

function emitirSiFalta(asistenteId, dia) {
  for (const [token, t] of tickets) {
    if (t.asistenteId === asistenteId && t.diaEventoId === dia.diaEventoId) {
      return { diaEventoId: dia.diaEventoId, fecha: dia.fecha, token };
    }
  }
  const ticketId = randomUUID();
  const exp = Math.floor(new Date(`${dia.fecha}T23:59:59${ZONA}`).getTime() / 1000);
  const carga = Buffer.from(JSON.stringify({
    v: 1, t: ticketId, a: asistenteId, d: dia.diaEventoId, e: exp,
  }));
  const token = `${b64url(carga)}.${b64url(sign(null, carga, privateKey))}`;
  tickets.set(token, { ticketId, asistenteId, diaEventoId: dia.diaEventoId, exp });
  return { diaEventoId: dia.diaEventoId, fecha: dia.fecha, token };
}

function nuevoAsistente(cuerpo) {
  const asistente = {
    id: randomUUID(), nombre: cuerpo.nombre, telefono: cuerpo.telefono,
    email: cuerpo.email, estado: 'REGISTRADO', dias: [], envios: [], escaneos: [],
  };
  asistentes.set(asistente.id, asistente);
  porTelefono.set(cuerpo.telefono, asistente.id);
  return asistente;
}

function resumen(a) {
  return {
    id: a.id, nombre: a.nombre, estado: a.estado, dias: a.dias,
    telefonoEnmascarado: a.telefono.replace(/^(\+\d{2}\s?\d)(\d+)(\d{3})$/, (_, i, m, f) => `${i}${'*'.repeat(m.length)}${f}`),
    ultimoContacto: null,
  };
}

// ------------------------------------------------------- servidor

createServer(async (peticion, respuesta) => {
  const url = new URL(peticion.url, 'http://localhost');
  const clave = `${peticion.method} ${url.pathname}`;

  // El detalle y las métricas llevan id en la ruta: se resuelven aparte.
  const manejador = rutas[clave] ?? rutaConId(peticion.method, url.pathname);

  if (manejador) {
    const cuerpo = peticion.method === 'POST' ? await leerJson(peticion) : null;
    let estado, salida;
    try {
      [estado, salida] = manejador(cuerpo);
    } catch (error) {
      console.error(error);
      [estado, salida] = [500, { error: String(error) }];
    }
    respuesta.writeHead(estado, { 'content-type': 'application/json; charset=utf-8' });
    return respuesta.end(JSON.stringify(salida));
  }

  servirLanding(url.pathname, respuesta);
}).listen(PUERTO, () => {
  const landings = existsSync(LANDINGS) ? readdirSync(LANDINGS).filter((f) => f.endsWith('.html')) : [];
  console.log(`\n  API de prueba en http://localhost:${PUERTO}`);
  console.log(`  Evento: ${EVENTO.slug} · días ${DIAS.map((d) => d.fecha).join(', ')}`);
  if (landings.length === 0) {
    console.log('\n  No hay landings empaquetadas. Corre antes:  npm run landing -- --local');
  } else {
    for (const l of landings) console.log(`  Landing: http://localhost:${PUERTO}/${encodeURIComponent(l)}`);
  }
  console.log(`\n  Escáner:  http://localhost:4200/escaner   (necesita npm start en otra terminal)\n`);
});

function rutaConId(metodo, ruta) {
  let m;
  if (metodo === 'GET' && (m = ruta.match(/^\/api\/asistentes\/([\w-]+)$/))) {
    return () => {
      const a = asistentes.get(m[1]);
      return a ? [200, { ...resumen(a), envios: a.envios, escaneos: a.escaneos }] : [404, {}];
    };
  }
  if (metodo === 'GET' && /^\/api\/eventos\/[\w-]+\/metricas$/.test(ruta)) {
    return () => [200, metricas()];
  }
  return null;
}

function metricas() {
  const todos = [...asistentes.values()];
  return {
    registrados: todos.length,
    confirmados: todos.filter((a) => a.estado !== 'REGISTRADO').length,
    escaneados: escaneos.size,
    noShow: 0,
    respondieron: 0,
    porDia: DIAS.map((d) => ({
      diaEventoId: d.diaEventoId,
      fecha: d.fecha,
      inscritos: todos.filter((a) => a.dias.includes(d.fecha)).length,
      escaneados: todos.reduce(
        (n, a) => n + a.escaneos.filter((e) => e.diaEventoId === d.diaEventoId).length, 0),
    })),
  };
}

function servirLanding(ruta, respuesta) {
  const landings = existsSync(LANDINGS) ? readdirSync(LANDINGS).filter((f) => f.endsWith('.html')) : [];
  const nombre = ruta === '/' ? landings[0] : decodeURIComponent(ruta.slice(1));

  let contenido;
  try { contenido = readFileSync(join(LANDINGS, nombre)); }
  catch {
    respuesta.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' });
    return respuesta.end(`No está: ${nombre}\n\nDisponibles:\n${landings.join('\n') || '(ninguna: corre npm run landing -- --local)'}`);
  }
  respuesta.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
  respuesta.end(contenido);
}

async function leerJson(peticion) {
  const trozos = [];
  for await (const trozo of peticion) trozos.push(trozo);
  try { return JSON.parse(Buffer.concat(trozos).toString('utf8') || 'null'); }
  catch { return null; }
}

function leerConfig() {
  try { return JSON.parse(readFileSync(resolve(AQUI, '../../Landing page/config.json'), 'utf8')); }
  catch { return {}; }
}

/** UUID estable a partir de un texto: los ids no cambian entre reinicios. */
function uuidDe(semilla) {
  const h = createHash('sha256').update(semilla).digest('hex');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-4${h.slice(13, 16)}-a${h.slice(17, 20)}-${h.slice(20, 32)}`;
}

function log(texto) {
  console.log(`  ${new Date().toTimeString().slice(0, 8)}  ${texto}`);
}
