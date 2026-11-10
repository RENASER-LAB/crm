import { expect, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// «Aprobar y publicar» sin landing ni flyer (fix/landing-opcional): una campaña que va solo por WhatsApp.
// Contra un CRM en perfil dev (canal y agente falsos) y la consola. No necesita el bot de Python.
// Capturas en E2E_CAPTURAS (por defecto test-results/capturas).
const CAPTURAS = process.env.E2E_CAPTURAS ?? 'test-results/capturas';

test('crear un evento sin IA y publicarlo sin landing ni flyer', async ({ page, request }) => {
  const nombre = `Evento solo WhatsApp ${Date.now()}`;
  const fecha = new Date(Date.now() + 12 * 24 * 3600 * 1000).toISOString().slice(0, 10);

  page.on('response', (r) => { if (r.status() >= 400) console.log('HTTP', r.status(), r.request().method(), r.url()); });
  await entrarEnLaConsola(page);
  await page.goto('/eventos');
  await page.getByRole('link', { name: 'Nuevo evento' }).click();
  await expect(page.getByRole('heading', { name: 'Nuevo evento' })).toBeVisible();

  await page.getByLabel('Nombre del evento').fill(nombre);
  await page.locator('#evento-quien-dirige').fill('Ana Torres');
  await page.locator('input[type=date]').first().fill(fecha);
  await page.locator('input[type=time]').nth(0).fill('18:00');
  await page.locator('input[type=time]').nth(1).fill('21:00');
  await page.locator('#campana-ciudad').fill('Arequipa');
  await page.locator('#campana-lugar').fill('Hotel Libertador');

  const ia = page.getByRole('checkbox', { name: /Preparar con IA/ });
  if (await ia.isChecked()) await ia.uncheck();
  await expect(ia).not.toBeChecked();
  await page.screenshot({ path: `${CAPTURAS}/1-nuevo-evento-sin-ia.png`, fullPage: true });
  await page.getByRole('button', { name: 'Crear', exact: true }).click();

  const lista = page.getByRole('region', { name: /Lista para publicar/ });
  await expect(lista).toBeVisible({ timeout: 30_000 });
  // La landing y el flyer salen como «Opcional», sin «Falta» ni «No salió».
  await expect(lista.locator('[data-opcional="true"]')).toHaveCount(2);
  await expect(lista.getByText('Opcional', { exact: true })).toHaveCount(2);
  await expect(lista.getByText('Sin flyer')).toBeVisible();
  await expect(lista.getByText(/Sin landing: la gente entrará por el enlace de WhatsApp/)).toBeVisible();
  await expect(lista.getByText(/^Faltan? \d/)).toHaveCount(0);
  await lista.scrollIntoViewIfNeeded();
  await page.screenshot({ path: `${CAPTURAS}/2-lista-con-opcionales.png`, fullPage: true });

  const aprobar = lista.getByRole('button', { name: 'Aprobar y publicar' });
  await expect(aprobar).toHaveAttribute('aria-disabled', 'false');
  await aprobar.click();
  await expect(lista.locator('.confirmar')).toContainText('Sin landing ni flyer');
  await page.screenshot({ path: `${CAPTURAS}/3-confirmacion.png`, fullPage: true });
  await lista.getByRole('button', { name: 'Sí, publicar ahora' }).click();
  await expect(lista.getByText(/Publicada\. El enlace de WhatsApp ya inscribe/)).toBeVisible({ timeout: 30_000 });
  await page.screenshot({ path: `${CAPTURAS}/4-publicada.png`, fullPage: true });

  // El evento queda Publicado en la consola y la API pública lo devuelve.
  await page.goto('/eventos');
  const tarjeta = page.locator('article, li, .card', { hasText: nombre }).filter({ hasText: 'Publicado' }).last();
  await expect(tarjeta).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/5-eventos-publicado.png`, fullPage: true });
  const respuesta = await request.get('/api/eventos');
  expect(respuesta.status()).toBe(200);
  const eventos = (await respuesta.json()) as { nombre: string }[];
  expect(eventos.map((e) => e.nombre)).toContain(nombre);
});
