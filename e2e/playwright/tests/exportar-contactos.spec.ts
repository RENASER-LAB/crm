import { execFileSync } from 'node:child_process';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext, type Page } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, entrarEnLaConsola } from './consola';

// Exportar a Excel a quienes le escribieron al bot (spec 024) por la consola, de punta a punta y en local:
//   1. dos personas le escriben al bot por el webhook firmado de Meta con su nombre de perfil: Ana entra por el
//      código de la campaña de un evento, Beto no; una tercera trae un perfil que empieza como fórmula;
//   2. en Conversaciones, «Exportar a Excel» abre el panel; «Todos los chats» baja el archivo con las tres, y un evento
//      baja solo a Ana; un evento sin nadie avisa y no baja nada;
//   3. a 390 × 844 el panel abierto no desborda a los lados.
// Necesita la pila de pila-grupos.py (CRM en perfil dev, bot con canal falso y la consola con ng serve); se corre con
// E2E_CRM_EXTRA=--renaser.campanas.bot=true E2E_SPECS=tests/exportar-contactos.spec.ts e2e/playwright/correr-grupos.sh
// <carpeta> (el CRM reconoce el código de la campaña solo con renaser.campanas.bot, como en producción). El `.xlsx` se abre con
// `unzip` (xl/worksheets/sheet1.xml y xl/sharedStrings.xml). Las capturas van a E2E_CAPTURAS (por defecto, ./capturas).

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const NOMBRE_ARCHIVO = /^contactos-bot-([a-z0-9-]+)-\d{4}-\d{2}-\d{2}\.xlsx$/;

/** Un número peruano nuevo en cada corrida. */
const numeroNuevo = (): string => `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;

/** Una persona escribe «Hola» al bot por el webhook firmado de Meta, con su nombre de perfil de WhatsApp. */
async function escribirAlBot(bot: APIRequestContext, numero: string, perfil: string, texto = 'Hola'): Promise<void> {
  const cuerpo = JSON.stringify({
    object: 'whatsapp_business_account',
    entry: [{ changes: [{ field: 'messages', value: {
      metadata: { phone_number_id: CUENTA_EXTERNA },
      contacts: [{ profile: { name: perfil }, wa_id: numero }],
      messages: [{ id: `wamid.e2e-exportar-${randomUUID()}`, from: numero, timestamp: String(Math.floor(Date.now() / 1000)), type: 'text', text: { body: texto } }],
    } }] }],
  });
  const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
  const r = await bot.post('/webhooks/whatsapp', {
    data: cuerpo,
    headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` },
  });
  expect(r.status(), await r.text()).toBe(200);
}

/** Crea un evento con una campaña (como el alta de la consola) y lo deja publicado. */
async function eventoConCampana(crm: APIRequestContext, nombre: string): Promise<{ eventoId: string; codigo: string }> {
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
  const { eventoId, campanaId } = (await alta.json()) as { eventoId: string; campanaId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true, inscripcionWhatsapp: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  const campana = (await (await crm.get(`/api/admin/campanas/${campanaId}`)).json()) as { codigo: string };
  return { eventoId, codigo: campana.codigo };
}

/** Las filas [número, nombre] de un `.xlsx`, leídas con `unzip` (los textos van en sharedStrings o en la propia celda). */
function filasDelXlsx(ruta: string): string[][] {
  const leer = (parte: string): string => execFileSync('unzip', ['-p', ruta, parte], { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  // El XML escapa lo que no es ASCII como &#xfa; y los símbolos como &lt;: se deshace todo, &amp; al final.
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

/** Pulsa «Descargar» y devuelve el archivo que baja (falla si no baja nada). */
async function descargar(page: Page, ruta: string): Promise<string> {
  const esperada = page.waitForEvent('download', { timeout: 30_000 });
  await page.getByRole('button', { name: 'Descargar', exact: true }).click();
  const descarga = await esperada;
  await descarga.saveAs(ruta);
  return descarga.suggestedFilename();
}

test('el equipo exporta a Excel a quienes le escribieron al bot, de todos los chats o de un evento', async ({ page }, info) => {
  test.setTimeout(300_000);
  const bot = await request.newContext({ baseURL: variable('E2E_API_URL') });
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const corrida = randomUUID().slice(0, 6);
  const nombreEvento = `Exportar contactos e2e ${corrida}`;
  const nombreVacio = `Exportar sin nadie e2e ${corrida}`;
  const ana = numeroNuevo();
  const beto = numeroNuevo();
  const formula = numeroNuevo();
  try {
    const evento = await eventoConCampana(crm, nombreEvento);
    const vacio = await eventoConCampana(crm, nombreVacio);

    await test.step('tres personas le escriben al bot con su nombre de perfil', async () => {
      // Con credencial de eventos «*» el CRM relee los eventos cada 30 s al atribuir (IntegracionCredenciales): un código
      // de un evento recién creado se rechaza (evento_no_autorizado) y esa atribución no se reintenta. Se espera a que venza.
      await new Promise((r) => setTimeout(r, 35_000));
      await escribirAlBot(bot, ana, 'Ana 🌸 Perfil', `Hola, quiero información (c:${evento.codigo})`);
      await escribirAlBot(bot, beto, 'Beto Perfil');
      await escribirAlBot(bot, formula, '=SUMA(1;2)');
      // El bot aplica la atribución al CRM en segundo plano: Ana aparece en el evento cuando termina.
      await expect
        .poll(async () => (await crm.get('/api/bandeja/contactos/excel', { params: { eventoId: evento.eventoId } })).status(), {
          timeout: 90_000,
          message: 'Ana no quedó atribuida al evento',
        })
        .toBe(200);
    });

    await entrarEnLaConsola(page);
    await page.goto('/conversaciones');
    const panel = page.getByRole('region', { name: 'Exportar contactos a Excel' });

    await test.step('el botón abre el panel con «Todos los chats» y los eventos', async () => {
      await expect(panel).toHaveCount(0);
      await page.getByRole('button', { name: 'Exportar a Excel' }).click();
      await expect(panel).toBeVisible();
      const opciones = panel.getByRole('combobox');
      await expect(opciones).toHaveValue('');
      await expect(opciones.locator('option').first()).toHaveText('Todos los chats');
      await expect(opciones.locator('option', { hasText: nombreEvento })).toHaveCount(1);
      await captura(page, '01-panel-exportar');
    });

    await test.step('«Todos los chats» baja a las tres personas, la fórmula con apóstrofo', async () => {
      const ruta = info.outputPath('todos.xlsx');
      const nombre = await descargar(page, ruta);
      expect(nombre).toMatch(NOMBRE_ARCHIVO);
      expect(NOMBRE_ARCHIVO.exec(nombre)![1]).toBe('todos');
      const filas = filasDelXlsx(ruta);
      expect(filas[0]).toEqual(['Número', 'Nombre']);
      const por = new Map(filas.slice(1));
      expect(por.get(`+${ana}`)).toBe('Ana 🌸 Perfil');
      expect(por.get(`+${beto}`)).toBe('Beto Perfil');
      expect(por.get(`+${formula}`)).toBe("'=SUMA(1;2)");
      expect(new Set(filas.slice(1).map((f) => f[0])).size, 'un número repetido').toBe(filas.length - 1);
    });

    await test.step('un evento baja solo a quien le escribió por ese evento', async () => {
      await panel.getByRole('combobox').selectOption({ label: nombreEvento });
      const ruta = info.outputPath('evento.xlsx');
      const nombre = await descargar(page, ruta);
      expect(nombre).toMatch(NOMBRE_ARCHIVO);
      expect(NOMBRE_ARCHIVO.exec(nombre)![1]).toBe(`exportar-contactos-e2e-${corrida}`);
      expect(filasDelXlsx(ruta)).toEqual([['Número', 'Nombre'], [`+${ana}`, 'Ana 🌸 Perfil']]);
    });

    await test.step('un evento sin nadie avisa y no baja nada', async () => {
      await panel.getByRole('combobox').selectOption({ label: nombreVacio });
      let bajadas = 0;
      page.on('download', () => bajadas++);
      await page.getByRole('button', { name: 'Descargar', exact: true }).click();
      await expect(panel.getByText('Nadie de este evento le ha escrito al bot todavía')).toBeVisible();
      await page.waitForTimeout(1_000);
      expect(bajadas, 'bajó un archivo para un evento sin nadie').toBe(0);
      await captura(page, '02-evento-sin-nadie');
    });

    await test.step('a 390 × 844 el panel abierto no se desplaza hacia los lados', async () => {
      await page.setViewportSize({ width: 390, height: 844 });
      await page.goto('/conversaciones');
      await page.getByRole('button', { name: 'Exportar a Excel' }).click();
      await expect(panel).toBeVisible();
      await expect(panel.getByRole('button', { name: 'Descargar', exact: true })).toBeVisible();
      const { ancho, vista } = await page.evaluate(() => ({ ancho: document.documentElement.scrollWidth, vista: window.innerWidth }));
      expect(ancho, `scrollWidth ${ancho} > innerWidth ${vista}`).toBeLessThanOrEqual(vista);
      await captura(page, '03-panel-390x844');
    });
  } finally {
    await bot.dispose();
    await crm.dispose();
  }
});
