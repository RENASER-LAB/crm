import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Reportes con IA (specs/028), vistos desde la consola: un evento de pago y uno gratuito. El CRM corre en perfil dev
// (agentes habilitados, analista falso que arma el texto con las mismas cifras que recibe), contra la pila de
// pila-grupos.py, y la consola con ng serve. No gasta nada.
//   1. Evento de pago: «Generar reporte» deja la tarea en la cola, la pantalla se refresca sola y muestra el texto con
//      ingresos, el resultado del Validador, el proveedor y el costo.
//   2. Evento gratuito: el texto no habla de ingresos.
//   3. Pedirlo otra vez para la misma semana no crea otra tarea (sigue habiendo un solo reporte).

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

async function crearEvento(crm: APIRequestContext, nombre: string, pago: boolean): Promise<string> {
  const fecha = new Date(Date.now() + 4 * 86_400_000).toISOString().slice(0, 10);
  const campana: Record<string, unknown> = {
    dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Arequipa', sede: 'Hotel Ficticio',
  };
  if (pago) {
    Object.assign(campana, { acceso: 'PAGO', precio: 30, moneda: 'PEN', modoCobro: 'CRM' });
  }
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: { evento: { nombre, quienDirige: 'Ana Torres' }, campana, prepararConIA: false },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId } = (await alta.json()) as { eventoId: string };
  return eventoId;
}

async function generarYEsperar(page: import('@playwright/test').Page, eventoId: string) {
  // El evento de la barra superior es el que la pantalla toma al abrirse.
  await page.addInitScript((id) => localStorage.setItem('crm.eventoId', id), eventoId);
  await page.goto('/reportes-ia');
  // El selector muestra el evento elegido aunque la lista de eventos llegue después.
  await expect(page.getByLabel('Evento', { exact: true })).toHaveValue(eventoId);
  await page.getByRole('button', { name: 'Generar reporte' }).click();
  // Una tarea de IA corre en segundo plano: la pantalla se actualiza sola hasta que queda lista.
  await expect(page.getByText('Listo', { exact: true })).toBeVisible({ timeout: 90_000 });
}

test('evento de pago: el reporte aparece solo, habla de ingresos y muestra su validación y su costo', async ({ page }) => {
  test.setTimeout(180_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const nombre = `Taller de pago reporte e2e ${randomInt(0, 1_000_000)}`;
    const eventoId = await crearEvento(crm, nombre, true);
    await entrarEnLaConsola(page);
    await generarYEsperar(page, eventoId);

    await expect(page.locator('[data-texto]')).toContainText(/ingresos/i);
    await expect(page.locator('[data-validador]')).toContainText('Pasó el Validador');
    await expect(page.locator('[data-meta]')).toContainText('US$ 0.00');
    await page.screenshot({ path: `${CAPTURAS}/reporte-ia-pago.png`, fullPage: true });

    // Pedirlo otra vez no duplica la tarea.
    await page.getByRole('button', { name: 'Generar reporte' }).click();
    const lista = await crm.get('/api/admin/agentes/reportes', { params: { eventoId } });
    expect(lista.status()).toBe(200);
    expect(await lista.json()).toHaveLength(1);
  } finally {
    await crm.dispose();
  }
});

test('evento gratuito: el reporte no habla de ingresos', async ({ page }) => {
  test.setTimeout(180_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const nombre = `Taller gratuito reporte e2e ${randomInt(0, 1_000_000)}`;
    const eventoId = await crearEvento(crm, nombre, false);
    await entrarEnLaConsola(page);
    await generarYEsperar(page, eventoId);

    await expect(page.locator('[data-texto]')).toBeVisible();
    await expect(page.locator('[data-texto]')).not.toContainText(/ingreso/i);
    await expect(page.locator('[data-validador]')).toContainText('Pasó el Validador');
    await page.screenshot({ path: `${CAPTURAS}/reporte-ia-gratis.png`, fullPage: true });
  } finally {
    await crm.dispose();
  }
});
