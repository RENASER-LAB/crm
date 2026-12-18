import { execFileSync } from 'node:child_process';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { test, expect, request } from '@playwright/test';
import { buscarEnLaBandeja, CUENTA_EXTERNA, entrarEnLaConsola, SECRETO_META } from './consola';

test('la consulta de la landing conserva el evento y ofrece los métodos en la bandeja', async ({ page }) => {
  test.setTimeout(90_000);
  const api = process.env.E2E_API_URL;
  if (!api || new URL(api).hostname !== '127.0.0.1') throw new Error('Solo para el bot local de ensayo');
  execFileSync('../../conversation-service/.venv/bin/python', ['sembrar-metodos.py']);
  const bot = await request.newContext({ baseURL: api });
  const numero = '519' + randomInt(10_000_000, 100_000_000);
  async function escribir(body: string) {
    const cuerpo = JSON.stringify({ object: 'whatsapp_business_account', entry: [{
      changes: [{ field: 'messages', value: {
        metadata: { phone_number_id: CUENTA_EXTERNA },
        contacts: [{ profile: { name: 'Prueba de pago' }, wa_id: numero }],
        messages: [{ id: 'wamid.' + randomUUID(), from: numero, timestamp: String(Math.floor(Date.now()/1000)), type: 'text', text: { body } }],
      } }],
    }] });
    const firma = createHmac('sha256', SECRETO_META).update(cuerpo).digest('hex');
    const respuesta = await bot.post('/webhooks/whatsapp', { data: cuerpo, headers: {
      'Content-Type': 'application/json', 'X-Hub-Signature-256': 'sha256=' + firma,
    } });
    expect(respuesta.status()).toBe(200);
  }
  try {
    await entrarEnLaConsola(page);
    await escribir('Hola, necesito ayuda con el pago de la masterclass del Alquimista del 19 y 20 de diciembre (S/ 29).');
    const filas = await buscarEnLaBandeja(page, numero);
    await filas.first().click();
    const respuestas = page.locator('app-burbuja-chat.saliente');
    await expect(respuestas.first()).toContainText('¿Cómo prefieres pagar los S/ 29?', { timeout: 30000 });
    await expect(respuestas.first().locator('.botones li')).toHaveText(['💳 Tarjeta', '📱 Yape', 'Tengo una duda']);
    await escribir('Hola más información por favor');
    await expect(respuestas.nth(1)).toContainText('¿Cómo prefieres pagar los S/ 29?', { timeout: 30000 });
    await expect(respuestas.nth(1).locator('.botones li')).toHaveText(['💳 Tarjeta', '📱 Yape', 'Tengo una duda']);
    await page.screenshot({ path: (process.env.E2E_CAPTURAS ?? 'capturas') + '/ayuda-pagos.png' });
  } finally {
    await bot.dispose();
  }
});
