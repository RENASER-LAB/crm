import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// «Recordar a quien no confirmó» (V44) desde la consola: un evento nuevo nace encendido, el equipo lo apaga en
// el editor y queda guardado. Con la pila de pila-grupos.py (CRM en perfil dev contra 15435 y ng serve).

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

test('un evento nuevo recuerda a quien no confirmó y el equipo lo puede apagar', async ({ page }) => {
  test.setTimeout(180_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const nombre = `Taller recordatorios e2e ${randomInt(0, 1_000_000)}`;
    const fecha = new Date(Date.now() + 5 * 86_400_000).toISOString().slice(0, 10);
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
    const leer = async () =>
      ((await (await crm.get(`/api/admin/eventos/${eventoId}`)).json()) as { mensajeria: { recordarSinConfirmar: boolean } })
        .mensajeria.recordarSinConfirmar;
    expect(await leer()).toBe(true);

    await entrarEnLaConsola(page);
    await page.goto(`/eventos/${eventoId}`);
    const fila = page.locator('li.fila-valor', { hasText: 'Recordar a quien no confirmó' });
    const interruptor = fila.getByRole('switch');
    await expect(interruptor).toBeChecked();
    await expect(fila).toContainText('WhatsApp puede limitar');
    await page.screenshot({ path: `${CAPTURAS}/recordatorios-encendido.png`, fullPage: true });

    await interruptor.uncheck();
    // Un evento creado por la API sin `numeros` es del principal, pero el editor exige elegir al menos uno (spec 025).
    const numero = page.locator('section[aria-labelledby="t-numeros"]').getByRole('checkbox').first();
    if ((await numero.count()) > 0 && !(await numero.isChecked())) await numero.check();
    await page.getByRole('button', { name: 'Guardar', exact: true }).click();
    await expect.poll(leer).toBe(false);

    await page.reload();
    await expect(page.locator('li.fila-valor', { hasText: 'Recordar a quien no confirmó' }).getByRole('switch')).not.toBeChecked();
    await page.screenshot({ path: `${CAPTURAS}/recordatorios-apagado.png`, fullPage: true });
  } finally {
    await crm.dispose();
  }
});
