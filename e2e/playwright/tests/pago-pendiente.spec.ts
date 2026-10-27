import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Sin pago no hay entrada (specs/018, R0), visto desde la consola:
//   1. alguien se inscribe en la landing de un evento de pago (requierePago) y no paga: queda guardado como
//      interesado, sin entrada, y la lista de asistentes lo marca «Pago pendiente»;
//   2. alguien se inscribe en el mismo evento sin que se le pida pago: no lleva esa marca.
// Necesita la pila de pila-grupos.py (CRM en perfil dev contra 15435 y la consola con ng serve). Sin gastar nada.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

function telefono(): string {
  return `+519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;
}

async function eventoPublicado(crm: APIRequestContext, nombre: string) {
  const fecha = new Date(Date.now() + 4 * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Ana Torres' },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Arequipa', sede: 'Hotel Ficticio' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId } = (await alta.json()) as { eventoId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  const evento = (await (await crm.get(`/api/admin/eventos/${eventoId}`)).json()) as { slug: string };
  return { slug: evento.slug, fecha };
}

async function inscribir(crm: APIRequestContext, slug: string, fecha: string, nombre: string, numero: string,
                         requierePago: boolean) {
  const r = await crm.post('/api/intake', {
    data: {
      eventoSlug: slug, nombre, telefono: numero, dias: [fecha], requierePago,
      consentimiento: {
        aceptado: true, textoVersion: 'e2e-v1', canalOrigen: 'LANDING',
        textoAceptado: 'Acepto recibir mensajes por WhatsApp sobre este evento.',
      },
    },
  });
  expect(r.status(), await r.text()).toBe(201);
  return (await r.json()) as { asistenteId: string; tickets: unknown[] };
}

test('quien no pagó queda guardado como interesado y la consola lo marca «Pago pendiente»', async ({ page }) => {
  test.setTimeout(180_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const { slug, fecha } = await eventoPublicado(crm, `Taller de pago e2e ${randomInt(0, 1_000_000)}`);
    const pia = telefono();
    const luis = telefono();
    const sinPago = await inscribir(crm, slug, fecha, 'Pía Pendiente', pia, true);
    const gratis = await inscribir(crm, slug, fecha, 'Luis Gratis', luis, false);
    expect(sinPago.tickets).toHaveLength(0);
    expect(gratis.tickets).toHaveLength(1);

    await entrarEnLaConsola(page);
    await page.goto('/asistentes');
    const buscar = page.getByPlaceholder('Buscar por nombre o teléfono');

    await buscar.fill(pia);
    const filaPia = page.locator('tbody tr', { hasText: 'Pía Pendiente' });
    await expect(filaPia).toBeVisible();
    await expect(filaPia.getByText('Pago pendiente')).toBeVisible();
    await expect(filaPia.getByText('REGISTRADO')).toBeVisible();
    await page.screenshot({ path: `${CAPTURAS}/pago-pendiente-lista.png`, fullPage: true });

    await buscar.fill(luis);
    const filaLuis = page.locator('tbody tr', { hasText: 'Luis Gratis' });
    await expect(filaLuis).toBeVisible();
    await expect(filaLuis.getByText('Pago pendiente')).toHaveCount(0);
    await page.screenshot({ path: `${CAPTURAS}/pago-pendiente-gratis.png`, fullPage: true });
  } finally {
    await crm.dispose();
  }
});
