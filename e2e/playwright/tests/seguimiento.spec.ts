import { execFileSync } from 'node:child_process';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, entrarEnLaConsola } from './consola';

// Calificación y Seguimiento de interesados (specs/031, T010), vistos desde la consola: consola -> CRM (analista falso) -> bot
// real por HTTP (canal falso). Necesita la pila de pila-grupos.py con E2E_SEGUIMIENTO=1, que enciende el seguimiento del CRM
// (diario de calificación cada 2 s con su candado de 30 s), el envío por el bot al número 111 y el calendario abierto:
//   E2E_SEGUIMIENTO=1 E2E_SPECS=tests/seguimiento.spec.ts flock <candado> e2e/playwright/correr-grupos.sh <carpeta>
//   1. Una marca con un evento gratuito y tres interesados que recibieron el mensaje único hace 4 días y escribieron al bot
//      (sembrados en la base del CRM: la landing y el programador de interesados los cubre `probar_integracion_crm.py seguimiento`).
//   2. La bandeja por marca: los tres casos, del mayor puntaje al menor, con su desglose.
//   3. «Analizar»: la pantalla se refresca sola; Ana y Beto quedan con borrador y etiquetas con su frase; Carla («no me
//      escriban») queda bloqueada y sin botón de enviar.
//   4. Tomar el caso de Ana, editar el borrador y «Aprobar y enviar»: el texto editado sale por el bot, una sola vez.
//   5. Recalcular a Beto con un comentario: queda en cola, vuelve a leerse y el caso no se duplica.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const DB_CRM =
  process.env.E2E_CRM_DB_URL ??
  `postgresql://conversation_crm:solo-desarrollo@127.0.0.1:${process.env.E2E_CRM_PUERTO_PG ?? '15435'}/${process.env.E2E_CRM_DB ?? 'renaser_conversation_crm'}`;
const CONTENEDOR_PG = process.env.E2E_CRM_CONTENEDOR_PG ?? 'renaser-ensayo-crm-postgres-1';
const TEXTO_CASILLA = 'Acepto recibir mensajes por WhatsApp sobre este evento.';

/** Una sentencia en la base del CRM de la pila: con `psql` si está instalado; si no, con el del contenedor de ensayo. */
function sql(sentencia: string): void {
  const encabezado = "SET statement_timeout='30s'";
  try {
    execFileSync('psql', [DB_CRM, '-v', 'ON_ERROR_STOP=1', '-c', encabezado, '-c', sentencia], { stdio: 'pipe' });
  } catch (e) {
    if ((e as NodeJS.ErrnoException).code !== 'ENOENT') throw e;
    const url = new URL(DB_CRM);
    execFileSync(
      'docker',
      ['exec', '-i', CONTENEDOR_PG, 'psql', '-U', url.username, '-d', url.pathname.slice(1), '-v', 'ON_ERROR_STOP=1', '-c', encabezado, '-c', sentencia],
      { stdio: 'pipe' },
    );
  }
}

async function marcaConEvento(crm: APIRequestContext, sufijo: number): Promise<{ marcaId: string; eventoId: string; nombreEvento: string }> {
  const marca = await crm.post('/api/admin/marcas', { data: { nombre: `Marca seguimiento ${sufijo}` } });
  expect(marca.status(), await marca.text()).toBe(201);
  const { id: marcaId } = (await marca.json()) as { id: string };
  const nombreEvento = `Taller de seguimiento ${sufijo}`;
  const fecha = new Date(Date.now() + 6 * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre: nombreEvento, quienDirige: 'Ana Torres', marcaId },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Lima', sede: 'Hotel Ficticio' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId } = (await alta.json()) as { eventoId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre: nombreEvento, publicado: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  return { marcaId, eventoId, nombreEvento };
}

/** El bot: sesión del operador, la cuenta 111 y los mensajes firmados como Meta. */
class Bot {
  private constructor(readonly api: APIRequestContext, readonly accountId: string) {}

  static async abrir(): Promise<Bot> {
    const api = await request.newContext({ baseURL: variable('E2E_API_URL') });
    const sesion = await api.post('/v1/sesion', { data: { login: variable('E2E_USUARIO'), password: variable('E2E_CLAVE') } });
    expect(sesion.status(), await sesion.text()).toBe(200);
    const cuentas = (await (await api.get('/v1/cuentas')).json()) as { items: { account_id: string; cuenta_externa: string }[] };
    const cuenta = cuentas.items.find((c) => c.cuenta_externa === CUENTA_EXTERNA);
    expect(cuenta, `El operador no tiene la cuenta ${CUENTA_EXTERNA}`).toBeTruthy();
    return new Bot(api, cuenta!.account_id);
  }

  async escribir(numero: string, body: string): Promise<void> {
    const cuerpo = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [
        {
          changes: [
            {
              field: 'messages',
              value: {
                metadata: { phone_number_id: CUENTA_EXTERNA },
                messages: [{ id: `wamid.seg-${numero}-${randomUUID()}`, from: numero, timestamp: String(Math.floor(Date.now() / 1000)), type: 'text', text: { body } }],
              },
            },
          ],
        },
      ],
    });
    const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
    const r = await this.api.post('/webhooks/whatsapp', { data: cuerpo, headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` } });
    expect(r.status(), await r.text()).toBe(200);
  }

  /** Lo que el bot le escribió a ese número, en JSON (texto, botones…). */
  async salientes(numero: string): Promise<string[]> {
    const lista = await this.api.get('/v1/conversaciones', { params: { account_id: this.accountId, search: numero, postulantes: 'excluir' } });
    const [conversacion] = ((await lista.json()) as { items: { conversation_id: string }[] }).items;
    if (!conversacion) return [];
    const r = await this.api.get(`/v1/conversaciones/${conversacion.conversation_id}/mensajes`, { params: { limit: '100' } });
    return ((await r.json()) as { items: { direction: string; content: unknown }[] }).items.filter((m) => m.direction === 'SALIENTE').map((m) => JSON.stringify(m.content));
  }
}

/** Un interesado que recibió el mensaje único hace 4 días (D-09) y sigue sin inscribirse. */
function sembrarInteresado(eventoId: string, cuentaId: string, numero: string, nombre: string): void {
  const mensaje = randomUUID();
  const interesado = randomUUID();
  sql(`
    INSERT INTO crm.interes_mensaje (id, telefono_normalizado, nombre, cuenta_id, eventos, plantilla, solicitud, estado, resultado,
      intentos, debido_en, proximo_intento_en, creado_en, actualizado_en)
    VALUES ('${mensaje}', '+${numero}', '${nombre}', '${cuentaId}', '["${eventoId}"]', 'interes_evento', '{}', 'ENVIADO', 'PLANTILLA',
      1, now() - interval '4 days', now() - interval '4 days', now() - interval '4 days', now() - interval '4 days');
    INSERT INTO crm.interesado_landing (id, telefono_normalizado, evento_id, nombre, etapa, clave, consentimiento_version,
      consentimiento_texto, consentimiento_en, origen, estado, ultima_actividad, interes_mensaje_id, creado_en, actualizado_en)
    VALUES ('${interesado}', '+${numero}', '${eventoId}', '${nombre}', 'DATOS', '${randomUUID()}', 'e2e-v1', '${TEXTO_CASILLA}',
      now() - interval '4 days', 'LANDING', 'OFRECIDO', now() - interval '4 days', '${mensaje}', now() - interval '4 days',
      now() - interval '4 days')`);
}

test('seguimiento: bandeja por marca, analizar, tomar, editar y aprobar, recalcular con comentario y un caso bloqueado', async ({ page }) => {
  test.setTimeout(300_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const bot = await Bot.abrir();
  try {
    const sufijo = randomInt(0, 1_000_000);
    const { marcaId, eventoId, nombreEvento } = await marcaConEvento(crm, sufijo);
    const numeros = { ana: `519${randomInt(10_000_000, 99_999_999)}`, beto: `519${randomInt(10_000_000, 99_999_999)}`, carla: `519${randomInt(10_000_000, 99_999_999)}` };
    const frases: Record<keyof typeof numeros, string> = {
      ana: 'Hola, cuánto cuesta y dónde es?',
      beto: 'Hola, dónde es el taller?',
      carla: 'Por favor no me escriban más',
    };
    const nombres: Record<keyof typeof numeros, string> = { ana: 'Ana Quispe', beto: 'Beto Rojas', carla: 'Carla Soto' };
    for (const k of Object.keys(numeros) as (keyof typeof numeros)[]) {
      sembrarInteresado(eventoId, bot.accountId, numeros[k], nombres[k]);
      await bot.escribir(numeros[k], frases[k]);
    }

    // El diario de calificación corre cada 2 s (con candado de 30 s): se espera a que deje a los tres en la bandeja.
    await expect
      .poll(async () => ((await (await crm.get(`/api/admin/seguimiento?marcaId=${marcaId}`)).json()) as { items: unknown[] }).items.length, {
        timeout: 120_000,
        intervals: [2_000],
      })
      .toBe(3);

    await entrarEnLaConsola(page);
    await page.goto('/seguimiento');
    await expect(page.locator('nav').first().getByRole('link', { name: 'Seguimiento', exact: true })).toBeVisible();
    await expect(page.getByText('Elige una marca para ver a quién dar seguimiento.')).toBeVisible();
    await page.getByLabel('Marca', { exact: true }).selectOption(marcaId);
    await expect(page.getByRole('heading', { name: 'Casos (3)' })).toBeVisible();
    await page.getByLabel('Evento', { exact: true }).selectOption(eventoId);
    await expect(page.getByRole('heading', { name: 'Casos (3)' })).toBeVisible();

    // Del puntaje más alto al más bajo, cada uno con su desglose y sin analizar.
    const tarjetas = page.locator('[data-caso]');
    await expect(tarjetas).toHaveCount(3);
    const puntajes = (await tarjetas.locator('[data-puntaje]').allTextContents()).map((t) => Number.parseInt(t, 10));
    expect(puntajes).toEqual([...puntajes].sort((a, b) => b - a));
    await expect(tarjetas.first().locator('[data-desglose] li').first()).toBeVisible();
    await expect(page.locator('article[data-caso][data-estado="SIN_ANALISIS"]')).toHaveCount(3);
    await page.screenshot({ path: `${CAPTURAS}/seguimiento-bandeja.png`, fullPage: true });

    const idCarla = ((await (await crm.get(`/api/admin/seguimiento?marcaId=${marcaId}`)).json()) as { items: { id: string; nombre: string }[] }).items.find((c) => c.nombre === nombres.carla)!.id;

    // «Analizar»: la lectura va a la cola del CRM y la pantalla se refresca sola.
    await page.getByRole('button', { name: 'Analizar', exact: true }).click();
    await expect(page.locator('[data-aviso]')).toContainText('Analizando 3 casos');
    const ana = page.locator('[data-caso]', { hasText: nombres.ana });
    const beto = page.locator('[data-caso]', { hasText: nombres.beto });
    const carla = page.locator('[data-caso]', { hasText: nombres.carla });
    await expect(ana).toHaveAttribute('data-estado', 'BORRADOR', { timeout: 60_000 });
    await expect(beto).toHaveAttribute('data-estado', 'BORRADOR', { timeout: 60_000 });
    // Carla dijo «no me escriban» con una frase inequívoca: el CRM registra su baja sin IA (BAJA_AUTOMATICA) y el caso queda
    // BLOQUEADO; quien tiene baja deja de listarse, así que la tarjeta sale de la bandeja al volver a leerla.
    await expect.poll(async () => (await (await crm.get(`/api/admin/seguimiento/${idCarla}`)).json()).estado, { timeout: 60_000 }).toBe('BLOQUEADO');
    const bloqueada = (await (await crm.get(`/api/admin/seguimiento/${idCarla}`)).json()) as { validacion: { regla: string }; motivoBloqueo: string };
    expect(bloqueada.validacion.regla).toBe('BAJA_AUTOMATICA');
    expect(bloqueada.motivoBloqueo).toBeTruthy();
    await page.goto(`/seguimiento?marca=${marcaId}`);
    await expect(page.getByRole('heading', { name: 'Casos (2)' })).toBeVisible();
    await expect(carla).toHaveCount(0);
    await expect(ana.locator('[data-etiquetas]')).toContainText('cuánto cuesta');
    await expect(ana.locator('[data-etiquetas]')).toContainText('dónde es');
    await expect(page.locator('[data-aviso-plantilla]')).toHaveCount(0);
    await page.screenshot({ path: `${CAPTURAS}/seguimiento-analizado.png`, fullPage: true });

    // Tomar el caso de Ana, editar el borrador y aprobar: recién ahí sale por el bot, una sola vez.
    await ana.getByRole('button', { name: 'Tomar', exact: true }).click();
    await expect(ana.getByRole('button', { name: 'Soltar', exact: true })).toBeVisible();
    await expect(ana.locator('[data-tomado]')).toContainText('Lo tiene');
    // El bot ya le contestó a la persona cuando escribió; lo que el seguimiento no hace es escribir sin aprobación.
    const respuestasDelBotAna = (await bot.salientes(numeros.ana)).length;
    const textoAna = `Hola Ana, ${nombreEvento} es en el Hotel Ficticio. ¿Te inscribo? (${sufijo})`;
    await ana.getByLabel('Borrador del mensaje').fill(textoAna);
    await ana.getByRole('button', { name: 'Aprobar y enviar', exact: true }).click();
    await expect(ana.getByText('¿Enviar este mensaje a Ana Quispe por WhatsApp?')).toBeVisible();
    await ana.getByRole('button', { name: 'Sí, enviar', exact: true }).click();
    // Lo enviado sale de la bandeja (solo queda lo que falta atender) y el encabezado baja a 1 caso.
    await expect(ana).toHaveCount(0, { timeout: 30_000 });
    await expect(page.getByRole('heading', { name: 'Casos (1)' })).toBeVisible();
    await expect
      .poll(async () => (await bot.salientes(numeros.ana)).filter((m) => m.includes(textoAna)).length, { timeout: 30_000 })
      .toBe(1);
    expect((await bot.salientes(numeros.ana)).length).toBe(respuestasDelBotAna + 1);
    await page.screenshot({ path: `${CAPTURAS}/seguimiento-enviado.png`, fullPage: true });

    // Recalcular a Beto con un comentario: vuelve a leerse y el caso no se duplica.
    const respuestasDelBotBeto = (await bot.salientes(numeros.beto)).length;
    await beto.getByRole('button', { name: 'Recalcular con comentario', exact: true }).click();
    await beto.getByLabel('Comentario para la IA (opcional)').fill('Preguntó por la sede: confirma la dirección.');
    await beto.getByRole('button', { name: 'Recalcular', exact: true }).click();
    await expect(beto).toHaveAttribute('data-estado', 'BORRADOR', { timeout: 60_000 });
    await expect(beto.locator('[data-analizando]')).toHaveCount(0, { timeout: 60_000 });
    const casos = (await (await crm.get(`/api/admin/seguimiento?marcaId=${marcaId}`)).json()) as {
      items: { nombre: string; comentarios: { texto: string }[] }[];
    };
    expect(casos.items.filter((c) => c.nombre === nombres.beto)).toHaveLength(1);
    expect(casos.items.find((c) => c.nombre === nombres.beto)!.comentarios.map((c) => c.texto)).toEqual(['Preguntó por la sede: confirma la dirección.']);
    expect((await bot.salientes(numeros.beto)).length).toBe(respuestasDelBotBeto);
    await page.screenshot({ path: `${CAPTURAS}/seguimiento-recalculado.png`, fullPage: true });
  } finally {
    await bot.api.dispose();
    await crm.dispose();
  }
});
