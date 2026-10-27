import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// «Cobro del CRM» (spec 018) de punta a punta en la consola, con el simulador (sin dinero real):
//   1. el equipo activa la cuenta de cobro en Ajustes → Cobros;
//   2. una campaña de pago cobra con el CRM (sin enlace): el evento se ve «De pago» y la campaña «cobro del CRM»;
//   3. alguien se inscribe y queda «Pago pendiente»; el equipo genera su código; paga con el simulador;
//   4. ya no está pendiente: queda confirmada con su entrada.
// Con la pila de pila-grupos.py (CRM dev contra 15435 con el simulador encendido, y ng serve).

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const SECRETO = 'renaser.pagos.secreto-simulador-e2e';

test('una campaña que cobra con el CRM: cuenta, código, pago con el simulador y entrada', async ({ page }) => {
  test.setTimeout(240_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    await entrarEnLaConsola(page);

    // 1. Ajustes → Cobros
    const alias = `Cuenta e2e ${randomInt(0, 1_000_000)}`;
    await page.goto('/ajustes');
    const cobros = page.locator('section', { has: page.getByRole('heading', { name: 'Cobros' }) });
    await cobros.getByLabel('Pasarela').selectOption('SIMULADOR');
    await cobros.getByLabel('Nombre de la cuenta').fill(alias);
    await cobros.getByLabel('Secreto con las credenciales').fill(SECRETO);
    await cobros.getByRole('button', { name: 'Activar esta cuenta' }).click();
    const fila = cobros.locator('tbody tr', { hasText: alias });
    await expect(fila).toBeVisible();
    await expect(fila.getByText('Activa')).toBeVisible();
    await cobros.screenshot({ path: `${CAPTURAS}/cobros-ajustes.png` });

    // 2. Campaña de pago con cobro del CRM, sin enlace
    const nombre = `Taller cobrado e2e ${randomInt(0, 1_000_000)}`;
    const fecha = new Date(Date.now() + 5 * 86_400_000).toISOString().slice(0, 10);
    const alta = await crm.post('/api/admin/altas', {
      headers: { 'Idempotency-Key': randomUUID() },
      data: {
        evento: { nombre, quienDirige: 'Ana Torres' },
        campana: {
          dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Arequipa', sede: 'Hotel Ficticio',
          acceso: 'PAGO', precio: 30, moneda: 'PEN', modoCobro: 'CRM',
        },
        prepararConIA: false,
      },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    const { eventoId } = (await alta.json()) as { eventoId: string };
    const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true } });
    expect(publicar.status(), await publicar.text()).toBe(200);
    const { slug } = (await (await crm.get(`/api/admin/eventos/${eventoId}`)).json()) as { slug: string };

    await page.goto(`/eventos/${eventoId}/campanas`);
    await expect(page.locator('.tipo-evento')).toHaveText('De pago');
    await expect(page.getByText(/cobro del CRM/).first()).toBeVisible();
    await page.screenshot({ path: `${CAPTURAS}/campana-cobro-crm.png`, fullPage: true });

    // 3. Inscripción, pago pendiente y código
    const telefono = `+519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;
    const intake = await crm.post('/api/intake', {
      data: {
        eventoSlug: slug, nombre: 'Rocío Cobrada', telefono, dias: [fecha], requierePago: true,
        consentimiento: {
          aceptado: true, textoVersion: 'e2e-v1', canalOrigen: 'LANDING',
          textoAceptado: 'Acepto recibir mensajes por WhatsApp sobre este evento.',
        },
      },
    });
    expect(intake.status(), await intake.text()).toBe(201);
    const { asistenteId } = (await intake.json()) as { asistenteId: string };

    await page.goto('/asistentes');
    await page.getByPlaceholder('Buscar por nombre o teléfono').fill(telefono);
    const persona = page.locator('tbody tr', { hasText: 'Rocío Cobrada' });
    await expect(persona.getByText('Pago pendiente')).toBeVisible();

    const orden = await crm.post('/api/admin/cobros/ordenes', { data: { asistenteId } });
    const instruccion = (await orden.json()) as { estado: string; codigo: string; texto: string };
    expect(instruccion.estado).toBe('LISTA');
    expect(instruccion.texto).toContain('S/ 30.00');

    // 4. Paga con el simulador: deja de estar pendiente y queda confirmada
    const pago = await crm.post(`/api/admin/simulador-pagos/${instruccion.codigo}/pagar`, { data: { medio: 'YAPE' } });
    expect(await pago.text()).toBe('PROCESADO');
    await page.reload();
    await page.getByPlaceholder('Buscar por nombre o teléfono').fill(telefono);
    await expect(persona.getByText('CONFIRMADO')).toBeVisible();
    await expect(persona.getByText('Pago pendiente')).toHaveCount(0);
    await page.screenshot({ path: `${CAPTURAS}/asistente-pagado.png`, fullPage: true });

    const historial = (await (await crm.get('/api/admin/cobros/ordenes', { params: { asistenteId } })).json()) as {
      estado: string; medio: string;
    }[];
    expect(historial[0].estado).toBe('PAGADA');
    expect(historial[0].medio).toBe('YAPE');
  } finally {
    await crm.dispose();
  }
});
