import { createHmac, randomInt } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, SIN_RESULTADOS, buscarEnLaBandeja, entrarEnLaConsola } from './consola';

// Postulantes de EX (spec 007) contra el trabajo del harness: API y worker con
// CONVERSATION_EX_MODE=fake y canal falso de Meta, cuenta renaser-demo (externa 111, en NUEVO), y la
// consola del CRM con la bandeja encendida (spec 011) en E2E_BASE_URL.
// La prueba hace de EX (espera firmada) y de Meta (mensaje entrante firmado) con los secretos de
// desarrollo, que son fixtures públicas del entorno local. Un número distinto en cada corrida.
function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const SECRETO_EX = 'solo-desarrollo-ex-entrada';

function firmaEx(ruta: string, cuerpo: string): Record<string, string> {
  const marca = String(Math.floor(Date.now() / 1000));
  const firma = createHmac('sha256', SECRETO_EX).update(`${marca}.${ruta}.${cuerpo}`, 'utf8').digest('hex');
  return { 'Content-Type': 'application/json', 'X-Renaser-Marca': marca, 'X-Renaser-Firma': firma };
}

function firmaMeta(cuerpo: string): Record<string, string> {
  const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
  return { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` };
}

test('un postulante vinculado no sale en la bandeja por defecto ni cuenta en las métricas', async ({ page }) => {
  const usuario = variable('E2E_USUARIO');
  const clave = variable('E2E_CLAVE');
  const api = await request.newContext({ baseURL: variable('E2E_API_URL') });
  try {
    const sesion = await api.post('/v1/sesion', { data: { login: usuario, password: clave } });
    expect(sesion.status(), await sesion.text()).toBe(200);
    const cuentas = (await (await api.get('/v1/cuentas')).json()) as { items: { account_id: string; cuenta_externa: string }[] };
    const cuenta = cuentas.items.find((item) => item.cuenta_externa === CUENTA_EXTERNA);
    expect(cuenta, `El operador no tiene la cuenta ${CUENTA_EXTERNA}`).toBeTruthy();
    const accountId = cuenta!.account_id;
    const metricas = async () => {
      const respuesta = await api.get('/v1/metricas', { params: { account_id: accountId } });
      expect(respuesta.status()).toBe(200);
      return (await respuesta.json()) as { conversations: number; executions_by_model: Record<string, number> };
    };
    const antes = await metricas();

    const numero = `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;
    const ahora = Date.now();
    const espera = JSON.stringify({
      telefono: `+${numero}`,
      postulacionRef: `e2e-${numero}-${ahora}`,
      caducaEn: new Date(ahora + 24 * 3600 * 1000).toISOString(),
      consentimiento: {
        tipo: 'WHATSAPP',
        version: '1.0',
        texto: 'Acepto que RENASER me escriba por WhatsApp sobre esta postulación.',
        aceptadoEn: new Date(ahora).toISOString(),
      },
    });
    const anunciada = await api.post('/v1/ex/esperas', { data: espera, headers: firmaEx('/v1/ex/esperas', espera) });
    expect(anunciada.status(), await anunciada.text()).toBe(204);

    const entrante = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [{
        changes: [{
          field: 'messages',
          value: {
            metadata: { phone_number_id: CUENTA_EXTERNA },
            messages: [{
              id: `wamid.e2e-postulante-${numero}-${ahora}`,
              from: numero,
              timestamp: String(Math.floor(ahora / 1000)),
              type: 'text',
              text: { body: 'Hola, escribo por mi postulación' },
            }],
          },
        }],
      }],
    });
    const recibido = await api.post('/webhooks/whatsapp', { data: entrante, headers: firmaMeta(entrante) });
    expect(recibido.status(), await recibido.text()).toBe(200);

    // El worker vincula el número con el EX simulado y marca la conversación.
    const postulantes = async () => {
      const respuesta = await api.get('/v1/conversaciones', { params: { account_id: accountId, postulantes: 'solo', search: numero } });
      return ((await respuesta.json()) as { items: { conversation_id: string; interlocutor: string }[] }).items;
    };
    await expect.poll(async () => (await postulantes()).map((item) => item.interlocutor), { timeout: 30_000 }).toContain(numero);
    const [conversacion] = await postulantes();
    await expect.poll(async () => {
      const respuesta = await api.get(`/v1/conversaciones/${conversacion!.conversation_id}/mensajes`);
      return ((await respuesta.json()) as { items: { content: { body?: string } }[] }).items.map((item) => item.content.body ?? '');
    }, { timeout: 15_000 }).toContainEqual(expect.stringContaining('¡Hola, Postulante de prueba! 👋 Ya estamos conectados.'));
    const porDefecto = await api.get('/v1/conversaciones', { params: { account_id: accountId, search: numero } });
    expect(((await porDefecto.json()) as { items: unknown[] }).items).toHaveLength(0);

    const despues = await metricas();
    expect(despues.conversations).toBeLessThanOrEqual(antes.conversations);
    expect(despues.executions_by_model['postulantes-v1']).toBeUndefined();

    // En la consola: no aparece por defecto y sí con «Postulantes».
    await entrarEnLaConsola(page);
    let filas = await buscarEnLaBandeja(page, numero);
    await expect(page.getByText(SIN_RESULTADOS)).toBeVisible();
    await expect(filas).toHaveCount(0);
    filas = await buscarEnLaBandeja(page, numero, true);
    await expect(filas).toHaveCount(1);
    await page.locator('.cv-chips .chip', { hasText: 'Todas' }).click();
    await expect(page.getByText(SIN_RESULTADOS)).toBeVisible();
    await expect(filas).toHaveCount(0);
  } finally {
    await api.dispose();
  }
});
