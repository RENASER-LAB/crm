import { execFileSync } from 'node:child_process';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { test, expect, request } from '@playwright/test';
import { buscarEnLaBandeja, CUENTA_EXTERNA, entrarEnLaConsola, SECRETO_META } from './consola';

test('la consulta de la landing conserva el evento y ofrece los métodos en la bandeja', async ({ page }) => {
  test.setTimeout(240_000);
  const api = process.env.E2E_API_URL;
  if (!api || new URL(api).hostname !== '127.0.0.1') throw new Error('Solo para el bot local de ensayo');
  const urlCRM = process.env.E2E_CRM_URL;
  if (!urlCRM || new URL(urlCRM).hostname !== '127.0.0.1') throw new Error('Solo para el CRM local');
  const crm = await request.newContext({ baseURL: urlCRM });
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
    const nombre = 'Masterclass del Alquimista';
    const ahora = new Date();
    const anio = ahora.getUTCFullYear() + (ahora >= new Date(Date.UTC(ahora.getUTCFullYear(), 11, 19)) ? 1 : 0);
    const dias = [19, 20].map(d => ({ fecha: anio + '-12-' + d, inicio: '19:00', fin: '21:00' }));
    const headers = () => ({ 'Idempotency-Key': randomUUID() });
    const alta = await crm.post('/api/admin/altas', {
      headers: headers(),
      data: {
        evento: { nombre, quienDirige: 'Ana Torres' },
        campana: {
          dias, ciudad: 'Lima', sede: 'Prueba', direccion: 'Calle Prueba 123',
          acceso: 'PAGO', precio: 29, enlacePago: 'https://pay.hotmart.com/ejemplo',
        },
        prepararConIA: false,
      },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    const { eventoId, campanaId } = await alta.json();
    const publicar = await crm.put('/api/admin/eventos/' + eventoId, { data: { nombre, publicado: true } });
    expect(publicar.status(), await publicar.text()).toBe(200);
    const ruta = '/api/admin/campanas/' + campanaId + '/recorrido';
    const plantilla = await crm.post(ruta + '/plantilla', { headers: headers(), data: { tipo: 'PAGADO' } });
    expect(plantilla.status(), await plantilla.text()).toBe(201);
    const { borrador: definicion, borradorRevision } = await plantilla.json();
    const paso = (id: string) => definicion.pasos.find((p: {id: string}) => p.id === id);
    const ir = (id: string, texto: string, paso: string) => ({ id, texto, accion: { tipo: 'IR_A_PASO', paso } });
    paso('bienvenida').opciones[1] = ir('o2', 'Quiero pagar', 'metodos');
    definicion.pasos.push({
      id: 'metodos', titulo: 'Medios de pago', estado: 'CONDICIONES', presentacion: 'BOTONES',
      mensaje: { texto: '¿Cómo prefieres pagar los {{precio}}?' },
      opciones: [
        ir('o1', '💳 Tarjeta', 'pagar'), ir('o2', '📱 Yape', 'yape'),
        { id: 'o3', texto: 'Tengo una duda', accion: { tipo: 'DERIVAR' } },
      ],
    }, {
      id: 'yape', titulo: 'Yape', estado: 'CHECKOUT', presentacion: 'BOTONES',
      mensaje: { texto: 'Instrucciones de ensayo de Yape.' },
      opciones: [{ id: 'o1', texto: 'Tengo una duda', accion: { tipo: 'DERIVAR' } }],
    });
    const guardar = await crm.put(ruta + '/borrador', { headers: headers(), data: { definicion, borradorRevision } });
    expect(guardar.status(), await guardar.text()).toBe(200);
    const resultado = await crm.post(ruta + '/publicaciones', { headers: headers(), data: { motivo: 'Ensayo de métodos' } });
    expect(resultado.status(), await resultado.text()).toBe(201);
    execFileSync('../../conversation-service/.venv/bin/python', ['esperar-metodos.py', campanaId]);
    await entrarEnLaConsola(page);
    await escribir('Hola, necesito ayuda con el pago de la masterclass del Alquimista del 19 y 20 de diciembre (S/ 29).');
    const filas = await buscarEnLaBandeja(page, numero);
    await filas.first().click();
    const respuestas = page.locator('app-burbuja-chat.saliente');
    await expect(respuestas.first()).toContainText('¿Cómo prefieres pagar los S/ 29?', { timeout: 30000 });
    await expect(respuestas.first().locator('.botones li')).toHaveText(['💳 Tarjeta', '📱 Yape', 'Tengo una duda']);
    await escribir('Hola más información por favor');
    await expect(respuestas.nth(1)).toContainText('¿Cómo prefieres pagar los S/ 29?', { timeout: 30000 });
    await expect(respuestas.nth(1)).toContainText(nombre);
    await expect(respuestas.nth(1)).toContainText('19 y 20 de diciembre');
    await expect(respuestas.nth(1)).toContainText('19:00');
    await expect(respuestas.nth(1).locator('.botones li')).toHaveText(['💳 Tarjeta', '📱 Yape', 'Tengo una duda']);
    await page.screenshot({ path: (process.env.E2E_CAPTURAS ?? 'capturas') + '/ayuda-pagos.png' });
    await escribir('Con Yape, pero ¿a qué hora empieza?');
    await expect(respuestas.nth(2)).toContainText('19:00', { timeout: 30000 });
    await expect(respuestas.nth(2)).toContainText('Instrucciones de ensayo de Yape.');
    await expect(respuestas.nth(2)).not.toContainText('Próximos eventos');
    await escribir('Ya pagué');
    await expect(respuestas.nth(3)).toContainText('Estamos confirmando tu pago', { timeout: 30000 });
    await expect(respuestas.nth(3)).toContainText('Una persona del equipo');
    await expect(respuestas.nth(3).locator('.botones li')).toHaveCount(0);
    await page.screenshot({ path: (process.env.E2E_CAPTURAS ?? 'capturas') + '/pago-manual.png' });
  } finally {
    await bot.dispose();
    await crm.dispose();
  }
});
