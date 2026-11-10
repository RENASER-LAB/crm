import { expect, request, test, type APIRequestContext, type BrowserContext, type Page } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { createHash, randomInt, randomUUID } from 'node:crypto';
import { mkdirSync, readFileSync } from 'node:fs';
import { createServer, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import path from 'node:path';
import { entrarEnLaConsola } from './consola';

// Etapas y Pixel de Meta en landings publicadas fuera del CRM (specs/025), los seis recorridos de «Verificación»:
//   1. subir un HTML con Pixel, verlo detectado, configurar las etapas y descargar la página final;
//   2. servir la página final desde otro origen local que simula Systeme.io: visitar, bajar, tocar WhatsApp e
//      inscribirse; el CRM cuenta las etapas y un fbq falso captura lo que va al Pixel (con y sin Pixel en la página);
//   3. cambiar una etapa en el CRM: la siguiente visita usa la nueva sin tocar la página;
//   4. leer Meta simulado (la Graph API simulada del CRM en perfil dev, con los errores 190 y 10), ver «En el CRM»
//      frente a «En Meta» y usar «Actualizar ahora»;
//   5. recorrer la vista previa (la de la consola y ?rn_vista=1) sin que se registre nada;
//   6. publicar una landing del generador con su Pixel real (la misma petición que manda el panel del generador) y otra
//      en modo de prueba, y compararlas con Meta.
// Contra el CRM del trabajo (perfil dev: Meta simulado en /dev/meta-graph) y la consola. Nada sale a internet: el
// Pixel (connect.facebook.net), WhatsApp y la dirección del CRM escrita en la página final se atienden con rutas de
// Playwright. Repetible sobre el mismo clon: cada corrida crea sus eventos, sus Pixel, su prefijo y sus teléfonos, y al
// terminar despublica sus eventos (y los que haya dejado una corrida anterior de este archivo) para que no salgan en la
// lista de próximos eventos del bot que usan las otras pruebas.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CRM = variable('E2E_CRM_URL').replace(/\/+$/, '');
/** La consola (ng serve): los contextos nuevos la necesitan para entrar. */
const CONSOLA = { baseURL: variable('E2E_BASE_URL') };
const CAPTURAS = process.env.E2E_CAPTURAS ?? 'test-results/capturas';
mkdirSync(CAPTURAS, { recursive: true });
/** El token de la Graph API simulada del perfil dev: nunca puede llegar al navegador (AC-17). */
const TOKEN_DEV = 'solo-desarrollo-meta-anuncios';
const CORRIDA = Date.now().toString(36).slice(-6);
const PREFIJO = `E2e_${CORRIDA}`;
const ALTO = '778440021931735';
const ALQUIMIA = '1556298582507183';
/** Pixel propios de la corrida: la Graph API simulada los programa con conteos o con errores. */
const pixelNuevo = () => `9${Date.now().toString().slice(-9)}${String(randomInt(0, 100_000)).padStart(5, '0')}`;

test.describe.configure({ mode: 'serial' });
test.use({ viewport: { width: 1440, height: 900 }, serviceWorkers: 'block' });

let crm: APIRequestContext;
/** Los eventos que publica esta corrida: se despublican al terminar. */
const publicados: { id: string; nombre: string }[] = [];
/** Los nombres de los eventos de este archivo (con la corrida al final), para despublicar los de una corrida anterior. */
const DE_ESTE_ARCHIVO = /^(Mujeres que Crean Imperios|Sin Pixel|Meta simulado|Meta error \d+|Crea tu Reino|Edicion sin guardar|Solo en Meta|Dos landings|Etapas distintas|Sin Pixel y con Pixel) e2e [0-9a-z]{6}$/;

/** Despublica (sin borrar nada de lo medido) para que el bot no los ofrezca. */
async function despublicar(eventos: { id: string; nombre: string }[]): Promise<void> {
  for (const e of eventos) {
    await crm.put(`/api/admin/eventos/${e.id}`, { data: { nombre: e.nombre, publicado: false } }).catch(() => undefined);
  }
}

test.beforeAll(async () => {
  crm = await request.newContext({ baseURL: CRM });
  const eventos = (await (await crm.get('/api/admin/eventos')).json()) as { id: string; nombre?: string; publicado?: boolean }[];
  await despublicar(eventos.filter((e) => e.publicado !== false && DE_ESTE_ARCHIVO.test(e.nombre ?? ''))
    .map((e) => ({ id: e.id, nombre: e.nombre ?? '' })));
  // El jar del trabajo se construye sin la consola: el perfil dev lee el guion de registro de crm-ui/public/landing.
  // Se compila aquí (es determinista) para poder descargar la página final.
  execFileSync(process.execPath, [path.resolve(__dirname, '../../../crm-ui/tools/construir-guion.mjs')], { stdio: 'pipe' });
});

test.afterAll(async () => {
  if (crm) await despublicar(publicados);
  await crm?.dispose();
});

// ------------------------------------------------------------------ datos de prueba

const DIAS = ['domingo', 'lunes', 'martes', 'miércoles', 'jueves', 'viernes', 'sábado'];
const MESES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre'];
const fechaDentroDe = (dias: number) => new Date(Date.now() + dias * 86_400_000).toISOString().slice(0, 10);
function fechaLarga(iso: string): string {
  const d = new Date(`${iso}T12:00:00Z`);
  const dia = DIAS[d.getUTCDay()];
  return `${dia[0].toUpperCase()}${dia.slice(1)} ${d.getUTCDate()} de ${MESES[d.getUTCMonth()]}`;
}

const BASE_PIXEL = (pixel: string) => `<script>!function(f,b,e,v,n,t,s){if(f.fbq)return;n=f.fbq=function(){n.callMethod?`
  + `n.callMethod.apply(n,arguments):n.queue.push(arguments)};if(!f._fbq)f._fbq=n;n.push=n;n.loaded=!0;n.version='2.0';`
  + `n.queue=[];t=b.createElement(e);t.async=!0;t.src=v;s=b.getElementsByTagName(e)[0];s.parentNode.insertBefore(t,s)}`
  + `(window,document,'script','https://connect.facebook.net/en_US/fbevents.js');fbq('init','${pixel}');`
  + `fbq('track','PageView');</script>`;

/** Una landing de diseño como las de Systeme.io: secciones, un enlace a WhatsApp y el formulario. */
function landing(fecha: string, pixel: string | null): string {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>Mujeres que Crean Imperios</title>
${pixel ? BASE_PIXEL(pixel) : ''}
<style>body{font-family:system-ui;margin:0}section{min-height:900px;padding:40px}#wa{display:block;padding:20px}</style>
</head><body>
<section id="inicio"><h1>Mujeres que Crean Imperios</h1><p>${fechaLarga(fecha)}, 6:00 p. m. · Arequipa</p>
<a class="boton" href="#registro">Reserva tu lugar</a></section>
<section id="ponentes"><h2>Ponentes</h2><p>Kelin y su equipo.</p></section>
<section id="testimonios"><h2>Lo que dicen</h2><p>Una experiencia que cambia.</p></section>
<a id="wa" href="https://wa.me/51999000111?text=Hola" target="_blank" rel="noopener">Escríbenos por WhatsApp</a>
<section id="registro"><h2>Reserva tu lugar gratis</h2>
<form id="form-registro"><label for="fullname">Nombre completo</label><input id="fullname" name="nombre">
<label for="email">Correo</label><input id="email" name="email" type="email">
<label for="phone">WhatsApp</label><input id="phone" name="telefono" type="tel">
<button type="submit">Reservar</button></form></section>
</body></html>`;
}

/** El fbevents.js de Meta, falso: guarda en window.__fbq cada llamada y responde getState con los Pixel iniciados. */
const FBEVENTS_FALSO = `(function(){var w=window,f=w.fbq;w.__fbq=w.__fbq||[];if(!f)return;
function anotar(a){w.__fbq.push(Array.prototype.slice.call(a));}
var q=f.queue||[];for(var i=0;i<q.length;i++)anotar(q[i]);f.queue=[];f.callMethod=function(){anotar(arguments);};
f.getState=function(){var px=[];for(var i=0;i<w.__fbq.length;i++){var c=w.__fbq[i];if(c[0]==='init')px.push({id:String(c[1])});}return{pixels:px};};})();`;

interface Landing { eventoId: string; campanaId: string; varianteId: string; codigo: string; fecha: string }

/** Evento publicado + campaña + su primera landing, por la API del alta (specs/011). */
async function nuevaCampana(nombre: string): Promise<Landing> {
  const fecha = fechaDentroDe(12);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Kelin' },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Arequipa', sede: 'Hotel Ficticio' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId, campanaId, varianteId } = (await alta.json()) as { eventoId: string; campanaId: string; varianteId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  publicados.push({ id: eventoId, nombre });
  const v = (await (await crm.get(`/api/admin/variantes/${varianteId}`)).json()) as { codigo: string };
  return { eventoId, campanaId, varianteId, codigo: v.codigo, fecha };
}

async function otraLanding(campanaId: string, nombre: string): Promise<{ varianteId: string; codigo: string }> {
  const r = await crm.post(`/api/admin/campanas/${campanaId}/variantes`, {
    headers: { 'Idempotency-Key': randomUUID() }, data: { nombre, prepararConIA: false },
  });
  expect(r.status(), await r.text()).toBe(201);
  const v = (await r.json()) as { id: string; codigo: string };
  return { varianteId: v.id, codigo: v.codigo };
}

async function subirHtml(varianteId: string, html: string): Promise<void> {
  const r = await crm.post(`/api/admin/variantes/${varianteId}/versiones`, {
    multipart: { archivo: { name: 'landing.html', mimeType: 'text/html', buffer: Buffer.from(html) } },
  });
  expect([200, 201], await r.text()).toContain(r.status());
}

/** Espera la revisión, descarta lo que haya quedado abierto (no es lo que se prueba aquí) y aprueba. */
async function aprobar(varianteId: string): Promise<void> {
  let detalle: { revision?: { estado: string; hallazgos: { id: string; estado: string }[] } } = {};
  await expect.poll(async () => {
    detalle = await (await crm.get(`/api/admin/variantes/${varianteId}`)).json();
    return detalle.revision?.estado ?? 'SIN_REVISION';
  }, { timeout: 60_000 }).not.toMatch(/EN_CURSO|SIN_REVISION/);
  for (const h of detalle.revision?.hallazgos ?? []) {
    if (h.estado === 'ABIERTO') {
      await crm.post(`/api/admin/hallazgos/${h.id}/descartar`, { data: { motivo: 'Prueba E2E de la medición' } });
    }
  }
  const r = await crm.post(`/api/admin/variantes/${varianteId}/aprobar`, { data: { confirmoRevisionManual: true } });
  expect(r.status(), await r.text()).toBe(200);
}

async function medir(varianteId: string, cuerpo: { pixelId: string | null; prefijo: string; etapas: { nombre: string; disparador: string }[] }) {
  const r = await crm.put(`/api/admin/variantes/${varianteId}/medicion`, { data: cuerpo });
  expect(r.status(), await r.text()).toBe(200);
}

/** Las personas por etapa (nombre en Meta) de una landing, según el CRM. */
async function etapasEnElCrm(campanaId: string, varianteId: string): Promise<Record<string, number>> {
  const r = (await (await crm.get(`/api/admin/campanas/${campanaId}/recorrido`)).json()) as {
    porVariante: { varianteId: string; etapas: { evento: string; personas: number }[] }[];
  };
  const v = r.porVariante.find((x) => x.varianteId === varianteId);
  return Object.fromEntries((v?.etapas ?? []).map((e) => [e.evento, e.personas]));
}

async function simularPixel(pixel: string, s: { nombre: string; error?: number | null; conteos?: { evento: string; conteo: number }[] }) {
  const hora = new Date(Math.floor(Date.now() / 3_600_000) * 3_600_000 - 3_600_000).toISOString();
  const r = await crm.put(`/dev/meta-graph/simulacion/${pixel}`, {
    data: { nombre: s.nombre, error: s.error ?? null, conteos: (s.conteos ?? []).map((c) => ({ ...c, hora })) },
  });
  expect(r.status(), await r.text()).toBe(200);
}

async function lecturasDe(pixel: string): Promise<number> {
  return ((await (await crm.get(`/dev/meta-graph/simulacion/${pixel}`)).json()) as { lecturas: number }).lecturas;
}

// ------------------------------------------------------------------ «Systeme.io» local

/** Un origen local que sirve la página final tal cual, como el bloque «Código HTML» de Systeme.io. */
async function systeme(html: string): Promise<{ origen: string; cerrar: () => Promise<void> }> {
  const servidor: Server = createServer((_req, res) => {
    res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
    res.end(html);
  });
  await new Promise<void>((ok) => servidor.listen(0, '127.0.0.1', ok));
  const origen = `http://127.0.0.1:${(servidor.address() as AddressInfo).port}`;
  return { origen, cerrar: () => new Promise<void>((ok) => servidor.close(() => ok())) };
}

/**
 * Rutas del navegador: el Pixel de Meta (fbq falso), WhatsApp y la dirección del CRM escrita en la página final (la de
 * renaser.campanas.api-base) hacia el CRM del trabajo, con el permiso de CORS que el equipo técnico abre en producción.
 */
async function rutas(contexto: BrowserContext, html: string, origen: string): Promise<{ beacons: string[] }> {
  const beacons: string[] = [];
  await contexto.route('https://connect.facebook.net/**', (r) => r.fulfill({ contentType: 'text/javascript', body: FBEVENTS_FALSO }));
  await contexto.route('https://wa.me/**', (r) => r.fulfill({ contentType: 'text/html', body: '<p>WhatsApp</p>' }));
  const base = /<script src="(https?:\/\/[^/"]+)\/l\/[^"]+\/medicion\.js/.exec(html)?.[1];
  expect(base, 'la página final lleva el guion de medición').toBeTruthy();
  await contexto.route(`${base}/**`, async (r) => {
    const url = new URL(r.request().url());
    if (url.pathname.endsWith('/etapas')) beacons.push(r.request().postData() ?? '');
    const respuesta = await r.fetch({ url: `${CRM}${url.pathname}${url.search}` });
    await r.fulfill({ response: respuesta, headers: { ...respuesta.headers(), 'access-control-allow-origin': origen } });
  });
  return { beacons };
}

/** Lo que recibió el Pixel (el fbq falso), cuando ya cargó. */
async function alPixel(page: Page): Promise<unknown[][]> {
  await expect.poll(() => page.evaluate(() => typeof (window as unknown as { fbq?: { callMethod?: unknown } }).fbq?.callMethod)).toBe('function');
  return page.evaluate(() => (window as unknown as { __fbq: unknown[][] }).__fbq);
}

/** Una visita completa: entra, baja a la mitad, toca WhatsApp y se inscribe. */
async function visitar(page: Page, url: string): Promise<void> {
  await page.goto(url);
  await page.waitForTimeout(500);
  await page.evaluate(() => window.scrollTo(0, (document.documentElement.scrollHeight - window.innerHeight) * 0.6));
  await page.waitForTimeout(500);
  const popup = page.waitForEvent('popup');
  await page.locator('#wa').click();
  await (await popup).close();
  await page.locator('#fullname').fill('Rosa Prueba Medición');
  await page.locator('#email').fill(`rosa.${CORRIDA}@ejemplo.pe`);
  await page.locator('#phone').fill(`9${String(randomInt(10_000_000, 99_999_999))}`);
  await page.locator('#renaser-consentimiento').check();
  await page.getByRole('button', { name: 'Reservar' }).click();
  await expect(page.locator('.renaser-listo')).toBeVisible({ timeout: 20_000 });
}

const sha = (b: Buffer | string) => createHash('sha256').update(b).digest('hex');

// ------------------------------------------------------------------ los recorridos

let conPixel: Landing;
let paginaFinal = '';
const etapasDe = (prefijo: string) => ({
  entro: `Etapa_${prefijo}_Entro`, mitad: `Etapa_${prefijo}_Bajo_A_La_Mitad`,
  whatsapp: `Etapa_${prefijo}_Toco_WhatsApp`, registro: `Etapa_${prefijo}_Se_Registro`,
});

test('1. subir un HTML con Pixel, verlo detectado, configurar las etapas y descargar la página final', async ({ page }) => {
  test.setTimeout(180_000);
  conPixel = await nuevaCampana(`Mujeres que Crean Imperios e2e ${CORRIDA}`);
  await entrarEnLaConsola(page);
  await page.goto(`/variantes/${conPixel.varianteId}`);
  await page.locator('#paso-subir input[type=file]').setInputFiles({
    name: 'mujeres.html', mimeType: 'text/html', buffer: Buffer.from(landing(conPixel.fecha, ALTO)),
  });
  const medicion = page.locator('#paso-medicion');
  await expect(medicion).toContainText('Esta landing usa el Pixel de Alto Rendimiento (778440021931735).', { timeout: 30_000 });
  await expect(medicion).toContainText('Viene en la página');
  await expect(medicion.getByText('Nuevo')).toBeVisible();

  // Las etapas: Entró, Bajó a la mitad, Tocó WhatsApp y Se registró, con el prefijo de la corrida.
  await medicion.getByLabel('Prefijo de los eventos').fill(PREFIJO);
  const filas = medicion.locator('.etapas li');
  // Se espera a que cada fila desaparezca antes de contar otra vez (si no, un conteo viejo deja el clic esperando).
  for (let n = await filas.count(); n > 0; n--) {
    await filas.first().getByRole('button', { name: /^Quitar/ }).click();
    await expect(filas).toHaveCount(n - 1);
  }
  for (const [i, [nombre, momento]] of [['Entró', 'entro'], ['Bajó a la mitad', 'bajo:50'], ['Tocó WhatsApp', 'clic:whatsapp'], ['Se registró', 'registro']].entries()) {
    await medicion.getByRole('button', { name: '+ Agregar etapa' }).click();
    // La fila nueva se pinta después del clic: sin esperarla, filas.last() puede ser todavía la anterior y el nombre
    // cae en ella (pasó en la corrida completa del ciclo 5 de QA).
    await expect(filas).toHaveCount(i + 1);
    const fila = filas.nth(i);
    await fila.getByLabel('Nombre').fill(nombre);
    await fila.getByLabel('Cuándo cuenta').selectOption(momento);
  }
  // Un momento que la página no puede cumplir no se puede elegir. (toBeDisabled no mira el `disabled` de un
  // <option> en Playwright 1.63: se comprueba la propiedad del elemento.)
  await expect(filas.first().getByLabel('Cuándo cuenta').locator('option[value="clic:pago"]')).toHaveJSProperty('disabled', true);
  await expect(medicion).toContainText(`En Meta: Etapa_${PREFIJO}_Bajo_A_La_Mitad`);
  await page.screenshot({ path: `${CAPTURAS}/medicion-1-configurar.png`, fullPage: true });
  await medicion.getByRole('button', { name: 'Guardar la medición' }).click();
  await expect(medicion).toContainText('Guardado. Se aplica en la próxima visita, sin volver a pegar nada en Systeme.io.');

  await aprobar(conPixel.varianteId);
  await page.reload();
  // La página final se copia o descarga al final del recorrido, en el Paso 4 (después de la medición).
  const final = page.locator('#pagina-final');
  await expect(final).toContainText('La página final lleva el código de medición.');
  const descarga = page.waitForEvent('download');
  await final.getByRole('button', { name: 'Descargar' }).click();
  const archivo = await descarga;
  const ruta = path.join(CAPTURAS, `medicion-final-${CORRIDA}.html`);
  await archivo.saveAs(ruta);
  paginaFinal = readFileSync(ruta, 'utf8');
  expect(paginaFinal.match(/medicion\.js\?v=1/g)).toHaveLength(1);
  expect(paginaFinal).toContain(`/l/${conPixel.codigo}/medicion.js?v=1" async></script>`);
  expect(paginaFinal).toContain('data-seccion="ponentes"');
  expect(paginaFinal).toContain('data-rn-clic="whatsapp"');
  expect(paginaFinal).not.toContain('Etapa_');
  // Dos descargas dan el mismo archivo (la consola baja el fragmento para pegar, igual que ?formato=fragmento).
  const otra = await crm.get(`/api/admin/variantes/${conPixel.varianteId}/html-final?formato=fragmento`);
  expect(sha(await otra.body())).toBe(sha(paginaFinal));
});

test('2. desde otro origen (Systeme.io simulado): el CRM y el Pixel reciben las mismas etapas, una vez por visita', async ({ browser }) => {
  test.setTimeout(180_000);
  const e = etapasDe(PREFIJO);
  const sitio = await systeme(paginaFinal);
  const contexto = await browser.newContext(CONSOLA);
  try {
    await rutas(contexto, paginaFinal, sitio.origen);
    const page = await contexto.newPage();
    await visitar(page, `${sitio.origen}/mujeres-que-crean-imperios?utm_source=facebook&utm_campaign=e2e`);
    await expect.poll(() => etapasEnElCrm(conPixel.campanaId, conPixel.varianteId), { timeout: 20_000 })
      .toEqual({ [e.entro]: 1, [e.mitad]: 1, [e.whatsapp]: 1, [e.registro]: 1 });
    // Bajar y volver a tocar WhatsApp en la misma visita no cuenta otra vez.
    await page.evaluate(() => window.scrollTo(0, 0));
    await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
    await page.waitForTimeout(800);
    expect(await etapasEnElCrm(conPixel.campanaId, conPixel.varianteId)).toEqual({ [e.entro]: 1, [e.mitad]: 1, [e.whatsapp]: 1, [e.registro]: 1 });

    // AC-06/07: el Pixel de la página (uno solo) recibe trackCustom con los mismos nombres; sin PageView ni Lead de más.
    const llamadas = await alPixel(page);
    expect(llamadas.filter((c) => c[0] === 'init')).toEqual([['init', ALTO]]);
    expect(llamadas.filter((c) => c[0] === 'track')).toEqual([['track', 'PageView']]);
    expect(llamadas.filter((c) => c[0] === 'trackCustom').map((c) => c[1])).toEqual([e.entro, e.mitad, e.whatsapp, e.registro]);
    await page.screenshot({ path: `${CAPTURAS}/medicion-2-systeme.png` });
  } finally {
    await contexto.close();
    await sitio.cerrar();
  }

  // AC-11: la landing dice dónde está publicada y que el Pixel activo coincide.
  const consola = await browser.newPage(CONSOLA);
  await entrarEnLaConsola(consola);
  await consola.goto(`/variantes/${conPixel.varianteId}`);
  const medicion = consola.locator('#paso-medicion');
  await expect(medicion).toContainText(`Publicada en ${new URL(sitio.origen).host}/mujeres-que-crean-imperios`);
  await expect(medicion).toContainText('Coincide');
  await consola.close();
});

test('2b. una página sin Pixel con el Pixel elegido en el CRM: PageView y Lead una vez, y «Se registró»', async ({ browser }) => {
  test.setTimeout(180_000);
  const l = await nuevaCampana(`Sin Pixel e2e ${CORRIDA}`);
  const prefijo = `${PREFIJO}b`;
  await subirHtml(l.varianteId, landing(l.fecha, null));
  // AC-02: elegirlo en la consola, de la lista de Pixel que ve la cuenta de Meta del CRM.
  const consola = await browser.newPage(CONSOLA);
  await entrarEnLaConsola(consola);
  await consola.goto(`/variantes/${l.varianteId}`);
  const medicion = consola.locator('#paso-medicion');
  await expect(medicion).toContainText('Esta landing no tiene Pixel: elige uno para que el CRM lo agregue.', { timeout: 30_000 });
  const selector = medicion.getByLabel('Pixel que agrega el CRM');
  await expect(selector.locator(`option[value="${ALQUIMIA}"]`)).toHaveText(`Pixel de Alquimia y Experience · ${ALQUIMIA}`);
  await selector.selectOption(ALQUIMIA);
  await medicion.getByLabel('Prefijo de los eventos').fill(prefijo);
  await consola.screenshot({ path: `${CAPTURAS}/medicion-2b-elegir-pixel.png`, fullPage: true });
  await medicion.getByRole('button', { name: 'Guardar la medición' }).click();
  await expect(medicion).toContainText('Guardado.');
  await consola.close();
  // La propuesta trae Entró, Empezó formulario y Se registró (las de la marca que esta página puede cumplir).
  await aprobar(l.varianteId);
  const html = await (await crm.get(`/api/admin/variantes/${l.varianteId}/html-final`)).text();
  const sitio = await systeme(html);
  const contexto = await browser.newContext(CONSOLA);
  try {
    await rutas(contexto, html, sitio.origen);
    const page = await contexto.newPage();
    await visitar(page, `${sitio.origen}/sin-pixel`);
    await expect.poll(() => etapasEnElCrm(l.campanaId, l.varianteId), { timeout: 20_000 })
      .toMatchObject({ [`Etapa_${prefijo}_Entro`]: 1, [`Etapa_${prefijo}_Se_Registro`]: 1 });
    const llamadas = await alPixel(page);
    expect(llamadas.filter((c) => c[0] === 'init')).toEqual([['init', ALQUIMIA]]);
    expect(llamadas.filter((c) => c[0] === 'track').map((c) => c[1])).toEqual(['PageView', 'Lead']);
    expect(llamadas.filter((c) => c[0] === 'trackCustom').map((c) => c[1])).toContain(`Etapa_${prefijo}_Se_Registro`);
  } finally {
    await contexto.close();
    await sitio.cerrar();
  }
});

test('3. cambiar una etapa en el CRM: la siguiente visita usa la nueva sin tocar la página', async ({ browser }) => {
  test.setTimeout(180_000);
  const consola = await browser.newPage(CONSOLA);
  await entrarEnLaConsola(consola);
  await consola.goto(`/variantes/${conPixel.varianteId}`);
  const medicion = consola.locator('#paso-medicion');
  const fila = medicion.locator('.etapas li').nth(1);
  await fila.getByLabel('Nombre').fill('Llegó a la mitad');
  // AC-10: la etapa ya tiene datos: avisa que Meta la contará como nueva.
  await expect(fila).toContainText('Meta la contará como una etapa nueva; lo anterior queda con el nombre viejo.');
  await consola.screenshot({ path: `${CAPTURAS}/medicion-3-aviso-nombre.png`, fullPage: true });
  await medicion.getByRole('button', { name: 'Guardar la medición' }).click();
  await expect(medicion).toContainText('Guardado.');
  await consola.close();

  // La página final no cambia.
  const otra = await crm.get(`/api/admin/variantes/${conPixel.varianteId}/html-final?formato=fragmento`);
  expect(sha(await otra.body())).toBe(sha(paginaFinal));
  const sitio = await systeme(paginaFinal);
  const contexto = await browser.newContext(CONSOLA);
  try {
    await rutas(contexto, paginaFinal, sitio.origen);
    const page = await contexto.newPage();
    await page.goto(`${sitio.origen}/mujeres-que-crean-imperios`);
    await page.evaluate(() => window.scrollTo(0, (document.documentElement.scrollHeight - window.innerHeight) * 0.6));
    await expect.poll(() => etapasEnElCrm(conPixel.campanaId, conPixel.varianteId), { timeout: 20_000 })
      .toMatchObject({ [`Etapa_${PREFIJO}_Llego_A_La_Mitad`]: 1, [`Etapa_${PREFIJO}_Entro`]: 2 });
    const llamadas = await alPixel(page);
    expect(llamadas.filter((c) => c[0] === 'trackCustom').map((c) => c[1])).toContain(`Etapa_${PREFIJO}_Llego_A_La_Mitad`);
  } finally {
    await contexto.close();
    await sitio.cerrar();
  }
});

test('4. Meta simulado: «En el CRM» frente a «En Meta», «Actualizar ahora» y los errores 190 y 10', async ({ page }) => {
  test.setTimeout(240_000);
  // Una landing propia con un Pixel propio de la corrida, que la Graph API simulada conoce y con conteos.
  const l = await nuevaCampana(`Meta simulado e2e ${CORRIDA}`);
  const pixel = pixelNuevo();
  const prefijo = `${PREFIJO}m`;
  await subirHtml(l.varianteId, landing(l.fecha, null));
  await medir(l.varianteId, { pixelId: pixel, prefijo, etapas: [{ nombre: 'Entró', disparador: 'entro' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }] });
  for (let i = 0; i < 4; i++) {
    const cuerpo = (evento: string) => JSON.stringify({ v: 1, visita: randomUUID(), evento, nombre: 'x', orden: 1, disparador: 'entro', utm: {} });
    expect((await crm.post(`/l/${l.codigo}/etapas`, { headers: { 'content-type': 'text/plain' }, data: cuerpo(`Etapa_${prefijo}_Entro`) })).status()).toBe(204);
    if (i < 2) await crm.post(`/l/${l.codigo}/etapas`, { headers: { 'content-type': 'text/plain' }, data: cuerpo(`Etapa_${prefijo}_Bajo_A_La_Mitad`) });
  }
  await simularPixel(pixel, { nombre: 'Pixel de prueba e2e', conteos: [{ evento: `Etapa_${prefijo}_Entro`, conteo: 3 }] });

  const respuestas: string[] = [];
  page.on('response', async (r) => {
    if (/\/api\/|medicion\.js/.test(r.url())) respuestas.push(await r.text().catch(() => ''));
  });
  await entrarEnLaConsola(page);
  await page.goto(`/eventos/${l.eventoId}/campanas`);
  await page.getByText('Recorrido en la landing y resultados').first().click();
  const actualizar = page.getByRole('button', { name: 'Actualizar ahora' });
  await expect(actualizar).toBeVisible({ timeout: 30_000 });
  const antes = await lecturasDe(pixel);
  await actualizar.click();
  await expect(page.getByText('Meta actualizado hace un momento')).toBeVisible({ timeout: 30_000 });
  expect(await lecturasDe(pixel)).toBeGreaterThan(antes);
  const filas = page.locator('ol.recorrido li');
  await expect(filas.first()).toContainText('En el CRM: 4');
  await expect(filas.first()).toContainText('En Meta: 3');
  await expect(filas.first()).toContainText('Meta recibió 75 %');
  await expect(filas.nth(1)).toContainText('Meta no la informó');
  await expect(page.getByText(/Se lee sola cada 30 minutos · Meta: desde el \d{1,2}\/\d{1,2}/)).toBeVisible();
  // Se desactiva 60 s; otra lectura en ese tiempo no lee a Meta.
  await expect(page.getByRole('button', { name: 'Actualizar ahora' })).toBeDisabled();
  await expect(page.getByText(/Otra vez en \d+ s/)).toBeVisible();
  const leidas = await lecturasDe(pixel);
  await crm.post(`/api/admin/campanas/${l.campanaId}/meta/actualizar`);
  expect(await lecturasDe(pixel)).toBe(leidas);
  await page.screenshot({ path: `${CAPTURAS}/medicion-4-en-meta.png`, fullPage: true });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({ path: `${CAPTURAS}/medicion-4-en-meta-celular.png`, fullPage: true });
  await page.setViewportSize({ width: 1440, height: 900 });

  // Sin acceso al Pixel (10) y sin la cuenta conectada (190): el motivo en llano y nunca lo que dijo Meta.
  for (const [error, texto] of [[10, 'La cuenta de Meta del CRM no tiene acceso al Pixel'], [190, 'Falta conectar la cuenta de Meta del CRM.']] as const) {
    const otra = await nuevaCampana(`Meta error ${error} e2e ${CORRIDA}`);
    const otro = pixelNuevo();
    await subirHtml(otra.varianteId, landing(otra.fecha, null));
    await medir(otra.varianteId, { pixelId: otro, prefijo: `${PREFIJO}e${error}`, etapas: [{ nombre: 'Entró', disparador: 'entro' }] });
    await simularPixel(otro, { nombre: `Pixel con error ${error}`, error });
    await page.goto(`/eventos/${otra.eventoId}/campanas`);
    await page.getByText('Recorrido en la landing y resultados').first().click();
    await page.getByRole('button', { name: 'Actualizar ahora' }).click();
    await expect(page.getByText(texto)).toBeVisible({ timeout: 30_000 });
    await page.screenshot({ path: `${CAPTURAS}/medicion-4-error-${error}.png`, fullPage: true });
  }
  // AC-17: el token de Meta no aparece en ninguna respuesta que vio el navegador.
  expect(respuestas.length).toBeGreaterThan(0);
  for (const cuerpo of respuestas) {
    expect(cuerpo).not.toContain(TOKEN_DEV);
    expect(cuerpo).not.toContain('(simulado)');
  }
  const guion = await (await crm.get(`/l/${l.codigo}/medicion.js?v=1`)).text();
  expect(guion).toContain(`Etapa_${prefijo}_Entro`);
  expect(guion).not.toContain(TOKEN_DEV);
});

test('5. la vista previa (consola y ?rn_vista=1) no registra nada, ni en el CRM ni en el Pixel', async ({ browser }) => {
  test.setTimeout(180_000);
  const antes = await etapasEnElCrm(conPixel.campanaId, conPixel.varianteId);
  const sitio = await systeme(paginaFinal);
  const contexto = await browser.newContext(CONSOLA);
  try {
    const { beacons } = await rutas(contexto, paginaFinal, sitio.origen);
    const page = await contexto.newPage();
    await page.goto(`${sitio.origen}/mujeres-que-crean-imperios?rn_vista=1`);
    await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
    await page.locator('#wa').click();
    await page.waitForTimeout(1_500);
    const llamadas = await alPixel(page);
    expect(llamadas.filter((c) => c[0] === 'trackCustom')).toEqual([]);
    expect(beacons).toEqual([]);

    // La vista previa de la consola: el mismo guion, en el marco aislado.
    const consola = await contexto.newPage();
    await entrarEnLaConsola(consola);
    await consola.goto(`/variantes/${conPixel.varianteId}`);
    await expect(consola.locator('iframe[title="Vista previa en escritorio"]')).toBeVisible({ timeout: 30_000 });
    await consola.waitForTimeout(3_000);
    expect(beacons).toEqual([]);
  } finally {
    await contexto.close();
    await sitio.cerrar();
  }
  expect(await etapasEnElCrm(conPixel.campanaId, conPixel.varianteId)).toEqual(antes);
});

// ------------------------------------------------------------------ landings del generador

/** Un zip sin comprimir (método «stored»): lo que sube el panel del generador, en mínimo. */
function zip(archivos: Record<string, string>): Buffer {
  const tabla = new Uint32Array(256).map((_, n) => {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    return c >>> 0;
  });
  const crc = (b: Buffer) => {
    let c = 0xffffffff;
    for (const x of b) c = tabla[(c ^ x) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
  };
  const locales: Buffer[] = [];
  const centrales: Buffer[] = [];
  let desplazamiento = 0;
  for (const [nombre, texto] of Object.entries(archivos)) {
    const datos = Buffer.from(texto);
    const n = Buffer.from(nombre);
    const c = crc(datos);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0); local.writeUInt16LE(20, 4); local.writeUInt16LE(0x0800, 6);
    local.writeUInt32LE(c, 14); local.writeUInt32LE(datos.length, 18); local.writeUInt32LE(datos.length, 22);
    local.writeUInt16LE(n.length, 26);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0); central.writeUInt16LE(20, 4); central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x0800, 8); central.writeUInt32LE(c, 16); central.writeUInt32LE(datos.length, 20);
    central.writeUInt32LE(datos.length, 24); central.writeUInt16LE(n.length, 28); central.writeUInt32LE(desplazamiento, 42);
    locales.push(local, n, datos);
    centrales.push(central, n);
    desplazamiento += local.length + n.length + datos.length;
  }
  const centralTodo = Buffer.concat(centrales);
  const fin = Buffer.alloc(22);
  fin.writeUInt32LE(0x06054b50, 0); fin.writeUInt16LE(centrales.length / 2, 8); fin.writeUInt16LE(centrales.length / 2, 10);
  fin.writeUInt32LE(centralTodo.length, 12); fin.writeUInt32LE(desplazamiento, 16);
  return Buffer.concat([...locales, centralTodo, fin]);
}

/** La landing del generador en mínimo: manda «entró» al CRM como el kit (sendBeacon a /l/<código>/etapas). */
function sitioDelGenerador(fecha: string, evento: string): string {
  return `<!doctype html><html lang="es"><head><meta charset="utf-8"><title>Crea tu Reino</title></head><body>
<h1>Crea tu Reino</h1><p>${fechaLarga(fecha)}, 6:00 p. m. · Arequipa</p>
<form><label for="n">Nombre completo</label><input id="n" name="nombre" type="text">
<label for="t">WhatsApp</label><input id="t" name="telefono" type="tel"><button type="submit">Enviar</button></form>
<script>(function(){if(/[?&]rn_vista=1/.test(location.search))return;var m=/^\\/l\\/([^/]+)\\/v(\\d+)\\//.exec(location.pathname);
if(!m)return;var c=JSON.stringify({v:+m[2],visita:crypto.randomUUID(),evento:'${evento}',nombre:'Entró',orden:1,disparador:'entro',utm:{}});
navigator.sendBeacon('/l/'+m[1]+'/etapas',c);})();</script></body></html>`;
}

/** Lo que manda el panel del generador al publicar (panel/src/crm.ts, medicionParaCrm). */
function publicar(varianteId: string, html: string, medicion: object | null) {
  const multipart: Record<string, string | { name: string; mimeType: string; buffer: Buffer }> = {
    numero: '1', archivo: { name: 'sitio.zip', mimeType: 'application/zip', buffer: zip({ 'index.html': html }) },
  };
  if (medicion) multipart.medicion = JSON.stringify(medicion);
  return crm.post(`/api/admin/variantes/${varianteId}/sitios`, { multipart });
}

test('6. landings del generador: la del Pixel real se compara con Meta; la de prueba y la de antes lo dicen', async ({ page }) => {
  test.setTimeout(240_000);
  const l = await nuevaCampana(`Crea tu Reino e2e ${CORRIDA}`);
  const prefijo = `Crea_Reino_${CORRIDA}`;
  const evento = `Etapa_${prefijo}_Entro`;
  const real = pixelNuevo();
  const etapas = [{ nombre: 'Entró', disparador: 'entro', orden: 1, evento },
    { nombre: 'Vio precios', disparador: 'seccion:planes', orden: 2, evento: `Etapa_${prefijo}_Vio_Precios` }];
  const r = await publicar(l.varianteId, sitioDelGenerador(l.fecha, evento), { pixelId: real, modo: 'real', prefijo, etapas });
  expect(r.status(), await r.text()).toBe(201);
  await aprobar(l.varianteId);
  const prueba = await otraLanding(l.campanaId, 'Generador de prueba');
  const pixelPrueba = pixelNuevo();
  expect((await publicar(prueba.varianteId, sitioDelGenerador(l.fecha, evento), { pixelId: pixelPrueba, modo: 'prueba', prefijo, etapas })).status()).toBe(201);
  const antes = await otraLanding(l.campanaId, 'Generador de antes');
  expect((await publicar(antes.varianteId, sitioDelGenerador(l.fecha, evento), null)).status()).toBe(201);

  // AC-19: la landing muestra la medición sin dejar editarla, con el enlace al generador.
  await entrarEnLaConsola(page);
  await page.goto(`/variantes/${l.varianteId}`);
  const medicion = page.locator('#paso-medicion');
  await expect(medicion).toContainText(`Prefijo ${prefijo} · 2 etapas: Entró, Vio precios.`, { timeout: 30_000 });
  await expect(medicion).toContainText('Estas etapas se cambian en el generador de landings.');
  await expect(medicion.getByRole('link', { name: 'Abrir el generador' })).toBeVisible();
  await expect(medicion.locator('input')).toHaveCount(0);
  await expect(medicion).not.toContainText('Dónde está publicada');

  // Una visita a /l/<código>/, servida por el CRM.
  const visita = await page.context().newPage();
  await visita.goto(`${CRM}/l/${l.codigo}/`);
  // «Vio precios» está configurada y nadie llegó todavía: el CRM la lista con 0 (hallazgo F-01 de QA).
  await expect.poll(() => etapasEnElCrm(l.campanaId, l.varianteId), { timeout: 20_000 })
    .toEqual({ [evento]: 1, [`Etapa_${prefijo}_Vio_Precios`]: 0 });
  await visita.close();

  // AC-20/21: «Actualizar ahora» lee el Pixel real; el de prueba no se lee y la pantalla lo dice.
  // «Vio precios» no tiene visitas en el CRM (p. ej., un bloqueador cortó el beacon) pero Meta sí la registró.
  await simularPixel(real, { nombre: 'Pixel real e2e', conteos: [{ evento, conteo: 1 }, { evento: `Etapa_${prefijo}_Vio_Precios`, conteo: 2 }] });
  await simularPixel(pixelPrueba, { nombre: 'Pixel de prueba e2e', conteos: [{ evento, conteo: 9 }] });
  await page.goto(`/eventos/${l.eventoId}/campanas`);
  await page.getByText('Recorrido en la landing y resultados').first().click();
  await page.getByRole('button', { name: 'Actualizar ahora' }).click();
  await expect(page.getByText('Meta actualizado hace un momento')).toBeVisible({ timeout: 30_000 });
  const fila = page.locator('ol.recorrido li').first();
  await expect(fila).toContainText('En el CRM: 1');
  await expect(fila).toContainText('En Meta: 1');
  // AC-14/20: cada etapa configurada muestra sus dos cifras, también la que solo registró Meta (hallazgo F-01 de QA).
  await expect(page.locator('ol.recorrido li', { hasText: 'Vio precios' })).toContainText('En Meta: 2');
  await expect(page.getByText('Generador de prueba: esta landing no envía datos a Meta: se publicó en modo de prueba.')).toBeVisible();
  await expect(page.getByText('Generador de antes: esta versión se publicó antes de que el CRM guardara su Pixel.')).toBeVisible();
  expect(await lecturasDe(real)).toBeGreaterThanOrEqual(1);
  expect(await lecturasDe(pixelPrueba)).toBe(0);
  await page.screenshot({ path: `${CAPTURAS}/medicion-6-generador.png`, fullPage: true });
});

test('7. lo que se edita en la medición no se pierde cuando la página vuelve a pedir la landing', async ({ page }) => {
  test.setTimeout(180_000);
  // Hallazgo F-02 de QA: la página de la landing vuelve a pedir el detalle mientras se revisa (cada 3 s), al relanzar la
  // revisión, al descartar un hallazgo o al aprobar; lo que se estaba editando en la medición, sin guardar, no debe borrarse.
  const l = await nuevaCampana(`Edicion sin guardar e2e ${CORRIDA}`);
  await subirHtml(l.varianteId, landing(l.fecha, ALTO));
  await expect.poll(async () => {
    const d = (await (await crm.get(`/api/admin/variantes/${l.varianteId}`)).json()) as { revision?: { estado: string } };
    return d.revision?.estado ?? 'SIN_REVISION';
  }, { timeout: 60_000 }).not.toMatch(/EN_CURSO|SIN_REVISION/);
  await entrarEnLaConsola(page);
  await page.goto(`/variantes/${l.varianteId}`);
  const medicion = page.locator('#paso-medicion');
  await expect(medicion).toContainText('Esta landing usa el Pixel de Alto Rendimiento', { timeout: 30_000 });
  const prefijo = medicion.getByLabel('Prefijo de los eventos');
  const primera = medicion.locator('.etapas li').first().getByLabel('Nombre');
  await prefijo.fill(`${PREFIJO}s`);
  await primera.fill('Entró a la landing');

  const recargada = page.waitForResponse((r) => r.request().method() === 'GET' && r.url().endsWith(`/api/admin/variantes/${l.varianteId}`));
  await page.getByRole('button', { name: 'Relanzar revisión' }).click();
  await recargada;
  await page.waitForTimeout(3_500);
  await expect(prefijo).toHaveValue(`${PREFIJO}s`);
  await expect(primera).toHaveValue('Entró a la landing');
});

test('8. sin visitas en el CRM pero con lo que registró Meta: cada etapa muestra sus dos cifras', async ({ page }) => {
  test.setTimeout(180_000);
  // Hallazgo F-03 de QA (ciclo 3): si a todas las visitas les bloquearon el aviso al CRM (spec, «Bloqueadores»), Meta
  // igual las registra. La pantalla no puede esconder la cifra «En Meta» de cada etapa tras «Todavía no hay visitas».
  const l = await nuevaCampana(`Solo en Meta e2e ${CORRIDA}`);
  const pixel = pixelNuevo();
  const prefijo = `${PREFIJO}z`;
  await subirHtml(l.varianteId, landing(l.fecha, null));
  await medir(l.varianteId, { pixelId: pixel, prefijo, etapas: [{ nombre: 'Entró', disparador: 'entro' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }] });
  await simularPixel(pixel, { nombre: 'Pixel solo en Meta e2e', conteos: [
    { evento: `Etapa_${prefijo}_Entro`, conteo: 3 }, { evento: `Etapa_${prefijo}_Bajo_A_La_Mitad`, conteo: 2 }] });

  await entrarEnLaConsola(page);
  await page.goto(`/eventos/${l.eventoId}/campanas`);
  await page.getByText('Recorrido en la landing y resultados').first().click();
  await page.getByRole('button', { name: 'Actualizar ahora' }).click();
  await expect(page.getByText('Meta actualizado hace un momento')).toBeVisible({ timeout: 30_000 });
  const filas = page.locator('ol.recorrido li');
  await expect(filas).toHaveCount(2);
  await expect(filas.first()).toContainText('En el CRM: 0');
  await expect(filas.first()).toContainText('En Meta: 3');
  await expect(filas.nth(1)).toContainText('En Meta: 2');
});

test('9. una landing con visitas y otra sin ninguna: el total no saca caídas de mezclar sus etapas', async ({ page }) => {
  test.setTimeout(180_000);
  // Hallazgo F-04 de QA (ciclo 3): las etapas configuradas de una landing que nadie visitó todavía no se intercalan con
  // 0 entre las de la que sí tiene visitas: ni «−100 % desde la anterior» ni «Aquí se va más gente» que vengan de otra
  // landing, y la caída real de la landing medida (Entró 4 → Bajó a la mitad 2) se sigue viendo.
  const l = await nuevaCampana(`Dos landings e2e ${CORRIDA}`);
  const prefijoA = `${PREFIJO}a`;
  await subirHtml(l.varianteId, landing(l.fecha, null));
  await medir(l.varianteId, { pixelId: null, prefijo: prefijoA, etapas: [{ nombre: 'Entró', disparador: 'entro' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }] });
  const b = await otraLanding(l.campanaId, 'Landing B sin visitas');
  await subirHtml(b.varianteId, landing(l.fecha, null));
  await medir(b.varianteId, { pixelId: null, prefijo: `${PREFIJO}b`, etapas: [{ nombre: 'Entró', disparador: 'entro' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }] });
  const cuerpo = (visita: string, evento: string, orden: number, disparador: string) =>
    JSON.stringify({ v: 1, visita, evento, nombre: 'x', orden, disparador, utm: {} });
  for (let i = 0; i < 4; i++) {
    const visita = randomUUID();
    expect((await crm.post(`/l/${l.codigo}/etapas`, { headers: { 'content-type': 'text/plain' }, data: cuerpo(visita, `Etapa_${prefijoA}_Entro`, 1, 'entro') })).status()).toBe(204);
    if (i < 2) {
      expect((await crm.post(`/l/${l.codigo}/etapas`, { headers: { 'content-type': 'text/plain' }, data: cuerpo(visita, `Etapa_${prefijoA}_Bajo_A_La_Mitad`, 2, 'bajo:50') })).status()).toBe(204);
    }
  }

  await entrarEnLaConsola(page);
  await page.goto(`/eventos/${l.eventoId}/campanas`);
  await page.getByText('Recorrido en la landing y resultados').first().click();
  const filas = page.locator('ol.recorrido li');
  await expect(filas.first()).toContainText('En el CRM: 4', { timeout: 30_000 });
  await page.screenshot({ path: `${CAPTURAS}/medicion-9-dos-landings.png`, fullPage: true });
  await expect(filas.filter({ hasText: 'En el CRM: 0' }).filter({ hasText: 'desde la anterior' })).toHaveCount(0);
  const peor = filas.filter({ hasText: 'Aquí se va más gente' });
  await expect(peor).toHaveCount(1);
  await expect(peor).toContainText('Bajó a la mitad');
  await expect(peor).toContainText('En el CRM: 2');
  await expect(peor).toContainText('−50 % desde la anterior');
});

test('10. dos landings con etapas distintas: el total respeta el orden configurado y no inventa caídas', async ({ page }) => {
  test.setTimeout(180_000);
  // Hallazgo F-05 de QA (ciclo 5), resto de F-04: la landing 1 mide Entró y Bajó a la mitad; la 2, Entró, Vio precios y
  // Bajó a la mitad. En la 2, nadie se pierde entre Entró y Vio precios (2 → 2) y Vio precios va antes de Bajó a la
  // mitad. El total no puede ponerla después de «Bajó a la mitad» ni sacarle una caída (ni «Aquí se va más gente»)
  // comparándola con filas que suman la landing 1, que no tiene esa etapa.
  const l = await nuevaCampana(`Etapas distintas e2e ${CORRIDA}`);
  const prefijoA = `${PREFIJO}c`;
  const prefijoB = `${PREFIJO}d`;
  await subirHtml(l.varianteId, landing(l.fecha, null));
  await medir(l.varianteId, { pixelId: null, prefijo: prefijoA, etapas: [{ nombre: 'Entró', disparador: 'entro' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }] });
  const b = await otraLanding(l.campanaId, 'Landing 2 con Vio precios');
  await subirHtml(b.varianteId, landing(l.fecha, null));
  await medir(b.varianteId, { pixelId: null, prefijo: prefijoB, etapas: [{ nombre: 'Entró', disparador: 'entro' },
    { nombre: 'Vio precios', disparador: 'seccion:ponentes' }, { nombre: 'Bajó a la mitad', disparador: 'bajo:50' }] });
  const etapa = async (codigo: string, visita: string, evento: string, orden: number, disparador: string) =>
    expect((await crm.post(`/l/${codigo}/etapas`, { headers: { 'content-type': 'text/plain' },
      data: JSON.stringify({ v: 1, visita, evento, nombre: 'x', orden, disparador, utm: {} }) })).status()).toBe(204);
  // Landing 1: 10 entran y 5 bajan a la mitad (−50 %).
  for (let i = 0; i < 10; i++) {
    const visita = randomUUID();
    await etapa(l.codigo, visita, `Etapa_${prefijoA}_Entro`, 1, 'entro');
    if (i < 5) await etapa(l.codigo, visita, `Etapa_${prefijoA}_Bajo_A_La_Mitad`, 2, 'bajo:50');
  }
  // Landing 2: 2 entran, los 2 ven los precios y los 2 bajan a la mitad (nadie se pierde).
  for (let i = 0; i < 2; i++) {
    const visita = randomUUID();
    await etapa(b.codigo, visita, `Etapa_${prefijoB}_Entro`, 1, 'entro');
    await etapa(b.codigo, visita, `Etapa_${prefijoB}_Vio_Precios`, 2, 'seccion:ponentes');
    await etapa(b.codigo, visita, `Etapa_${prefijoB}_Bajo_A_La_Mitad`, 3, 'bajo:50');
  }

  await entrarEnLaConsola(page);
  await page.goto(`/eventos/${l.eventoId}/campanas`);
  await page.getByText('Recorrido en la landing y resultados').first().click();
  const filas = page.locator('ol.recorrido li');
  await expect(filas.first()).toContainText('En el CRM: 12', { timeout: 30_000 });
  await page.screenshot({ path: `${CAPTURAS}/medicion-10-etapas-distintas.png`, fullPage: true });
  // textContent: la etiqueta se ve en mayúsculas por CSS, innerText las devolvería así.
  const nombres = (await filas.locator('.etiqueta').allTextContents()).map((n) => n.trim());
  expect(nombres.indexOf('Vio precios'), `orden del total: ${nombres.join(' → ')}`).toBeGreaterThanOrEqual(0);
  expect(nombres.indexOf('Vio precios'), `orden del total: ${nombres.join(' → ')}`).toBeLessThan(nombres.indexOf('Bajó a la mitad'));
  const vioPrecios = filas.filter({ hasText: 'Vio precios' });
  await expect(vioPrecios).toContainText('En el CRM: 2');
  await expect(vioPrecios).not.toContainText('desde la anterior');
  await expect(vioPrecios).not.toContainText('Aquí se va más gente');
});

test('11. el total compara con Meta solo lo de las landings cuyo Pixel se lee', async ({ page }) => {
  test.setTimeout(180_000);
  // Hallazgo F-06 de QA (ciclo 5): la landing 1 no tiene Pixel (la pantalla lo avisa y no se compara con Meta) y la 2
  // sí. Al juntar «Entró» por nombre, el total no puede dividir lo que recibió Meta de la landing 2 entre las visitas
  // de las dos: Meta recibió las 2 de las 2 visitas que podía recibir, no «17 %».
  const l = await nuevaCampana(`Sin Pixel y con Pixel e2e ${CORRIDA}`);
  const prefijoA = `${PREFIJO}e`;
  const prefijoB = `${PREFIJO}f`;
  const pixel = pixelNuevo();
  await subirHtml(l.varianteId, landing(l.fecha, null));
  await medir(l.varianteId, { pixelId: null, prefijo: prefijoA, etapas: [{ nombre: 'Entró', disparador: 'entro' }] });
  const b = await otraLanding(l.campanaId, 'Landing 2 con Pixel');
  await subirHtml(b.varianteId, landing(l.fecha, null));
  await medir(b.varianteId, { pixelId: pixel, prefijo: prefijoB, etapas: [{ nombre: 'Entró', disparador: 'entro' }] });
  await simularPixel(pixel, { nombre: 'Pixel con y sin e2e', conteos: [{ evento: `Etapa_${prefijoB}_Entro`, conteo: 2 }] });
  const etapa = async (codigo: string, evento: string) =>
    expect((await crm.post(`/l/${codigo}/etapas`, { headers: { 'content-type': 'text/plain' },
      data: JSON.stringify({ v: 1, visita: randomUUID(), evento, nombre: 'x', orden: 1, disparador: 'entro', utm: {} }) })).status()).toBe(204);
  for (let i = 0; i < 10; i++) await etapa(l.codigo, `Etapa_${prefijoA}_Entro`);
  for (let i = 0; i < 2; i++) await etapa(b.codigo, `Etapa_${prefijoB}_Entro`);

  await entrarEnLaConsola(page);
  await page.goto(`/eventos/${l.eventoId}/campanas`);
  await page.getByText('Recorrido en la landing y resultados').first().click();
  await page.getByRole('button', { name: 'Actualizar ahora' }).click();
  await expect(page.getByText('Meta actualizado hace un momento')).toBeVisible({ timeout: 30_000 });
  const entro = page.locator('ol.recorrido li').filter({ hasText: 'Entró' });
  await expect(entro.first()).toContainText('En Meta: 2');
  await page.screenshot({ path: `${CAPTURAS}/medicion-11-sin-pixel-y-con-pixel.png`, fullPage: true });
  // Sola, la landing 2 se compara bien. (El selector «Landing» de los filtros del recorrido.)
  const landingElegida = page.locator('.filtros label', { has: page.getByText('Landing', { exact: true }) }).locator('select');
  await landingElegida.selectOption({ label: 'Landing 2 con Pixel' });
  await expect(entro.first()).toContainText('Meta recibió 100 %');
  // En el total, lo que se diga que recibió Meta se mide con las visitas que Meta podía recibir.
  await landingElegida.selectOption({ label: 'Toda la campaña' });
  await expect(entro.first()).toContainText('En el CRM: 12');
  const recibio = /Meta recibió (\d+) %/.exec(await entro.first().innerText());
  if (recibio) expect(Number(recibio[1]), 'Meta recibió en el total').toBe(100);
});
