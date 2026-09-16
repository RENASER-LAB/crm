#!/usr/bin/env node
/**
 * Prepara las landings para publicar.
 *
 * Toma el HTML que entrega diseño, le inyecta el guion de registro —el que
 * habla con `POST /api/intake` y pinta el QR— y deja el resultado en
 * `Landing page/publicar/`. El original no se toca: diseño lo sigue editando
 * sin saber nada de esto, y cada vez que lo cambie basta con volver a correr
 * `npm run landing`.
 *
 * El guion se compila desde `src/landing/registro.ts`, que importa el mismo
 * generador de QR que usa `/entrada` en el CRM. Un solo sitio donde se genera
 * un código, probado una sola vez.
 *
 * Uso:
 *   npm run landing            # compila e inyecta
 *   npm run landing -- --ver   # además imprime lo que detectó de cada archivo
 */
import { build } from 'esbuild';
import { readdirSync, readFileSync, writeFileSync, mkdirSync, rmSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const AQUI = dirname(fileURLToPath(import.meta.url));
const LANDINGS = resolve(AQUI, '../../Landing page');
const SALIDA = join(LANDINGS, 'publicar');
/* Segunda copia dentro de `public/`, que Angular sirve en la raíz. Desde ahí la
   landing comparte origen con el CRM y con `/api`, así que el navegador no pide
   CORS —el backend no lo tiene configurado— y el enlace a `/entrada` es
   relativo. Es también la forma de probarlo en local contra el backend real. */
const SALIDA_LOCAL = resolve(AQUI, '../public/inscribirse');
const detallado = process.argv.includes('--ver');

const config = JSON.parse(readFileSync(join(LANDINGS, 'config.json'), 'utf8'));

// ------------------------------------------------------------------ guion

const { outputFiles } = await build({
  entryPoints: [resolve(AQUI, '../src/landing/registro.ts')],
  bundle: true,
  minify: true,
  format: 'iife',
  globalName: 'RenaserRegistro',
  target: 'es2020',
  write: false,
  legalComments: 'none',
});
const guion = outputFiles[0].text;

// ------------------------------------------------------------------ estilos

/* Neutro a propósito: las dos landings tienen paletas opuestas (una negra, otra
   verde), pero el formulario y el panel de éxito caen en zonas claras en ambas.
   Un blanco con texto oscuro encaja en las dos y, sobre todo, da al QR el
   contraste que el lector de la puerta necesita. */
const ESTILOS = `
.renaser-consentimiento{display:flex;gap:10px;align-items:flex-start;margin:4px 0 14px;
  font-size:12.5px;line-height:1.45;color:#44484d;text-align:left;cursor:pointer}
.renaser-consentimiento input{flex:0 0 auto;width:18px;height:18px;margin:1px 0 0;cursor:pointer;accent-color:#111}
.renaser-aviso{margin:10px 0 0;font-size:12.5px;line-height:1.45;color:#44484d;text-align:left}
.renaser-aviso.malo{color:#b42318;font-weight:600}
.renaser-listo{max-width:420px;margin:0 auto;padding:26px 24px;border-radius:24px;
  background:#fff;border:1px solid #dcdce0;box-shadow:0 20px 60px rgba(0,0,0,.10);
  color:#18181b;text-align:center;font-size:14px;line-height:1.5}
.renaser-listo .renaser-kicker{margin:0;font-size:10.5px;font-weight:800;letter-spacing:.14em;
  text-transform:uppercase;color:#15803d}
.renaser-listo h3{margin:8px 0 18px;font-size:23px;line-height:1.15;letter-spacing:-.03em;color:#18181b}
.renaser-qr{padding:12px;background:#fff;border:1px solid #e4e4e7;border-radius:14px}
.renaser-qr svg{display:block;width:100%;height:auto}
.renaser-captura{margin:16px 0 0;color:#3f3f46}
.renaser-captura strong{font-weight:700}
.renaser-sesion{margin:6px 0 0;font-size:13px;color:#71717a}
.renaser-acciones{display:flex;flex-direction:column;gap:8px;margin-top:18px}
.renaser-boton{display:inline-flex;align-items:center;justify-content:center;min-height:46px;
  padding:0 20px;border-radius:999px;background:#18181b;color:#fff;font-size:13px;
  font-weight:800;text-decoration:none}
.renaser-boton.renaser-secundario{background:#fff;color:#18181b;border:1px solid #d4d4d8}
/* El verde de WhatsApp, no el de la marca: la persona reconoce a dónde va antes
   de leer el texto, y ahora entrar al grupo es lo principal —es donde se le dice
   el local y la hora, que todavia no viajan en la entrada. */
.renaser-boton.renaser-grupo{background:#25d366;color:#0b3d22}
.renaser-aviso-grupo{margin:14px 0 0;font-size:13px;line-height:1.45;color:#3f3f46}
.renaser-aviso-grupo strong{font-weight:700}
/* Si el navegador bloqueo la ventana, el aviso deja de ser una nota y pasa a ser
   una instruccion: el boton es el unico camino que le queda. */
.renaser-grupo-bloqueado .renaser-aviso-grupo{
  margin-top:12px;padding:10px 12px;border-radius:12px;
  background:#e7f7ed;border:1px solid #9ad9b4;color:#14532d;font-weight:600}
.renaser-grupo-bloqueado .renaser-boton.renaser-grupo{
  animation:renaser-latido 1.6s ease-in-out 3}
@keyframes renaser-latido{50%{transform:scale(1.03)}}
@media (prefers-reduced-motion:reduce){
  .renaser-grupo-bloqueado .renaser-boton.renaser-grupo{animation:none}}
.renaser-nota{margin:14px 0 0;font-size:11.5px;color:#71717a}
/* Registrado: fuera la barra fija. Apuntaba al formulario, que ya no existe, y
   se sentaba encima del QR que la persona tiene que capturar. */
body.renaser-registrado .mobile-cta{display:none!important}
`;

// ------------------------------------------------------------------ inyección

const fuentes = readdirSync(LANDINGS).filter((f) => f.endsWith('.html'));
const locales = [];
if (fuentes.length === 0) {
  console.error(`No hay ningún .html en ${LANDINGS}`);
  process.exit(1);
}

rmSync(SALIDA, { recursive: true, force: true });
mkdirSync(SALIDA, { recursive: true });
rmSync(SALIDA_LOCAL, { recursive: true, force: true });
mkdirSync(SALIDA_LOCAL, { recursive: true });

for (const archivo of fuentes) {
  const html = readFileSync(join(LANDINGS, archivo), 'utf8');
  const sesiones = sesionesDe(html, config, archivo);

  const bloque =
    `<style>${ESTILOS}</style>\n` +
    `<script>${guion}\n` +
    `RenaserRegistro.iniciarRegistro(${JSON.stringify({
      apiBase: config.apiBase,
      baseEntrada: config.baseEntrada,
      sesiones,
      consentimiento: config.consentimiento,
      prefijoPais: config.prefijoPais,
      grupoWhatsapp: config.grupoWhatsapp,
    })});</script>\n`;

  if (!html.includes('</body>')) {
    console.error(`${archivo}: no tiene </body>; no se puede inyectar`);
    process.exit(1);
  }

  const listo = encauzar(html, archivo).replace('</body>', `${bloque}</body>`);
  writeFileSync(join(SALIDA, archivo), listo);

  const corto = slug(archivo);
  writeFileSync(join(SALIDA_LOCAL, corto), listo);
  locales.push(corto);

  const kb = (Buffer.byteLength(guion) / 1024).toFixed(1);
  console.log(`✓ ${archivo}  (guion ${kb} kB, ${Object.keys(sesiones).length} sesiones)`);
  if (detallado) {
    for (const [etiqueta, ses] of Object.entries(sesiones)) {
      console.log(`    ${ses.fecha}  ${ses.eventoSlug.padEnd(24)} ${etiqueta}`);
    }
  }
}

console.log(`\nPara subir a un alojamiento externo:  ${SALIDA}`);
console.log('Para probar en local, con el CRM en marcha:');
for (const l of locales) console.log(`  http://localhost:4200/inscribirse/${l}`);
console.log('');

/** Nombre corto y sin sorpresas para la URL: el original lleva espacios y paréntesis. */
function slug(archivo) {
  return archivo
    .replace(/\.html$/, '')
    .normalize('NFD').replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '') + '.html';
}

/**
 * Endereza dos cosas del HTML de diseño que sabotean la campaña.
 *
 * **Enlaces que se saltan el formulario.** La landing verde manda al grupo de
 * WhatsApp desde la barra fija de móvil y desde el botón secundario del hero. En
 * un celular esa barra es el elemento más pulsado de la página, y quien la toca
 * no queda registrado, no recibe QR y no aparece en el CRM — con el clic ya
 * pagado. Se reapuntan a la sección del formulario. El enlace al grupo sigue
 * existiendo donde tiene sentido: en el panel de éxito, DESPUÉS de inscribirse,
 * y ese lo pone el guion, no el HTML.
 *
 * **La nota de producción.** «En Systeme.io, configura este envío…» es una
 * instrucción para quien monta la página, y está a la vista de cualquiera que
 * entre, justo debajo del botón de enviar.
 *
 * Se hace aquí y no editando el original para que diseño siga trabajando sobre
 * su archivo sin saber nada de esto.
 */
function encauzar(html, archivo) {
  const seccion = html.match(/<section[^>]*id="(registro|postulacion)"/);
  const destino = seccion ? `#${seccion[1]}` : '#registro';

  let desviados = 0;
  let salida = html.replace(
    /<a([^>]*)href="https:\/\/chat\.whatsapp\.com\/[^"]*"([^>]*)>/g,
    (_etiqueta, antes, despues) => {
      desviados++;
      const atributos = (antes + despues)
        .replace(/\s*target="[^"]*"/g, '')
        .replace(/\s*rel="[^"]*"/g, '')
        .trimEnd();
      return `<a${atributos} href="${destino}">`;
    },
  );

  const notas = (salida.match(/<div class="(?:micro|note)">[^<]*Systeme\.io[^<]*<\/div>/g) ?? []).length;
  salida = salida.replace(/<div class="(?:micro|note)">[^<]*Systeme\.io[^<]*<\/div>/g, '');

  if (desviados || notas) {
    console.log(`    ${archivo}: ${desviados} enlace(s) al grupo → ${destino}, ${notas} nota(s) interna(s) fuera`);
  }
  return salida;
}

/**
 * Saca del `<select>` la etiqueta de cada sesión y le asigna su fecha y el
 * evento del CRM al que inscribe.
 *
 * Se lee del HTML en vez de escribirlo a mano en la configuración porque las
 * dos landings escriben la misma sesión distinta —"Miércoles 16 de septiembre"
 * frente a "Miércoles 16"— y cualquier lista escrita aparte se desincroniza en
 * cuanto diseño retoca un texto. El día sale del número que lleva la etiqueta.
 */
function sesionesDe(html, config, archivo) {
  const select = html.match(/<select[^>]*id="session"[\s\S]*?<\/select>/);
  if (!select) {
    console.error(`${archivo}: no encuentro el <select id="session">`);
    process.exit(1);
  }

  const sesiones = {};
  for (const [, texto] of select[0].matchAll(/<option[^>]*>([^<]+)<\/option>/g)) {
    const etiqueta = texto.trim();
    if (!etiqueta || /selecciona/i.test(etiqueta)) continue;

    const dia = etiqueta.match(/\b(\d{1,2})\b/);
    if (!dia) {
      console.error(`${archivo}: la sesión "${etiqueta}" no lleva número de día`);
      process.exit(1);
    }
    const numero = String(Number(dia[1]));
    const eventoSlug = config.eventosPorDia?.[numero];
    if (!eventoSlug) {
      console.error(`${archivo}: el día ${numero} ("${etiqueta}") no tiene evento en eventosPorDia`);
      process.exit(1);
    }
    sesiones[etiqueta] = {
      fecha: `${config.mes}-${numero.padStart(2, '0')}`,
      eventoSlug,
    };
  }

  if (Object.keys(sesiones).length === 0) {
    console.error(`${archivo}: el <select id="session"> no tiene sesiones`);
    process.exit(1);
  }
  return sesiones;
}
