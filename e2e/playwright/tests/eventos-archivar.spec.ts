import { randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext, type Page } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Archivar, restaurar y eliminar eventos desde la consola (spec 030), de punta a punta con el CRM y la consola reales:
//   1. archivar: «Peligro» al final de la ficha → el evento sale de la lista de activos, aparece en «Archivados» y se
//      restaura con su botón; mientras está archivado, el CRM rechaza editarlo y el registro público lo cierra;
//   2. eliminar un evento limpio: se confirma escribiendo su nombre y desaparece del CRM;
//   3. eliminar uno con inscritos: el CRM responde 409, la consola enseña el motivo y ofrece archivarlo, y no se borra nada.
// Necesita la pila de pila-grupos.py; se corre con
//   E2E_SPECS=tests/eventos-archivar.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Las capturas van a E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

test.describe.configure({ mode: 'serial' });

let crm: APIRequestContext;

test.beforeAll(async () => {
  crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
});

test.afterAll(async () => {
  await crm.dispose();
});

interface Evento {
  id: string;
  slug: string;
  nombre: string;
}

/** Un evento con una campaña, como el alta de la consola, ya publicado. `dePago` pone un precio a su campaña. */
async function crearEvento(nombre: string, dePago: boolean): Promise<Evento> {
  const fecha = new Date(Date.now() + 25 * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Ana Torres' },
      campana: {
        dias: [{ fecha, inicio: '18:00', fin: '21:00' }],
        ciudad: 'Lima',
        sede: 'Hotel Ficticio',
        direccion: 'Calle Bolívar 105',
        ...(dePago ? { acceso: 'PAGO', precio: 150, enlacePago: 'https://pay.hotmart.com/abc' } : {}),
      },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId } = (await alta.json()) as { eventoId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  const ficha = (await publicar.json()) as { slug: string };
  return { id: eventoId, slug: ficha.slug, nombre };
}

/** Una persona se inscribe por el registro público (intake). */
async function inscribir(slug: string, telefono: string) {
  return crm.post('/api/intake', {
    data: {
      eventoSlug: slug,
      nombre: 'Ana Quispe',
      telefono,
      consentimiento: {
        aceptado: true,
        textoVersion: 'v1',
        textoAceptado: 'Acepto recibir mensajes por WhatsApp sobre este evento.',
        canalOrigen: 'LANDING',
      },
    },
  });
}

const sufijo = (): string => randomUUID().slice(0, 6);
const telefonoNuevo = (): string => `+519${String(Math.floor(Math.random() * 100_000_000)).padStart(8, '0')}`;

async function irAlEvento(page: Page, e: Evento): Promise<void> {
  await page.goto(`/eventos/${e.id}`);
  await expect(page.getByLabel('Nombre del evento')).toHaveValue(e.nombre);
}

test('archivar un evento lo saca de la lista, se ve en Archivados y se restaura', async ({ page }) => {
  const e = await crearEvento(`Taller para archivar ${sufijo()}`, false);
  expect((await inscribir(e.slug, telefonoNuevo())).status()).toBe(201);
  await entrarEnLaConsola(page);
  await irAlEvento(page, e);

  // Diálogo real: se cancela con Escape sin archivar, el foco vuelve al botón y se abre de nuevo.
  const archivar = page.getByRole('button', { name: 'Archivar evento' });
  await archivar.scrollIntoViewIfNeeded();
  await archivar.click();
  const dialogo = page.getByRole('dialog', { name: '¿Archivar este evento?' });
  await expect(dialogo).toBeVisible();
  await expect(dialogo.getByRole('button', { name: 'Cancelar' })).toBeFocused();
  await page.screenshot({ path: `${CAPTURAS}/archivar-1-dialogo.png` });
  await page.keyboard.press('Escape');
  await expect(dialogo).toBeHidden();
  await expect(archivar).toBeFocused();

  await archivar.click();
  await page.getByRole('button', { name: 'Archivar', exact: true }).click();
  await expect(page.getByText('Evento archivado. Se puede restaurar desde «Peligro».')).toBeVisible();
  await expect(page.getByText('Está archivado: restáuralo para editarlo (más abajo, en «Peligro»).')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Guardar', exact: true }).first()).toBeDisabled();
  await page.screenshot({ path: `${CAPTURAS}/archivar-2-archivado.png`, fullPage: true });

  // El CRM ya no lo deja editar ni inscribir, pero conserva a la persona inscrita.
  const edicion = await crm.put(`/api/admin/eventos/${e.id}`, { data: { nombre: 'Otro nombre' } });
  expect(edicion.status()).toBe(409);
  expect(((await edicion.json()) as { detail: string }).detail).toBe('Está archivado: restáuralo para editarlo');
  const nueva = await inscribir(e.slug, telefonoNuevo());
  expect(nueva.status()).toBe(422);
  expect(((await nueva.json()) as { code: string }).code).toBe('REGISTRO_CERRADO');
  const publico = (await (await crm.get('/api/eventos')).json()) as { slug: string }[];
  expect(publico.map((p) => p.slug)).not.toContain(e.slug);

  // La lista: no está entre los activos, sí entre los archivados.
  await page.goto('/eventos');
  await expect(page.getByRole('button', { name: 'Activos' })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.locator('li.evento', { hasText: e.nombre })).toHaveCount(0);
  await page.getByRole('button', { name: 'Archivados' }).click();
  const tarjeta = page.locator('li.evento', { hasText: e.nombre });
  await expect(tarjeta).toBeVisible();
  await expect(tarjeta.getByText('Archivado', { exact: true })).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/archivar-3-lista-archivados.png` });

  await tarjeta.getByRole('button', { name: `Restaurar ${e.nombre}` }).click();
  await expect(tarjeta).toHaveCount(0);
  await page.getByRole('button', { name: 'Activos' }).click();
  await expect(page.locator('li.evento', { hasText: e.nombre })).toBeVisible();

  // Restaurado: se edita y admite inscripciones otra vez.
  const edicionOk = await crm.put(`/api/admin/eventos/${e.id}`, { data: { nombre: e.nombre } });
  expect(edicionOk.status(), await edicionOk.text()).toBe(200);
  expect((await inscribir(e.slug, telefonoNuevo())).status()).toBe(201);
});

test('eliminar un evento limpio pide escribir su nombre y lo borra', async ({ page }) => {
  const e = await crearEvento(`Taller para eliminar ${sufijo()}`, false);
  await entrarEnLaConsola(page);
  await irAlEvento(page, e);

  const eliminar = page.getByRole('button', { name: 'Eliminar evento' });
  await eliminar.scrollIntoViewIfNeeded();
  await eliminar.click();
  const dialogo = page.getByRole('dialog', { name: '¿Eliminar este evento?' });
  const confirmar = dialogo.getByRole('button', { name: 'Eliminar', exact: true });
  await expect(confirmar).toBeDisabled();
  await dialogo.getByLabel('Para confirmar, escribe el nombre del evento').fill('otro nombre');
  await expect(confirmar).toBeDisabled();
  await dialogo.getByLabel('Para confirmar, escribe el nombre del evento').fill(e.nombre);
  await expect(confirmar).toBeEnabled();
  await page.screenshot({ path: `${CAPTURAS}/eliminar-1-dialogo.png` });
  await confirmar.click();

  await expect(page).toHaveURL(/\/eventos$/);
  await expect(page.locator('li.evento', { hasText: e.nombre })).toHaveCount(0);
  expect((await crm.get(`/api/admin/eventos/${e.id}`)).status()).toBe(404);
});

test('eliminar un evento con inscritos muestra el motivo, ofrece archivarlo y no borra nada', async ({ page }) => {
  const e = await crearEvento(`Taller con inscritos ${sufijo()}`, true);
  expect((await inscribir(e.slug, telefonoNuevo())).status()).toBe(201);
  await entrarEnLaConsola(page);
  await irAlEvento(page, e);

  const eliminar = page.getByRole('button', { name: 'Eliminar evento' });
  await eliminar.scrollIntoViewIfNeeded();
  await eliminar.click();
  const dialogo = page.getByRole('dialog', { name: '¿Eliminar este evento?' });
  await dialogo.getByLabel('Para confirmar, escribe el nombre del evento').fill(e.nombre);
  await dialogo.getByRole('button', { name: 'Eliminar', exact: true }).click();

  await expect(dialogo.getByRole('alert')).toContainText('Tiene 1 inscrito');
  await expect(dialogo.getByRole('alert')).toContainText('archívalo en vez de eliminarlo');
  await page.screenshot({ path: `${CAPTURAS}/eliminar-2-motivo.png` });
  expect((await crm.get(`/api/admin/eventos/${e.id}`)).status()).toBe(200);

  // Se ofrece archivarlo en su lugar.
  await dialogo.getByRole('button', { name: 'Archivar en su lugar' }).click();
  await expect(page.getByText('Evento archivado. Se puede restaurar desde «Peligro».')).toBeVisible();
  const ficha = (await (await crm.get(`/api/admin/eventos/${e.id}`)).json()) as { archivado: boolean };
  expect(ficha.archivado).toBe(true);
});
