#!/usr/bin/env node
/**
 * Apunta las landings al CRM desplegado y comprueba que de verdad funciona.
 *
 * Es el paso que va justo después del despliegue y justo antes de lanzar la
 * campaña. Reúne en un comando la lista de docs/15-prompt-despliegue-aws.md,
 * porque ese momento suele llegar con prisa y con gente esperando.
 *
 *   node tools/apuntar-a-produccion.mjs https://xxxx.awsapprunner.com
 *   node tools/apuntar-a-produccion.mjs https://xxxx.awsapprunner.com https://renaser.systeme.io
 *
 * El segundo argumento es el origen donde se aloja la landing: si se pasa, se
 * comprueba el preflight de CORS desde ese origen. Sin esa comprobación el
 * formulario puede parecer que funciona y no inscribir a nadie.
 *
 * Solo escribe en "Landing page/config.json" y reconstruye las landings. No toca
 * nada del servidor.
 */
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const AQUI = dirname(fileURLToPath(import.meta.url));
const RAIZ = resolve(AQUI, '..');
const CONFIG = join(RAIZ, 'Landing page/config.json');
const EVENTOS = join(RAIZ, 'vault/eventos');

const crm = (process.argv[2] ?? '').replace(/\/+$/, '');
const origenLanding = (process.argv[3] ?? '').replace(/\/+$/, '');

// http://localhost se admite para ensayar el guion antes de que exista el
// dominio. Fuera de ahí se exige https: la cámara del escáner no abre sin él y
// el enlace del correo tiene que ser navegable desde cualquier teléfono.
const esEnsayoLocal = /^http:\/\/localhost(:\d+)?$/.test(crm);
if (!esEnsayoLocal && !/^https:\/\/[^/]+$/.test(crm)) {
  console.error('Uso: node tools/apuntar-a-produccion.mjs https://<dominio-del-crm> [https://<origen-de-la-landing>]');
  console.error('El dominio va con https y sin barra final.');
  console.error('Para ensayar el guion: http://localhost:8080');
  process.exit(1);
}

let fallos = 0;
const bien = (t) => console.log(`  ✓ ${t}`);
const mal = (t) => { console.log(`  ✗ ${t}`); fallos++; };
const nota = (t) => console.log(`  · ${t}`);

console.log(`\nCRM: ${crm}${esEnsayoLocal ? '   (ENSAYO local: no vale para producción)' : ''}\n`);

// ---------------------------------------------------------------- 1. responde
const eventos = await json(`${crm}/api/eventos`);
if (!eventos) mal('la API no responde; ¿el servicio está arriba y es ese dominio?');
else bien(`la API responde, ${eventos.length} evento(s)`);

// ------------------------------------------------- 2. la hora no se ha corrido
// Es el fallo que deja a la gente fuera: una JVM en UTC lee las 18:00 como las
// 23:00 y el QR caduca de madrugada. Se compara contra la nota del vault.
if (eventos) {
  for (const e of eventos) {
    // `demo` se usa para ensayar el ciclo con offsets en minutos: sus horas se
    // tocan a mano y no tienen por qué coincidir con la nota.
    if (e.slug === 'demo') continue;
    const esperado = horasDelVault(e.slug);
    if (!esperado) continue;
    for (const d of e.dias ?? []) {
      const real = `${(d.inicio ?? '').slice(0, 5)}–${(d.fin ?? '').slice(0, 5)}`;
      if (real === esperado) bien(`${e.slug} ${d.fecha}: ${real}, coincide con el vault`);
      else mal(`${e.slug} ${d.fecha}: la API dice ${real} y el vault ${esperado} — revisa TZ del contenedor`);
    }
  }
}

// -------------------------------------------- 3. el enlace del correo no da 404
const entrada = await estado(`${crm}/entrada`);
if (entrada === 200) bien('/entrada responde 200 (el enlace del correo abre)');
else if (esEnsayoLocal) nota(`/entrada responde ${entrada}; normal en local, donde el front lo sirve ng serve`);
else mal(`/entrada responde ${entrada}; falta el fallback de SPA y el enlace del correo daría 404`);

// ------------------------------------------------------------- 4. CORS
if (origenLanding) {
  const permitido = await preflight(`${crm}/api/intake`, origenLanding);
  if (permitido === origenLanding || permitido === '*') bien(`CORS permite ${origenLanding}`);
  else mal(`CORS NO permite ${origenLanding} (devolvió ${permitido ?? 'nada'}) — el registro se bloquearía en silencio`);
} else {
  nota('sin origen de landing: no se comprobó CORS. Obligatorio si va en Systeme.io');
}

// --------------------------------------------- 5. horarios todavía provisionales
const provisionales = eventos?.map((e) => e.slug).filter(esProvisional) ?? [];
if (provisionales.length) {
  nota(`horarios SIN CONFIRMAR en: ${provisionales.join(', ')}`);
  nota('el "fin" de cada día decide cuándo caduca el QR');
}

// ---------------------------------------------------------- escribir y construir
if (esEnsayoLocal) {
  console.log('\n  Ensayo: no se toca la configuración ni se reconstruyen las landings.');
  console.log(fallos === 0 ? '  Las comprobaciones pasan.\n' : `  ${fallos} problema(s).\n`);
  process.exit(fallos === 0 ? 0 : 1);
}

const config = JSON.parse(readFileSync(CONFIG, 'utf8'));
config.apiBase = crm;
config.baseEntrada = crm;
writeFileSync(CONFIG, JSON.stringify(config, null, 2) + '\n');
console.log(`\n  apiBase y baseEntrada → ${crm}`);

try {
  const salida = execFileSync('node', [join(RAIZ, 'crm-ui/tools/construir-landing.mjs')], { encoding: 'utf8' });
  console.log(salida.split('\n').filter((l) => l.startsWith('✓')).map((l) => `  ${l}`).join('\n'));
} catch (e) {
  mal(`no se pudieron construir las landings: ${e.message}`);
}

console.log(
  fallos === 0
    ? '\n  Todo en orden. Los HTML de "Landing page/publicar/" se suben tal cual.\n'
    : `\n  ${fallos} problema(s). NO se lanza la campaña hasta resolverlos.\n`,
);
process.exit(fallos === 0 ? 0 : 1);

// ---------------------------------------------------------------- utilidades

async function json(url) {
  try {
    const r = await fetch(url, { signal: AbortSignal.timeout(10000) });
    return r.ok ? await r.json() : null;
  } catch { return null; }
}

async function estado(url) {
  try {
    return (await fetch(url, { signal: AbortSignal.timeout(10000) })).status;
  } catch { return 0; }
}

async function preflight(url, origen) {
  try {
    const r = await fetch(url, {
      method: 'OPTIONS',
      headers: { Origin: origen, 'Access-Control-Request-Method': 'POST' },
      signal: AbortSignal.timeout(10000),
    });
    return r.headers.get('access-control-allow-origin');
  } catch { return null; }
}

/** `HH:MM–HH:MM` del primer día declarado en la nota del vault, o null. */
function horasDelVault(slug) {
  try {
    const nota = readFileSync(join(EVENTOS, `${slug}.md`), 'utf8');
    const m = nota.match(/inicio:\s*"?(\d{2}:\d{2})"?[^\n]*fin:\s*"?(\d{2}:\d{2})"?/);
    return m ? `${m[1]}–${m[2]}` : null;
  } catch { return null; }
}

function esProvisional(slug) {
  try {
    return /sin confirmar|provisional/i.test(readFileSync(join(EVENTOS, `${slug}.md`), 'utf8'));
  } catch { return false; }
}
