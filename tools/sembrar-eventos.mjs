#!/usr/bin/env node
/**
 * Crea o actualiza los eventos en la base a partir de las notas de
 * `vault/eventos/*.md`.
 *
 * Existe porque **no hay `POST /api/eventos`** y el sembrador de `dev` solo
 * acepta un slug por arranque (y además inserta tres asistentes de ejemplo que
 * luego hay que borrar). Ver docs/14-despliegue.md §5.
 *
 * Imprime SQL por la salida estándar; no toca la base por su cuenta. Así se
 * puede revisar antes de aplicarlo, que con los horarios de un evento —de los
 * que depende cuándo caduca cada QR— conviene.
 *
 *   node tools/sembrar-eventos.mjs renaser-riqueza-16 renaser-poder-19
 *   node tools/sembrar-eventos.mjs                    # todas menos demo
 *
 * Para aplicarlo:
 *   node tools/sembrar-eventos.mjs | docker exec -i renaser-crm-db psql -U admin -d renaser
 *
 * Es idempotente: vuelve a correrse sin duplicar. Conserva el id del evento, de
 * modo que los tickets ya emitidos siguen apuntando al mismo sitio.
 *
 * ## Las horas se escriben en UTC, no en hora de Arequipa
 *
 * La aplicación tiene `hibernate.jdbc.time_zone: UTC`, así que al guardar un
 * `LocalTime` de las 18:00 lo convierte y la fila acaba con 23:00. Al leer hace
 * la conversión inversa y vuelve a ver las 18:00.
 *
 * Un INSERT a mano se salta esa conversión: si se escribe 18:00 en crudo, la
 * aplicación lo lee como las 13:00 y **el QR caduca cinco horas antes**. Por eso
 * este guion convierte antes de escribir. Está comprobado contra un evento
 * sembrado por la propia aplicación: los dos acaban con el mismo valor en la
 * fila. Ver docs/14-despliegue.md, el apartado de la zona horaria.
 */
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const AQUI = dirname(fileURLToPath(import.meta.url));
const EVENTOS = resolve(AQUI, '../vault/eventos');

const pedidos = process.argv.slice(2);
const notas = readdirSync(EVENTOS)
  .filter((f) => f.endsWith('.md'))
  .map((f) => f.replace(/\.md$/, ''))
  .filter((slug) => (pedidos.length ? pedidos.includes(slug) : slug !== 'demo'));

if (notas.length === 0) {
  console.error('Ninguna nota que sembrar. ¿Slug mal escrito?');
  process.exit(1);
}

console.log('begin;\n');
for (const slug of notas) console.log(sqlDe(slug));
console.log('commit;');
console.error(`${notas.length} evento(s): ${notas.join(', ')}`);

function sqlDe(slug) {
  const texto = readFileSync(join(EVENTOS, `${slug}.md`), 'utf8');
  const frente = texto.match(/^---\r?\n([\s\S]*?)\r?\n---/);
  if (!frente) fallar(`${slug}: la nota no tiene frontmatter`);

  const campos = frente[1];
  const nombre = valor(campos, 'nombre') ?? slug;
  const sede = valor(campos, 'sede');
  const lat = numero(campos, 'lat');
  const lng = numero(campos, 'lng');
  const cierre = numero(campos, 'cierre_registro_min') ?? 15;
  const tope = numero(campos, 'tope_mensajes_dia') ?? 4;
  const zona = valor(campos, 'zona_horaria') ?? 'America/Lima';

  const dias = [...campos.matchAll(
    /fecha:\s*(\d{4}-\d{2}-\d{2}).*?inicio:\s*"?(\d{2}:\d{2})"?.*?fin:\s*"?(\d{2}:\d{2})"?/g,
  )].map(([, fecha, inicio, fin]) => ({ fecha, inicio, fin }));

  if (dias.length === 0) fallar(`${slug}: la nota no declara ningún día`);

  // ON CONFLICT sobre el slug: el id no cambia nunca, así que los tickets ya
  // emitidos y los escaneos guardados siguen apuntando al mismo evento.
  let sql = `-- ${slug}: ${nombre}\n`;
  sql += `insert into crm.evento (id, slug, nombre, sede, lat, lng, cierre_registro_min, tope_mensajes_dia, zona_horaria, creado_en)\n`;
  sql += `values (gen_random_uuid(), ${txt(slug)}, ${txt(nombre)}, ${txt(sede)}, ${lat ?? 'null'}, ${lng ?? 'null'}, ${cierre}, ${tope}, ${txt(zona)}, now())\n`;
  sql += `on conflict (slug) do update set\n`;
  sql += `  nombre = excluded.nombre, sede = excluded.sede, lat = excluded.lat, lng = excluded.lng,\n`;
  sql += `  cierre_registro_min = excluded.cierre_registro_min,\n`;
  sql += `  tope_mensajes_dia = excluded.tope_mensajes_dia, zona_horaria = excluded.zona_horaria;\n\n`;

  for (const d of dias) {
    const inicioUtc = aUtc(d.fecha, d.inicio, zona);
    const finUtc = aUtc(d.fecha, d.fin, zona);
    sql += `-- ${d.fecha} ${d.inicio}–${d.fin} ${zona}  ⇒  ${inicioUtc}–${finUtc} UTC\n`;
    sql += `insert into crm.dia_evento (id, evento_id, fecha, inicio, fin)\n`;
    sql += `select gen_random_uuid(), e.id, ${txt(d.fecha)}::date, ${txt(inicioUtc)}::time, ${txt(finUtc)}::time\n`;
    sql += `from crm.evento e where e.slug = ${txt(slug)}\n`;
    sql += `on conflict (evento_id, fecha) do update set inicio = excluded.inicio, fin = excluded.fin;\n`;
  }
  return sql + '\n';
}

/**
 * Hora de pared en `zona` → hora UTC, en HH:MM.
 *
 * El desfase se calcula en esa fecha concreta y no con una constante, para que
 * un cambio de horario de verano —que Perú no tiene, pero sí otros sitios donde
 * esto puede acabar corriendo— no quede mal escrito para siempre en la fila.
 */
function aUtc(fecha, hora, zona) {
  const tentativa = new Date(`${fecha}T${hora}:00Z`);
  const desfase = desfaseMinutos(tentativa, zona);
  return new Date(tentativa.getTime() - desfase * 60000).toISOString().slice(11, 16);
}

function desfaseMinutos(instante, zona) {
  const formato = new Intl.DateTimeFormat('en-US', {
    timeZone: zona, hour12: false,
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
  });
  const p = Object.fromEntries(formato.formatToParts(instante).map((x) => [x.type, x.value]));
  const comoSiFueraUtc = Date.UTC(
    Number(p.year), Number(p.month) - 1, Number(p.day),
    Number(p.hour) % 24, Number(p.minute), Number(p.second),
  );
  return (comoSiFueraUtc - instante.getTime()) / 60000;
}

function valor(campos, clave) {
  const m = campos.match(new RegExp(`^${clave}:\\s*(.+)$`, 'm'));
  return m ? m[1].trim().replace(/^["']|["']$/g, '') : null;
}
function numero(campos, clave) {
  const v = valor(campos, clave);
  return v === null || v === '' || Number.isNaN(Number(v)) ? null : Number(v);
}
/** Comilla simple de SQL, doblando las internas. `null` para lo vacío. */
function txt(v) {
  return v === null || v === undefined ? 'null' : `'${String(v).replace(/'/g, "''")}'`;
}
function fallar(mensaje) {
  console.error(mensaje);
  process.exit(1);
}
