import { execFileSync } from 'node:child_process';
import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Propuestas con IA por marca (specs/032, T005), vistas desde la consola: consola -> CRM -> agent-service con el proveedor
// falso (AGENTES_AUTH=falso, sin red, no gasta nada). Se corre con e2e/playwright/correr-agentes.sh, que arranca la pila de
// pila-grupos.py y el agent-service; para correr solo este archivo:
//   E2E_SPECS=tests/agentes-propuestas.spec.ts flock <candado> e2e/playwright/correr-agentes.sh <carpeta>
//   1. Una marca con un evento y una inscripción (por la API del CRM).
//   2. «Generar reporte de la marca» deja la tarea en la cola y la pantalla se refresca sola: aparece el reporte y hasta
//      3 propuestas, cada una con su dato.
//   3. Se aprueba una con responsable y fecha límite (queda como tarea: no se ejecuta sola) y se marca hecha.
//   4. Se retrocede `hecha_en` 8 días en la base, se llama a POST /api/admin/agentes/propuestas/medir y la pantalla muestra
//      el resultado a 7 días. TODO(T006): el paso 4 necesita la tabla de propuestas de T006; mientras no exista (o no haya
//      `psql`) el test deja una anotación y termina tras el paso 3.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
// La base del CRM de la pila (las mismas variables que pila-grupos.py).
const DB_CRM =
  process.env.E2E_CRM_DB_URL ??
  `postgresql://conversation_crm:solo-desarrollo@127.0.0.1:${process.env.E2E_CRM_PUERTO_PG ?? '15435'}/${process.env.E2E_CRM_DB ?? 'renaser_conversation_crm'}`;
// TODO(T006): confirmar el nombre real de la tabla y la columna cuando exista la migración de la medición.
const TABLA_PROPUESTAS = process.env.E2E_TABLA_PROPUESTAS ?? 'crm.agente_mejora';

function iso(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

/** El lunes de la semana actual (lunes a domingo), como lo calcula la consola. */
function lunesDeEstaSemana(): string {
  const hoy = new Date();
  const d = new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate());
  d.setDate(d.getDate() - ((d.getDay() + 6) % 7));
  return iso(d);
}

async function crearMarcaConEventoEInscripcion(crm: APIRequestContext, sufijo: number): Promise<string> {
  const marca = await crm.post('/api/admin/marcas', { data: { nombre: `Marca propuestas ${sufijo}` } });
  expect(marca.status(), await marca.text()).toBe(201);
  const { id: marcaId } = (await marca.json()) as { id: string };

  const fecha = new Date(Date.now() + 6 * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre: `Taller de propuestas ${sufijo}`, quienDirige: 'Ana Torres', marcaId },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Lima', sede: 'Hotel Ficticio' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId } = (await alta.json()) as { eventoId: string };

  // Publicado, para que alguien pueda registrarse.
  const evento = (await (await crm.get(`/api/admin/eventos?marcaId=${marcaId}`)).json()) as { id: string; slug: string; nombre: string }[];
  const creado = evento.find((e) => e.id === eventoId)!;
  expect((await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre: creado.nombre, publicado: true } })).status()).toBe(200);
  const registro = await crm.post('/api/intake', {
    headers: { 'X-Request-Id': randomUUID() },
    data: {
      eventoSlug: creado.slug,
      nombre: 'Ana Quispe',
      telefono: `+5197${String(sufijo).padStart(6, '0')}1`,
      consentimiento: { aceptado: true, textoVersion: 'v1', textoAceptado: 'Acepto recibir mensajes por WhatsApp sobre este evento.', canalOrigen: 'LANDING' },
      origen: { utm_source: 'meta' },
    },
  });
  expect(registro.status(), await registro.text()).toBe(201);
  return marcaId;
}

/** Deja `hecha_en` 8 días atrás. Devuelve false si no se puede tocar la base (sin `psql` o sin la tabla). */
function retrocederHecha(propuestaId: string): boolean {
  try {
    execFileSync(
      'psql',
      [DB_CRM, '-v', 'ON_ERROR_STOP=1', '-c', "SET statement_timeout='30s'", '-c', `UPDATE ${TABLA_PROPUESTAS} SET hecha_en = hecha_en - interval '8 days' WHERE id = '${propuestaId}'`],
      { stdio: 'pipe' },
    );
    return true;
  } catch {
    return false;
  }
}

test('marca: reporte con propuestas, aprobar con responsable y fecha, marcar hecha y ver el resultado a 7 días', async ({ page }) => {
  test.setTimeout(240_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const marcaId = await crearMarcaConEventoEInscripcion(crm, randomInt(0, 1_000_000));
    await entrarEnLaConsola(page);
    await page.goto('/propuestas-ia');

    // El menú trae la entrada y la pantalla pide elegir una marca.
    await expect(page.locator('nav').first().getByRole('link', { name: 'Propuestas con IA', exact: true })).toBeVisible();
    await expect(page.getByText('Elige una marca para ver o generar su reporte y sus propuestas.')).toBeVisible();
    await page.getByLabel('Marca', { exact: true }).selectOption(marcaId);
    // La inscripción es de esta semana: se mira esta semana y no la pasada.
    await page.getByLabel('Semana', { exact: true }).selectOption(lunesDeEstaSemana());
    await expect(page.getByText('Todavía no hay propuestas para esta marca y semana')).toBeVisible();

    // La tarea corre en segundo plano: la pantalla se actualiza sola hasta que aparece el reporte con sus propuestas.
    await page.getByRole('button', { name: 'Generar reporte de la marca' }).click();
    await expect(page.getByText('Listo', { exact: true })).toBeVisible({ timeout: 90_000 });
    await expect(page.locator('[data-texto]')).toBeVisible();
    const tarjetas = page.locator('[data-propuesta]');
    await expect(tarjetas.first()).toBeVisible({ timeout: 30_000 });
    expect(await tarjetas.count()).toBeLessThanOrEqual(3);
    await expect(tarjetas.first().locator('[data-dato]')).toContainText(':');
    await page.screenshot({ path: `${CAPTURAS}/propuestas-lista.png`, fullPage: true });

    // Aprobar una (la primera que el Validador deja aprobar): responsable y fecha son obligatorios.
    const aprobable = tarjetas.filter({ has: page.getByRole('button', { name: 'Aprobar', exact: true }) }).first();
    await expect(aprobable).toBeVisible();
    const propuestaId = (await aprobable.getAttribute('data-propuesta'))!;
    await aprobable.getByRole('button', { name: 'Aprobar', exact: true }).click();
    await aprobable.getByRole('button', { name: 'Aprobar', exact: true }).click();
    await expect(aprobable.locator('[data-error-tarea]')).toBeVisible();
    await aprobable.getByLabel('Responsable').fill('Ana Torres');
    await aprobable.getByLabel('Fecha límite').fill(iso(new Date(Date.now() + 5 * 86_400_000)));
    await aprobable.getByRole('button', { name: 'Aprobar', exact: true }).click();
    const tarjeta = page.locator(`[data-propuesta="${propuestaId}"]`);
    await expect(tarjeta.locator('[data-tarea]')).toContainText('Ana Torres');
    await expect(tarjeta).toContainText('Aprobada: por hacer');

    // Marcar hecha: desde ahí corre la medición y la pantalla dice cuándo se mide.
    await tarjeta.getByRole('button', { name: 'Marcar hecha' }).click();
    await expect(tarjeta).toContainText('Hecha');
    await expect(tarjeta.locator('[data-plazo="7"]')).toContainText('Se mide el');
    await page.screenshot({ path: `${CAPTURAS}/propuestas-hecha.png`, fullPage: true });

    // Retroceder `hecha_en` 8 días y medir ahora (el CRM también lo hace solo cada día).
    if (!retrocederHecha(propuestaId)) {
      test.info().annotations.push({
        type: 'TODO',
        description: `No se pudo retroceder hecha_en en ${TABLA_PROPUESTAS} (sin psql o sin la tabla de T006): falta comprobar el resultado a 7 días.`,
      });
      return;
    }
    const medir = await crm.post('/api/admin/agentes/propuestas/medir');
    expect(medir.status(), await medir.text()).toBe(200);
    expect(((await medir.json()) as { medidos: number }).medidos).toBeGreaterThanOrEqual(1);

    await page.reload();
    await page.getByLabel('Marca', { exact: true }).selectOption(marcaId);
    await page.getByLabel('Semana', { exact: true }).selectOption(lunesDeEstaSemana());
    const medida = page.locator(`[data-propuesta="${propuestaId}"]`);
    await expect(medida.locator('[data-plazo="7"]')).toContainText(/Funcionó|No funcionó|Sin evidencia/);
    await expect(page.locator('[data-resumen]')).toBeVisible();
    await page.screenshot({ path: `${CAPTURAS}/propuestas-medida.png`, fullPage: true });
  } finally {
    await crm.dispose();
  }
});
