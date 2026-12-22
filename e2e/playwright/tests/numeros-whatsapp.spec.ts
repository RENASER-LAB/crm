import { execFileSync } from 'node:child_process';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext, type Locator, type Page } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, abrirExportar, entrarEnLaConsola } from './consola';

// Varios números de WhatsApp en un solo bot, con coexistencia (spec 025), por la consola y de punta a punta en local:
//   1. Ajustes → «Números de WhatsApp»: la lista con el principal, «Conectar número» con el registro integrado falso del
//      perfil dev (AC-17), «Comprobar conexión» punto por punto (AC-14) y la edición del propósito Ventas con su guía;
//   2. el formulario del evento: «Números que lo atienden» marca el número de Kelin y el enlace de la lista de
//      verificación y el botón de Instagram hacia WhatsApp llevan a wa.me/51969485100 con el código (AC-08; la landing la cubre
//      NumerosWhatsAppIT, porque la vista previa necesita registro.js, que el JAR de ensayo no trae);
//   3. Conversaciones: cada WhatsApp con sus chats y, en «Todos juntos», de cuál es cada uno (AC-09);
//   4. «Exportar a Excel» por número, sin las personas del otro número (AC-10);
//   5. nunca aparece un token, ni en la pantalla ni en lo que responde el CRM (AC-12);
//   6. a 1280 × 800 y a 390 × 844, sin desplazamiento lateral.
// El registro integrado falso conecta un número de ensayo (+51 969 485 100); el test lo renombra «Kelin Merma».
// Necesita la pila de pila-grupos.py (CRM en perfil dev, bot con canal falso y la consola con ng serve); se corre con
// E2E_SPECS=tests/numeros-whatsapp.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Las capturas van a E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
/** El registro integrado falso del perfil dev: la cuenta de WhatsApp que "elige" la gente y el número que crea el bot. */
const WABA_FALSA = '100000000000001';
const NUMERO_KELIN = '51969485100';
const NUMERO_RENASER = '51928439930';
/** Valores que jamás deben verse: el token de ensayo del bot, uno de Meta, una cabecera o un texto largo opaco. */
const PARECE_TOKEN = /token-de-ensayo|EAA[A-Za-z0-9]{20,}|Bearer\s+\S+|[A-Za-z0-9_-]{40,}/;

/** Un número peruano nuevo en cada corrida. */
const numeroNuevo = (): string => `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;

/** Una persona le escribe «Hola» a un número de WhatsApp del bot por el webhook firmado de Meta. */
async function escribirAlBot(bot: APIRequestContext, cuentaExterna: string, numero: string, perfil: string, texto = 'Hola'): Promise<void> {
  const cuerpo = JSON.stringify({
    object: 'whatsapp_business_account',
    entry: [{ changes: [{ field: 'messages', value: {
      metadata: { phone_number_id: cuentaExterna },
      contacts: [{ profile: { name: perfil }, wa_id: numero }],
      messages: [{ id: `wamid.e2e-numeros-${randomUUID()}`, from: numero, timestamp: String(Math.floor(Date.now() / 1000)), type: 'text', text: { body: texto } }],
    } }] }],
  });
  const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
  const r = await bot.post('/webhooks/whatsapp', {
    data: cuerpo,
    headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` },
  });
  expect(r.status(), await r.text()).toBe(200);
}

interface Alta {
  eventoId: string;
  campanaId: string;
  varianteId: string;
}

/** Crea un evento con una campaña, como el alta de la consola, y lo deja publicado. Sin `numeros`: es del principal. */
async function eventoConCampana(crm: APIRequestContext, nombre: string): Promise<Alta> {
  const fecha = new Date(Date.now() + 20 * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Ana Torres' },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Lima', sede: 'Hotel Ficticio', direccion: 'Calle Bolívar 105' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const datos = (await alta.json()) as Alta;
  const publicar = await crm.put(`/api/admin/eventos/${datos.eventoId}`, { data: { nombre, publicado: true, inscripcionWhatsapp: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  return datos;
}

/** Las filas [número, nombre] de un `.xlsx`, leídas con `unzip` (los textos van en sharedStrings o en la propia celda). */
function filasDelXlsx(ruta: string): string[][] {
  const leer = (parte: string): string => execFileSync('unzip', ['-p', ruta, parte], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  const desescapar = (t: string): string =>
    t
      .replace(/&#x([0-9a-f]+);/gi, (_, h: string) => String.fromCodePoint(parseInt(h, 16)))
      .replace(/&#(\d+);/g, (_, d: string) => String.fromCodePoint(Number(d)))
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/&quot;/g, '"')
      .replace(/&apos;/g, "'")
      .replace(/&amp;/g, '&');
  const textos = [...leer('xl/sharedStrings.xml').matchAll(/<si>([\s\S]*?)<\/si>/g)].map((m) =>
    desescapar([...m[1].matchAll(/<t[^>]*>([\s\S]*?)<\/t>/g)].map((t) => t[1]).join('')),
  );
  return [...leer('xl/worksheets/sheet1.xml').matchAll(/<row\b[^>]*>([\s\S]*?)<\/row>/g)].map((fila) => {
    const celdas: Record<string, string> = {};
    for (const c of fila[1].matchAll(/<c\b([^>]*?)(?:\/>|>([\s\S]*?)<\/c>)/g)) {
      const columna = /r="([A-Z]+)\d+"/.exec(c[1])![1];
      const valor = /<v>([\s\S]*?)<\/v>/.exec(c[2] ?? '')?.[1];
      const inline = /<t[^>]*>([\s\S]*?)<\/t>/.exec(c[2] ?? '')?.[1];
      celdas[columna] = / t="s"/.test(c[1]) ? textos[Number(valor)] : desescapar(inline ?? valor ?? '');
    }
    return [celdas.A ?? '', celdas.B ?? ''];
  });
}

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

/** La página no se desplaza hacia los lados. */
async function sinDesplazamientoLateral(page: Page): Promise<void> {
  const { ancho, vista } = await page.evaluate(() => ({ ancho: document.documentElement.scrollWidth, vista: window.innerWidth }));
  expect(ancho, `scrollWidth ${ancho} > innerWidth ${vista}`).toBeLessThanOrEqual(vista);
}

/** Ningún texto de la pantalla parece un token (AC-12). */
async function sinTokens(page: Page): Promise<void> {
  const texto = await page.locator('body').innerText();
  expect(texto.match(PARECE_TOKEN)?.[0] ?? null, 'la pantalla muestra algo que parece un token').toBeNull();
}

/** Pulsa «Descargar» y devuelve la ruta del archivo que baja. */
async function descargar(page: Page, ruta: string): Promise<void> {
  const esperada = page.waitForEvent('download', { timeout: 30_000 });
  await page.getByRole('button', { name: 'Descargar', exact: true }).click();
  await (await esperada).saveAs(ruta);
}

const seccionNumeros = (page: Page): Locator => page.locator('section[aria-labelledby="t-numeros"]');
const tarjeta = (page: Page, nombre: string | RegExp): Locator =>
  seccionNumeros(page).getByRole('listitem').filter({ has: page.getByText(nombre, { exact: typeof nombre === 'string' }) }).first();

// Un solo estado compartido entre los dos tamaños de pantalla: el primero arma todo; el segundo lo revisa en el celular.
test.describe.configure({ mode: 'serial' });

const corrida = randomUUID().slice(0, 6);
const nombreKelin = 'Kelin Merma';
const ana = numeroNuevo(); // le escribe al número principal (Renaser)
const beto = numeroNuevo(); // le escribe al número de Kelin
let numeroKelinId = '';
let cuentaKelin = '';
const cuerposDelCrm: string[] = [];

test('1280 × 800: el equipo conecta, comprueba y edita el número de Kelin, lo asigna a un evento, filtra la Bandeja y exporta por número', async ({ page }, info) => {
  test.setTimeout(420_000);
  const bot = await request.newContext({ baseURL: variable('E2E_API_URL') });
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  await page.setViewportSize({ width: 1280, height: 800 });
  // Todo lo que el CRM le responde a la consola sobre los números (AC-12: jamás un token).
  page.on('response', async (r) => {
    if (r.url().includes('/api/admin/numeros-whatsapp')) {
      cuerposDelCrm.push(await r.text().catch(() => ''));
    }
  });
  try {
    // El worker del bot deja lista la credencial de la consola al arrancar: se espera a que el CRM ya pueda preguntarle.
    await expect
      .poll(async () => (await crm.get('/api/admin/numeros-whatsapp')).status(), { timeout: 90_000, message: 'el CRM no alcanza al bot' })
      .toBe(200);
    await entrarEnLaConsola(page);

    await test.step('Ajustes lista el número principal, con su nombre, número, propósito y estado', async () => {
      await page.goto('/ajustes');
      const lista = seccionNumeros(page).getByRole('list', { name: 'Números de WhatsApp' });
      await expect(lista.getByRole('listitem')).toHaveCount(1);
      const renaser = tarjeta(page, 'Renaser');
      await expect(renaser).toContainText('+51 928 439 930');
      await expect(renaser).toContainText('Activo');
      await expect(renaser).toContainText('Eventos');
      await expect(renaser).toContainText('Principal');
      await sinTokens(page);
      await captura(page, '01-ajustes-un-numero');
    });

    await test.step('«Conectar número» (registro integrado falso) da de alta el número, por conectar y en coexistencia', async () => {
      await seccionNumeros(page).getByRole('button', { name: 'Conectar número' }).click();
      await expect(seccionNumeros(page).getByText(/Se conectó .* Pulsa «Comprobar conexión»/)).toBeVisible();
      const nuevo = tarjeta(page, 'Número de ensayo');
      await expect(nuevo).toHaveCount(1);
      await expect(nuevo).toContainText('Por conectar');
      await expect(nuevo).toContainText('En coexistencia');
      await expect(nuevo).toContainText('+51 969 485 100');
      await expect(nuevo).toContainText('Todavía no ha recibido avisos');
      await expect(seccionNumeros(page).getByRole('listitem')).toHaveCount(2);
      // Dar de alta dos veces el mismo número no duplica nada: el bot es idempotente por phone_number_id.
      await seccionNumeros(page).getByRole('button', { name: 'Conectar número' }).click();
      await expect(seccionNumeros(page).getByRole('button', { name: 'Conectar número' })).toBeEnabled();
      await expect(seccionNumeros(page).getByRole('listitem')).toHaveCount(2);
      await captura(page, '02-numero-conectado');
    });

    await test.step('«Comprobar conexión» muestra cada punto; con el primer aviso de Meta queda activo', async () => {
      const nuevo = tarjeta(page, 'Número de ensayo');
      // Meta avisa por primera vez: llega el mensaje de una persona al número nuevo.
      const cuentaNueva = `9${WABA_FALSA}`;
      await escribirAlBot(bot, cuentaNueva, beto, 'Beto Perfil', 'Hola');
      await page.reload();
      await nuevo.getByRole('button', { name: 'Comprobar conexión' }).click();
      const puntos = seccionNumeros(page).getByRole('list', { name: 'Comprobación de Número de ensayo' });
      await expect(puntos.getByRole('listitem')).toHaveCount(7);
      for (const [punto, ok] of [
        ['Permiso de Meta (token)', 'true'],
        ['App suscrita a la cuenta', 'true'],
        ['Número conectado', 'true'],
        ['En coexistencia con el celular', 'true'],
        ['Calidad del número', 'true'],
        ['Plantillas aprobadas', 'false'],
        ['Último aviso recibido', 'true'],
      ] as const) {
        await expect(puntos.getByRole('listitem').filter({ hasText: punto }), punto).toHaveAttribute('data-ok', ok);
      }
      await expect(seccionNumeros(page).getByText('Todo listo: el número puede contestar.')).toBeVisible();
      await captura(page, '03-comprobar-conexion');
      await page.reload();
      await expect(tarjeta(page, 'Número de ensayo')).toContainText('Activo');
    });

    await test.step('editar: nombre «Kelin Merma», propósito Ventas (sin guía no deja) y su guía', async () => {
      const nuevo = tarjeta(page, 'Número de ensayo');
      await nuevo.getByRole('button', { name: 'Editar' }).click();
      await nuevo.getByLabel('Nombre', { exact: true }).fill(nombreKelin);
      await nuevo.getByLabel('Para qué se usa').selectOption('VENTAS');
      await nuevo.getByLabel(/^Guía del bot/).fill(''); // trae una guía sugerida
      await nuevo.getByRole('button', { name: 'Guardar' }).click();
      await expect(nuevo.getByRole('alert').filter({ hasText: 'Este propósito necesita su guía' })).toBeVisible();
      await nuevo.getByLabel(/^Bienvenida/).fill('¡Hola! Soy el asistente de Kelin Merma.');
      await nuevo.getByLabel(/^Guía del bot/).fill('Kelin Merma acompaña a quienes quieren ordenar sus finanzas personales con calma.');
      await captura(page, '04-editar-numero-marca');
      await nuevo.getByRole('button', { name: 'Guardar' }).click();
      await expect(seccionNumeros(page).getByText('Cambios guardados.')).toBeVisible();
      const kelin = tarjeta(page, nombreKelin);
      await expect(kelin).toContainText('Ventas');
      await expect(kelin).toContainText('Activo');
      await sinTokens(page);
      await captura(page, '05-ajustes-dos-numeros');
    });

    const numeros = (await (await crm.get('/api/admin/numeros-whatsapp')).json()) as { id: string; nombre: string; numeroVisible: string | null; proposito: string }[];
    cuentaKelin = `9${WABA_FALSA}`;
    numeroKelinId = numeros.find((n) => n.nombre === nombreKelin)!.id;
    expect(numeros.find((n) => n.id === numeroKelinId)).toMatchObject({ numeroVisible: NUMERO_KELIN, proposito: 'VENTAS' });

    const evento = await eventoConCampana(crm, `Retiro de Kelin e2e ${corrida}`);
    const delPrincipal = await eventoConCampana(crm, `Taller de Renaser e2e ${corrida}`);
    await test.step('el formulario del evento marca «Kelin Merma» como número que lo atiende', async () => {
      await page.goto(`/eventos/${evento.eventoId}`);
      const grupo = page.getByRole('group', { name: 'Números que lo atienden' });
      await expect(grupo.getByRole('checkbox')).toHaveCount(2);
      await expect(grupo.getByRole('checkbox', { name: /Renaser/ })).not.toBeChecked();
      await grupo.getByRole('checkbox', { name: /Kelin Merma/ }).check();
      await captura(page, '06-evento-numeros');
      await page.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect
        .poll(async () => ((await (await crm.get(`/api/admin/eventos/${evento.eventoId}`)).json()) as { numeros: { cuentaId: string }[] }).numeros.map((n) => n.cuentaId))
        .toEqual([numeroKelinId]);
    });

    await test.step('la lista de verificación y el botón de Instagram hacia WhatsApp llevan a wa.me/51969485100 con el código', async () => {
      // La vista previa de la landing necesita el guion static/landing/registro.js, que el JAR de ensayo no trae: el
      // número que monta la landing lo cubre NumerosWhatsAppIT. Aquí, los otros dos enlaces del evento.
      const campana = (await (await crm.get(`/api/admin/campanas/${evento.campanaId}`)).json()) as { codigo: string };
      const puente = (await (await crm.get('/api/admin/redes/automatizaciones/puente', { params: { campana: evento.campanaId } })).json()) as { enlace: string };
      expect(puente.enlace).toContain(`https://wa.me/${NUMERO_KELIN}?text=`);
      expect(decodeURIComponent(puente.enlace)).toContain(`(c:${campana.codigo})`);
      const delOtro = (await (await crm.get('/api/admin/redes/automatizaciones/puente', { params: { campana: delPrincipal.campanaId } })).json()) as { enlace: string };
      expect(delOtro.enlace).toContain(`https://wa.me/${NUMERO_RENASER}?text=`);
      const preparacion = (await (await crm.get(`/api/admin/campanas/${evento.campanaId}/preparacion`)).json()) as { piezas: { clave: string; estado: string }[] };
      expect(preparacion.piezas.find((p) => p.clave === 'enlace')?.estado).toBe('LISTO');
    });

    await test.step('Conversaciones: cada WhatsApp con sus chats y, en «Todos juntos», de cuál es cada uno', async () => {
      await escribirAlBot(bot, CUENTA_EXTERNA, ana, 'Ana Perfil', 'Hola');
      await page.goto('/conversaciones?pestana=bandeja&vista=todas');
      const filas = page.locator('.cv-filas .cv-fila');
      const deAna = filas.filter({ hasText: 'Ana Perfil' });
      const deBeto = filas.filter({ hasText: 'Beto Perfil' });
      await expect(deAna).toHaveCount(1, { timeout: 30_000 });
      await expect(deBeto).toHaveCount(1);
      await expect(deAna.locator('.de')).toHaveText('Te escribe a Renaser');
      await expect(deBeto.locator('.de')).toHaveText(`Te escribe a ${nombreKelin}`);
      const numeros = page.getByRole('navigation', { name: 'Tus WhatsApp' });
      await numeros.getByRole('button', { name: nombreKelin }).click();
      await expect(deBeto).toHaveCount(1);
      await expect(deAna).toHaveCount(0);
      await captura(page, '07-bandeja-filtrada-kelin');
      await numeros.getByRole('button', { name: /^Renaser/ }).click();
      await expect(deAna).toHaveCount(1);
      await expect(deBeto).toHaveCount(0);
      await numeros.getByRole('button', { name: 'Todos juntos' }).click();
      await expect(deAna).toHaveCount(1);
      await expect(deBeto).toHaveCount(1);
    });

    await test.step('Exportar a Excel por número: solo quienes le escribieron a ese número', async () => {
      await page.goto('/conversaciones');
      await abrirExportar(page);
      const panel = page.getByRole('region', { name: 'Exportar contactos a Excel' });
      await expect(panel).toBeVisible();
      const porNumero = panel.getByLabel('De qué número');
      await expect(porNumero).toBeVisible();
      await captura(page, '08-exportar-por-numero');
      await porNumero.selectOption({ label: `${nombreKelin} · +51 969 485 100` });
      const deKelin = info.outputPath('kelin.xlsx');
      await descargar(page, deKelin);
      const filasKelin = filasDelXlsx(deKelin).slice(1).map((f) => f[0]);
      expect(filasKelin).toContain(`+${beto}`);
      expect(filasKelin).not.toContain(`+${ana}`);
      await porNumero.selectOption({ label: 'Renaser · +51 928 439 930' });
      const deRenaser = info.outputPath('renaser.xlsx');
      await descargar(page, deRenaser);
      const filasRenaser = filasDelXlsx(deRenaser).slice(1).map((f) => f[0]);
      expect(filasRenaser).toContain(`+${ana}`);
      expect(filasRenaser).not.toContain(`+${beto}`);
      await porNumero.selectOption({ label: 'Todos los números' });
      const todos = info.outputPath('todos.xlsx');
      await descargar(page, todos);
      const filasTodos = filasDelXlsx(todos).slice(1).map((f) => f[0]);
      expect(filasTodos).toEqual(expect.arrayContaining([`+${ana}`, `+${beto}`]));
    });

    await test.step('el CRM nunca le entregó un token a la consola', async () => {
      expect(cuerposDelCrm.length, 'la consola no consultó los números').toBeGreaterThan(0);
      for (const cuerpo of cuerposDelCrm) {
        expect(cuerpo).not.toMatch(/"token[A-Za-z]*"\s*:/i);
        expect(cuerpo).not.toMatch(PARECE_TOKEN);
      }
    });
  } finally {
    await bot.dispose();
    await crm.dispose();
  }
});

test('390 × 844: Ajustes, el evento, la Bandeja y la exportación con dos números, sin desplazamiento lateral', async ({ page }) => {
  test.setTimeout(240_000);
  expect(numeroKelinId, 'depende del test anterior').not.toBe('');
  await page.setViewportSize({ width: 390, height: 844 });
  await entrarEnLaConsola(page);

  await test.step('Ajustes: cada número con su nombre, número, propósito y estado, y su comprobación', async () => {
    await page.goto('/ajustes');
    const kelin = tarjeta(page, nombreKelin);
    await expect(kelin).toContainText('+51 969 485 100');
    await expect(kelin).toContainText('Ventas');
    await expect(kelin).toContainText('Activo');
    await expect(kelin).toContainText('En coexistencia');
    const renaser = tarjeta(page, 'Renaser');
    await expect(renaser).toContainText('Principal');
    await expect(kelin.getByRole('button', { name: 'Comprobar conexión' })).toBeVisible();
    await kelin.getByRole('button', { name: 'Comprobar conexión' }).click();
    await expect(seccionNumeros(page).getByRole('list', { name: `Comprobación de ${nombreKelin}` })).toBeVisible();
    await sinDesplazamientoLateral(page);
    await sinTokens(page);
    await captura(page, '10-movil-ajustes');
    await kelin.getByRole('button', { name: 'Editar' }).click();
    await expect(kelin.getByLabel(/^Guía del bot/)).toBeVisible();
    await sinDesplazamientoLateral(page);
    await captura(page, '11-movil-ajustes-editar');
  });

  await test.step('el formulario del evento: «Números que lo atienden»', async () => {
    await page.goto('/eventos');
    await page.getByRole('link', { name: new RegExp(`Retiro de Kelin e2e ${corrida}`) }).first().click();
    const grupo = page.getByRole('group', { name: 'Números que lo atienden' });
    await expect(grupo.getByRole('checkbox', { name: /Kelin Merma/ })).toBeChecked();
    await sinDesplazamientoLateral(page);
    await captura(page, '12-movil-evento');
  });

  await test.step('Conversaciones: primero se elige el WhatsApp y dentro solo están sus chats', async () => {
    await page.goto('/conversaciones');
    const numeros = page.getByRole('navigation', { name: 'Tus WhatsApp' });
    await expect(numeros).toBeVisible();
    await sinDesplazamientoLateral(page);
    await numeros.getByRole('button', { name: nombreKelin }).click();
    await expect(page.getByRole('heading', { level: 1, name: nombreKelin })).toBeVisible();
    const filas = page.locator('.cv-filas .cv-fila');
    await expect(filas.filter({ hasText: 'Beto Perfil' })).toHaveCount(1, { timeout: 30_000 });
    await expect(filas.filter({ hasText: 'Ana Perfil' })).toHaveCount(0);
    await sinDesplazamientoLateral(page);
    await captura(page, '13-movil-bandeja');
  });

  await test.step('el panel de exportar ofrece «De qué número»', async () => {
    await page.goto('/conversaciones');
    await abrirExportar(page);
    const panel = page.getByRole('region', { name: 'Exportar contactos a Excel' });
    await expect(panel.getByLabel('De qué número')).toBeVisible();
    await expect(panel.getByRole('button', { name: 'Descargar', exact: true })).toBeVisible();
    await sinDesplazamientoLateral(page);
    await captura(page, '14-movil-exportar');
  });
});
