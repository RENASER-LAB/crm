import { expect, request, test, type Page } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Análisis de videos y flyers publicados (spec 050), desde la consola real.
// Pila de correr-agentes.sh: CRM con Meta falso (12 meses de publicaciones), agent-service real con el proveedor falso. No sale nada a
// Meta ni a ChatGPT.
//   E2E_SPECS=tests/analisis-contenido.spec.ts \
//   E2E_CRM_EXTRA="--renaser.redes.analisis.habilitado=true --renaser.redes.analisis.cron=- --renaser.redes.analisis.intervalo=1s \
//     --renaser.redes.analisis.falso-falla-en=910000000000012" e2e/playwright/correr-agentes.sh <carpeta>
// Con el módulo apagado (AC-10): E2E_ANALISIS=apagado y sin E2E_CRM_EXTRA. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const APAGADO = process.env.E2E_ANALISIS === 'apagado';
const RAIZ = '/api/admin/redes/analisis';

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

const entrada = (page: Page) => page.getByRole('link', { name: 'Análisis de contenido' }).first();
const fila = (page: Page, cuenta: string) => page.getByRole('row').filter({ hasText: cuenta });

test('apagado: no hay entrada en el menú y la API no responde (AC-10)', async ({ page }) => {
  test.skip(!APAGADO, 'solo con E2E_ANALISIS=apagado');
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    expect(await (await crm.get(`${RAIZ}/estado`)).json()).toEqual({ habilitado: false });
    expect((await crm.get(`${RAIZ}?dias=365`)).status()).toBe(404);
    expect((await crm.post(`${RAIZ}/lecturas`)).status()).toBe(404);
    await entrarEnLaConsola(page);
    await expect(page.getByRole('link', { name: 'Redes sociales' }).first()).toBeVisible();
    await expect(entrada(page)).toHaveCount(0);
  } finally {
    await crm.dispose();
  }
});

test('análisis de contenido: primera lectura, tablero, detalle y explicación con IA', async ({ page }) => {
  test.skip(APAGADO, 'el módulo está apagado');
  test.setTimeout(300_000);
  await page.setViewportSize({ width: 1440, height: 900 });
  await entrarEnLaConsola(page);

  await test.step('se entra por el menú; sin lecturas, invita a «Actualizar ahora»', async () => {
    await entrada(page).click();
    await expect(page).toHaveURL(/\/analisis-contenido$/);
    await expect(page.getByText('Todavía no hay una lectura', { exact: true })).toBeVisible();
    await captura(page, 'analisis-01-sin-lecturas');
    await page.getByRole('button', { name: 'Actualizar ahora' }).click();
  });

  await test.step('el tablero cuenta las 40 publicaciones, separa las redes y avisa qué cuenta falló', async () => {
    await expect(fila(page, '@analisis.grande')).toContainText('40', { timeout: 60_000 }); // AC-01
    await expect(page.getByRole('heading', { name: 'Instagram' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Facebook' })).toBeVisible();
    await expect(fila(page, '@analisis.en.silencio')).toContainText('44 días'); // AC-06
    const aviso = page.getByRole('alert').filter({ hasText: 'No se pudo leer una cuenta' }); // AC-09
    await expect(aviso).toContainText('Página de análisis dos');
    const texto = await page.locator('main').innerText();
    expect(texto).not.toMatch(/NaN|undefined|null/);
    await captura(page, 'analisis-02-tablero');
  });

  await test.step('el detalle compara video con flyer y muestra mejores y peores', async () => {
    await page.getByRole('link', { name: '@analisis.grande' }).click();
    await expect(page.getByRole('heading', { name: '@analisis.grande', level: 1 })).toBeVisible();
    await expect(page.getByText(/Un video llega a/)).toBeVisible(); // AC-04
    await page.getByRole('button', { name: 'Flyers', exact: true }).click();
    const tabla = page.getByRole('region', { name: 'Mejores y peores flyers' });
    await expect(tabla.getByRole('row')).toHaveCount(7); // el encabezado, 3 y 3
    await expect(tabla.getByText(/veces/).first()).toBeVisible(); // AC-05
    await page.getByRole('button', { name: /Ver la lista completa \(26\)/ }).click();
    await expect(tabla.getByRole('row')).toHaveCount(27);
    expect(await page.locator('main').innerText()).not.toMatch(/NaN|undefined|null/);
    await captura(page, 'analisis-03-detalle');
  });

  await test.step('la IA explica los flyers y dice que vio las imágenes; pedirlo otra vez devuelve lo guardado', async () => {
    await page.getByRole('button', { name: 'Explicar por qué' }).click();
    await expect(page.getByText(/La IA vio el texto, las cifras y la imagen de 6 flyers/)).toBeVisible({ timeout: 90_000 });
    await expect(page.getByRole('heading', { name: 'Qué repetir' })).toBeVisible();
    await expect(page.locator('app-explicacion-ia')).not.toContainText(/\bP[1-6]\b|\d\.0\b/);
    await captura(page, 'analisis-04-explicacion');
    await page.reload();
    await page.getByRole('button', { name: 'Flyers', exact: true }).click();
    await expect(page.getByText(/La IA vio el texto, las cifras y la imagen de 6 flyers/)).toBeVisible({ timeout: 20_000 });
  });

  await test.step('con las portadas caídas, el análisis de videos sale igual y lo dice (AC-16)', async () => {
    await page.getByRole('button', { name: 'Videos', exact: true }).click();
    await page.getByRole('button', { name: 'Explicar por qué' }).click();
    await expect(page.getByText(/No pudo ver las imágenes/)).toBeVisible({ timeout: 90_000 });
    await captura(page, 'analisis-05-sin-imagenes');
  });

  await test.step('con 7 flyers no se puede pedir y dice por qué (AC-15)', async () => {
    await page.goto('/analisis-contenido');
    await page.getByRole('link', { name: '@analisis.siete.flyers' }).click();
    await page.getByRole('button', { name: 'Flyers', exact: true }).click();
    await expect(page.getByText('Hacen falta al menos 8 flyers con 3 días publicados y 100 personas alcanzadas; ahora hay 7.')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Explicar por qué' })).toBeDisabled();
  });

  await test.step('un número inventado por la IA no llega a la pantalla (AC-14)', async () => {
    await page.goto('/analisis-contenido');
    await page.getByRole('link', { name: 'Página de análisis uno' }).click();
    await page.getByRole('button', { name: 'Flyers', exact: true }).click();
    await page.getByRole('button', { name: 'Explicar por qué' }).click();
    await expect(page.getByRole('alert').filter({ hasText: 'No se pudo generar' })).toBeVisible({ timeout: 90_000 });
    await expect(page.getByText('7391642')).toHaveCount(0);
    await captura(page, 'analisis-06-bloqueada');
  });

  await test.step('en el celular la página no se desborda', async () => {
    await page.setViewportSize({ width: 390, height: 844 });
    for (const ruta of ['/analisis-contenido', '/analisis-contenido/instagram/30000000000000001']) {
      await page.goto(ruta);
      await expect(page.getByRole('table').first()).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBeLessThanOrEqual(1);
    }
    await captura(page, 'analisis-07-celular');
  });

  await test.step('«Redes sociales» sigue con sus pestañas (AC-13)', async () => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto('/redes');
    for (const t of ['Resumen', 'Contenido', 'Pipeline', 'Calendario', 'Generador', 'Automatizaciones']) {
      await expect(page.getByRole('tab', { name: t })).toBeVisible();
    }
    await expect(page.getByRole('tab', { name: 'Análisis' })).toHaveCount(0);
  });
});
