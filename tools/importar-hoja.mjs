#!/usr/bin/env node
/**
 * Registra en el CRM a la gente de una hoja de cálculo (Google Sheets exportada a CSV), sin que el
 * CRM les escriba: van por `POST /api/intake` con `canalOrigen: IMPORTACION`, que no programa la
 * confirmación ni emite la entrada. Para cuando a esas personas las atiende otro número.
 *
 * Por defecto NO escribe nada: muestra qué haría. Con `--aplicar`, registra.
 *
 *   node tools/importar-hoja.mjs \
 *     --csv "https://docs.google.com/spreadsheets/d/<id>/export?format=csv&gid=<gid>" \
 *     --sesion "Miércoles 30=renaser-alto-rendimiento-aqp-30" \
 *     --sesion "Viernes 2=renaser-alto-rendimiento-cusco-02" \
 *     [--api https://crm.23-21-173-90.sslip.io] [--aplicar]
 *
 * `--sesion "texto=slug"`: las filas cuya columna Sesion contiene `texto` van al evento `slug`. Las
 * que no casan con ninguna se saltan (se listan). El evento tiene que existir y tener el registro
 * abierto; si no, el CRM contesta 404 o 422 y se informa.
 *
 * Duplicados: dentro de la hoja se queda la primera fila por teléfono y evento. Contra el CRM no
 * hace falta mirar: el intake es idempotente por teléfono y evento (200 = ya estaba).
 *
 * Columnas que usa: Nombre, Apellido, WhatsApp y Sesion; Correo y Origen si están. El Origen (la campaña) va
 * como `utm_source` y queda en la auditoría del registro.
 */
import { readFileSync } from 'node:fs';

const args = process.argv.slice(2);
const opcion = (nombre) => {
  const i = args.indexOf(nombre);
  return i >= 0 ? args[i + 1] : undefined;
};
const sesiones = args
  .flatMap((a, i) => (a === '--sesion' ? [args[i + 1]] : []))
  .map((s) => {
    const [texto, slug] = s.split('=');
    if (!texto || !slug) fallar(`--sesion "${s}": se espera "texto=slug"`);
    return { texto: texto.trim().toLowerCase(), slug: slug.trim() };
  });
const fuente = opcion('--csv');
const api = (opcion('--api') ?? 'https://crm.23-21-173-90.sslip.io').replace(/\/$/, '');
const aplicar = args.includes('--aplicar');
if (!fuente || sesiones.length === 0) fallar('Faltan --csv y al menos un --sesion. Ver la cabecera del script.');

const CONSENTIMIENTO = {
  aceptado: true,
  textoVersion: 'hoja-google-2026-09',
  textoAceptado: 'Al enviar aceptas que RENASER te contacte por WhatsApp para confirmar tu lugar.',
  canalOrigen: 'IMPORTACION',
};

const texto = fuente.startsWith('http') ? await (await fetch(fuente)).text() : readFileSync(fuente, 'utf8');
const [cabecera, ...filas] = parsearCsv(texto).filter((f) => f.some((c) => c.trim()));
const col = (nombre, opcional = false) => {
  const i = cabecera.findIndex((c) => c.trim().toLowerCase() === nombre.toLowerCase());
  if (i < 0 && !opcional) fallar(`La hoja no tiene la columna «${nombre}»`);
  return i;
};
// Correo y Origen no están en todas las pestañas: sin ellas se registra igual.
const C = { nombre: col('Nombre'), apellido: col('Apellido'), tel: col('WhatsApp'), correo: col('Correo', true),
  sesion: col('Sesion'), origen: col('Origen', true) };

const plan = [];
const saltadas = [];
const vistos = new Set();
filas.forEach((f, i) => {
  const fila = i + 2; // la 1 es la cabecera
  const nombre = `${f[C.nombre] ?? ''} ${f[C.apellido] ?? ''}`.replace(/\s+/g, ' ').trim();
  const telefono = e164(f[C.tel]);
  const sesion = (f[C.sesion] ?? '').toLowerCase();
  const destino = sesiones.find((s) => sesion.includes(s.texto));
  if (!destino) return saltadas.push({ fila, nombre, motivo: `sesión sin evento: ${f[C.sesion]}` });
  if (!telefono) return saltadas.push({ fila, nombre, motivo: `teléfono no válido: ${f[C.tel]}` });
  if (nombre.length < 2) return saltadas.push({ fila, nombre, motivo: 'sin nombre' });
  const clave = `${telefono}|${destino.slug}`;
  if (vistos.has(clave)) return saltadas.push({ fila, nombre, motivo: 'repetida en la hoja (se queda la primera)' });
  vistos.add(clave);
  plan.push({ fila, nombre, telefono, correo: (f[C.correo] ?? '').trim() || undefined,
    slug: destino.slug, origen: (f[C.origen] ?? '').trim() || undefined });
});

const porEvento = Object.groupBy(plan, (p) => p.slug);
console.log(`\n${aplicar ? 'REGISTRANDO' : 'PLAN (no se escribe nada; añade --aplicar)'} contra ${api}\n`);
for (const [slug, gente] of Object.entries(porEvento)) {
  console.log(`${slug}: ${gente.length} persona(s)`);
  for (const p of gente) console.log(`  fila ${String(p.fila).padStart(2)}  ${enmascarar(p.telefono)}  ${p.nombre}`);
}
if (saltadas.length) {
  console.log(`\nSe saltan ${saltadas.length}:`);
  for (const s of saltadas) console.log(`  fila ${String(s.fila).padStart(2)}  ${s.nombre || '—'}: ${s.motivo}`);
}
if (!aplicar) process.exit(0);

const cuenta = { nuevos: 0, yaEstaban: 0, errores: 0 };
for (const p of plan) {
  const r = await fetch(`${api}/api/intake`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ eventoSlug: p.slug, nombre: p.nombre, telefono: p.telefono, email: p.correo,
      consentimiento: CONSENTIMIENTO, origen: p.origen ? { utm_source: p.origen } : undefined }),
  });
  if (r.status === 201) cuenta.nuevos++;
  else if (r.status === 200) cuenta.yaEstaban++;
  else {
    cuenta.errores++;
    console.log(`  ✗ fila ${p.fila} ${p.nombre}: ${r.status} ${(await r.text()).slice(0, 160)}`);
  }
}
console.log(`\nNuevos: ${cuenta.nuevos} · ya estaban: ${cuenta.yaEstaban} · errores: ${cuenta.errores}`);
process.exit(cuenta.errores ? 1 : 0);

// ------------------------------------------------------------------ apoyo

/** Las mismas reglas que TelefonoNormalizador para Perú: 9 dígitos que empiezan por 9. */
function e164(valor) {
  let d = String(valor ?? '').replace(/\D/g, '');
  if (d.startsWith('0051')) d = d.slice(4);
  if (d.length === 11 && d.startsWith('51')) d = d.slice(2);
  return d.length === 9 && d.startsWith('9') ? `+51${d}` : null;
}

function enmascarar(t) {
  return `${t.slice(0, 6)}***${t.slice(-3)}`;
}

/** CSV con comillas (RFC 4180), que es lo que exporta Google Sheets. */
function parsearCsv(texto) {
  const filas = [];
  let fila = [], campo = '', entreComillas = false;
  for (let i = 0; i < texto.length; i++) {
    const c = texto[i];
    if (entreComillas) {
      if (c === '"' && texto[i + 1] === '"') { campo += '"'; i++; }
      else if (c === '"') entreComillas = false;
      else campo += c;
    } else if (c === '"') entreComillas = true;
    else if (c === ',') { fila.push(campo); campo = ''; }
    else if (c === '\n' || c === '\r') {
      if (c === '\r' && texto[i + 1] === '\n') i++;
      fila.push(campo); filas.push(fila); fila = []; campo = '';
    } else campo += c;
  }
  if (campo || fila.length) { fila.push(campo); filas.push(fila); }
  return filas;
}

function fallar(mensaje) {
  console.error(mensaje);
  process.exit(2);
}
