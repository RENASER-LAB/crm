import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext, type Page } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, buscarEnLaBandeja, entrarEnLaConsola } from './consola';

// Grupos de WhatsApp por zona (spec 013) de punta a punta, en local y sin gastar nada:
//   1. el equipo crea los grupos en Ajustes (Arequipa, Cusco y Fuera del Perú, y después Tacna);
//   2. asigna un grupo a cada campaña con el selector de la campaña;
//   3. la persona escribe por el webhook firmado de Meta (canal falso) y el bot le contesta con el enlace del
//      grupo de SU ciudad: con ciudad conocida no pregunta, con campaña de otra ciudad pregunta cuál, y si se
//      muda se actualiza su ciudad.
// Necesita la pila de pila-grupos.py (CRM en perfil dev, bot con motor y canal falsos y la consola con ng serve).
// Las capturas van a E2E_CAPTURAS (por defecto, ./capturas).
//
// Se puede repetir sobre la misma base: al empezar se borran los grupos que dejó una corrida anterior (antes se
// sueltan de las campañas que los usan), así que Ajustes y el bot vuelven a empezar sin ellos. Las personas y las
// campañas son nuevas en cada corrida.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const AQP = 'https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX';
const CUSCO = 'https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7';
const FUERA = 'https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj';
const TACNA = 'https://chat.whatsapp.com/TacnaGrupoEjemplo123';
const GENERAL = 'https://chat.whatsapp.com/PruebaLocal1234567890';

type Opcion = { id: string; title: string };
type Contenido = { type?: string; body?: string; buttons?: Opcion[]; rows?: Opcion[] };
type Mensaje = { direction: 'ENTRANTE' | 'SALIENTE'; content: Contenido };

function firmaMeta(cuerpo: string): Record<string, string> {
  const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
  return { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` };
}

/** Una persona hablando con el bot por el webhook firmado de Meta. */
class Persona {
  readonly numero = `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;
  private accountId = '';

  constructor(private readonly api: APIRequestContext) {}

  private async cuenta(): Promise<string> {
    if (!this.accountId) {
      const cuentas = (await (await this.api.get('/v1/cuentas')).json()) as { items: { account_id: string; cuenta_externa: string }[] };
      this.accountId = cuentas.items.find((c) => c.cuenta_externa === CUENTA_EXTERNA)!.account_id;
    }
    return this.accountId;
  }

  async mensajes(): Promise<Mensaje[]> {
    const lista = await this.api.get('/v1/conversaciones', { params: { account_id: await this.cuenta(), search: this.numero } });
    const [conversacion] = ((await lista.json()) as { items: { conversation_id: string }[] }).items;
    if (!conversacion) return [];
    const r = await this.api.get(`/v1/conversaciones/${conversacion.conversation_id}/mensajes`);
    return ((await r.json()) as { items: Mensaje[] }).items;
  }

  private async salientes(): Promise<Contenido[]> {
    return (await this.mensajes()).filter((m) => m.direction === 'SALIENTE').map((m) => m.content);
  }

  private async enviar(mensaje: Record<string, unknown>): Promise<Contenido> {
    const antes = (await this.salientes()).length;
    const cuerpo = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [{ changes: [{ field: 'messages', value: {
        metadata: { phone_number_id: CUENTA_EXTERNA },
        contacts: [{ profile: { name: 'Persona de prueba' }, wa_id: this.numero }],
        messages: [{ id: `wamid.e2e-grupos-${randomUUID()}`, from: this.numero, timestamp: String(Math.floor(Date.now() / 1000)), ...mensaje }],
      } }] }],
    });
    const r = await this.api.post('/webhooks/whatsapp', { data: cuerpo, headers: firmaMeta(cuerpo) });
    expect(r.status(), await r.text()).toBe(200);
    await expect.poll(async () => (await this.salientes()).length, { timeout: 30_000, message: 'el bot no contestó' }).toBeGreaterThan(antes);
    return (await this.salientes()).at(-1)!;
  }

  /** Escribe un texto y devuelve lo que el bot contestó. */
  decir(texto: string): Promise<Contenido> {
    return this.enviar({ type: 'text', text: { body: texto } });
  }

  /** Toca una opción (botón o fila de lista) del último mensaje del bot, por su título. */
  async tocar(titulo: string): Promise<Contenido> {
    const ultimo = (await this.salientes()).at(-1)!;
    const boton = ultimo.buttons?.find((b) => b.title === titulo);
    const fila = ultimo.rows?.find((f) => f.title === titulo);
    const opcion = boton ?? fila;
    expect(opcion, `no hay «${titulo}» entre ${JSON.stringify([...(ultimo.buttons ?? []), ...(ultimo.rows ?? [])])}`).toBeTruthy();
    return this.enviar(
      boton
        ? { type: 'interactive', interactive: { type: 'button_reply', button_reply: { id: opcion!.id, title: titulo } } }
        : { type: 'interactive', interactive: { type: 'list_reply', list_reply: { id: opcion!.id, title: titulo } } },
    );
  }
}

const titulos = (c: Contenido): string[] => [...(c.buttons ?? []), ...(c.rows ?? [])].map((o) => o.title);
const enlaces = (c: Contenido): string[] => (c.body ?? '').match(/https:\/\/chat\.whatsapp\.com\/\S+/g) ?? [];

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

async function crearGrupo(page: Page, g: { nombre: string; enlace: string; ciudades?: string; fuera?: boolean }): Promise<void> {
  await page.goto('/ajustes');
  const tarjeta = page.locator('app-grupos-whatsapp');
  await tarjeta.getByRole('button', { name: 'Agregar un grupo' }).click();
  await tarjeta.getByLabel('Nombre del grupo').fill(g.nombre);
  await tarjeta.getByLabel('Enlace de invitación').fill(g.enlace);
  if (g.ciudades) await tarjeta.getByLabel('Ciudades que cubre').fill(g.ciudades);
  if (g.fuera) await tarjeta.getByLabel('Es el grupo de quienes viven fuera del Perú').check();
  await tarjeta.getByRole('button', { name: 'Guardar' }).click();
  await expect(tarjeta.getByText('Guardado. El bot lo usa en un minuto.')).toBeVisible();
}

/**
 * Deja Ajustes como si la prueba no hubiera corrido nunca. Los grupos de una corrida anterior chocan con los nuevos
 * (mismo enlace, mismas ciudades, uno solo «fuera del Perú») y Tacna tiene que empezar sin grupo. «Quitar» solo apaga
 * un grupo que una campaña o un evento usa, y apagado sigue en la lista de Ajustes: por eso primero se suelta de las
 * campañas y eventos que lo tienen (las de corridas anteriores) y después se borra. El bot recibe el catálogo de
 * grupos activos entero en el feed, así que deja de verlos en la siguiente lectura.
 */
async function sinLosGruposDeOtraCorrida(crm: APIRequestContext): Promise<void> {
  type Grupo = { id: string; enlace: string; enUso: { campanas: number; eventos: number } };
  const grupos = (await (await crm.get('/api/admin/grupos-whatsapp')).json()) as Grupo[];
  // El CRM guarda el enlace limpio (sin `?mode=…`): son los de esta prueba.
  const nuestros = grupos.filter((g) => [AQP, CUSCO, FUERA, TACNA].includes(g.enlace));
  const ids = new Set(nuestros.map((g) => g.id));
  if (nuestros.some((g) => g.enUso.campanas + g.enUso.eventos > 0)) {
    const soltar = async (ruta: string) => {
      const { propioId } = (await (await crm.get(ruta)).json()) as { propioId?: string | null };
      if (!propioId || !ids.has(propioId)) return;
      const r = await crm.put(ruta, { data: { grupoWhatsappId: null } });
      expect(r.status(), await r.text()).toBe(200);
    };
    for (const e of (await (await crm.get('/api/admin/eventos')).json()) as { id: string }[]) {
      await soltar(`/api/admin/eventos/${e.id}/grupo-whatsapp`);
      for (const c of (await (await crm.get(`/api/admin/eventos/${e.id}/campanas`)).json()) as { id: string }[]) {
        await soltar(`/api/admin/campanas/${c.id}/grupo-whatsapp`);
      }
    }
  }
  for (const g of nuestros) {
    const r = await crm.delete(`/api/admin/grupos-whatsapp/${g.id}`);
    expect(r.status(), await r.text()).toBe(200);
    expect(((await r.json()) as { resultado: string }).resultado, `el grupo ${g.enlace} sigue en uso: solo se apagó`).toBe('BORRADO');
  }
}

/** Crea un evento con una campaña (como el alta de la consola) y lo publica, para que el bot lo vea en su feed. */
async function campanaPublicada(crm: APIRequestContext, nombre: string, ciudad: string, dias: number) {
  const fecha = new Date(Date.now() + dias * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Ana Torres' },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad, sede: 'Hotel Ficticio', direccion: 'Calle Bolívar 105' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId, campanaId } = (await alta.json()) as { eventoId: string; campanaId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true, inscripcionWhatsapp: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  const campana = (await (await crm.get(`/api/admin/campanas/${campanaId}`)).json()) as { codigo: string };
  return { eventoId, campanaId, codigo: campana.codigo };
}

test('cada persona recibe el grupo de su ciudad, y el equipo agrega Tacna sin pedirle nada a un desarrollador', async ({ page }) => {
  test.setTimeout(900_000);
  const bot = await request.newContext({ baseURL: variable('E2E_API_URL') });
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const sesion = await bot.post('/v1/sesion', { data: { login: variable('E2E_USUARIO'), password: variable('E2E_CLAVE') } });
    expect(sesion.status(), await sesion.text()).toBe(200);
    await test.step('al empezar no quedan los grupos de una corrida anterior', () => sinLosGruposDeOtraCorrida(crm));
    await entrarEnLaConsola(page);

    // ---- 1. Ajustes: los tres grupos del dueño.
    await test.step('el equipo crea los grupos en Ajustes', async () => {
      await crearGrupo(page, { nombre: 'Arequipa', enlace: `${AQP}?mode=ems_copy_t`, ciudades: 'Arequipa, Cayma' });
      await crearGrupo(page, { nombre: 'Cusco', enlace: CUSCO, ciudades: 'Cusco, Cuzco' });
      await crearGrupo(page, { nombre: 'Fuera del Perú', enlace: FUERA, fuera: true });
      const tarjeta = page.locator('app-grupos-whatsapp');
      await expect(tarjeta.getByText(AQP, { exact: true })).toBeVisible();
      await expect(tarjeta).not.toContainText('ems_copy_t');
      await expect(tarjeta).toContainText('Ciudades: Arequipa, Cayma');
      await expect(tarjeta).toContainText('Fuera del Perú');
      await captura(page, '01-ajustes-tres-grupos');
    });

    // ---- 2. Dos campañas publicadas y su grupo.
    const a = await campanaPublicada(crm, 'Taller Arequipa e2e', 'Arequipa', 20);
    const b = await campanaPublicada(crm, 'Taller Cusco e2e', 'Cusco', 21);
    await test.step('cada campaña elige su grupo', async () => {
      await page.goto(`/eventos/${a.eventoId}/campanas`);
      const tarjetaA = page.locator(`[data-campana="${a.campanaId}"]`);
      await expect(tarjetaA.getByText('Esta campaña no tiene grupo de WhatsApp')).toBeVisible({ timeout: 20_000 });
      await captura(page, '02-campana-sin-grupo-aviso');
      await tarjetaA.getByLabel('Grupo de WhatsApp').selectOption({ label: 'Arequipa' });
      await expect(tarjetaA.getByText('El bot lo manda a quien sea de su zona')).toBeVisible();
      await expect(tarjetaA.getByText('El bot da el grupo «Arequipa»')).toBeVisible({ timeout: 20_000 });
      await captura(page, '03-campana-con-grupo-arequipa');

      await page.goto(`/eventos/${b.eventoId}/campanas`);
      const tarjetaB = page.locator(`[data-campana="${b.campanaId}"]`);
      await tarjetaB.getByLabel('Grupo de WhatsApp').selectOption({ label: 'Cusco' });
      await expect(tarjetaB.getByText('El bot da el grupo «Cusco»')).toBeVisible({ timeout: 20_000 });
    });

    // El bot lee el feed del CRM cada 60 s.
    await test.step('el bot lee los grupos y las campañas del CRM', async () => {
      await page.waitForTimeout(75_000);
    });

    // ---- 3. Las personas.
    await test.step('campaña con grupo Arequipa: pregunta la ciudad, manda Arequipa y no vuelve a preguntar', async () => {
      const ana = new Persona(bot);
      const pregunta = await ana.decir(`Hola, quiero información (c:${a.codigo})`);
      expect(pregunta.body).toContain('¿de qué ciudad eres?');
      expect(titulos(pregunta)).toEqual(['Arequipa', 'Cusco', 'Otra ciudad', 'Fuera del Perú']);
      expect(enlaces(pregunta)).toEqual([]);
      const enlace = await ana.tocar('Arequipa');
      expect(enlaces(enlace)).toEqual([AQP]);
      const otraVez = await ana.decir('quiero unirme al grupo');
      expect(otraVez.body).toContain('Ya te pasé el enlace del grupo de Arequipa');
      expect(otraVez.body).not.toContain('¿de qué ciudad eres?');
      const reenvio = await ana.decir('reenvíame el enlace');
      expect(enlaces(reenvio)).toEqual([AQP]);

      await entrarEnLaConsola(page);
      const filas = await buscarEnLaBandeja(page, ana.numero);
      await expect(filas).toHaveCount(1);
      await filas.first().click();
      await expect(page.getByText('Este es el enlace del grupo de Arequipa').first()).toBeVisible();
      await captura(page, '04-bandeja-enlace-de-arequipa');
    });

    await test.step('persona de Arequipa que entra por la campaña de Cusco: ve los dos botones y se respeta lo que elige', async () => {
      const luis = new Persona(bot);
      await luis.decir('quiero unirme al grupo');
      const arequipa = await luis.tocar('Arequipa');
      expect(enlaces(arequipa)).toEqual([AQP]);
      const pregunta = await luis.decir(`Hola, quiero información (c:${b.codigo})`);
      expect(pregunta.body).toContain('¿Qué grupo te paso?');
      expect(titulos(pregunta)).toEqual(['Cusco (el evento)', 'Arequipa (tu ciudad)']);
      expect(enlaces(pregunta)).toEqual([]);
      await entrarEnLaConsola(page);
      const filas = await buscarEnLaBandeja(page, luis.numero);
      await filas.first().click();
      await expect(page.getByText('¿Qué grupo te paso?').first()).toBeVisible();
      await captura(page, '05-bandeja-dos-botones-arequipa-en-campana-de-cusco');
      const cusco = await luis.tocar('Cusco (el evento)');
      expect(enlaces(cusco)).toEqual([CUSCO]);
      const despues = await luis.decir(`Hola, quiero unirme al grupo (c:${b.codigo})`);
      expect(despues.body).not.toContain('¿Qué grupo te paso?');
    });

    await test.step('se muda de Arequipa a Cusco: se actualiza su ciudad y recibe solo el de Cusco', async () => {
      const rosa = new Persona(bot);
      await rosa.decir('quiero unirme al grupo');
      expect(enlaces(await rosa.tocar('Arequipa'))).toEqual([AQP]);
      const mudanza = await rosa.decir('Me mudé a Cusco');
      expect(mudanza.body).toContain('Actualicé tu ciudad a Cusco');
      expect(enlaces(mudanza)).toEqual([CUSCO]);
      expect(mudanza.body).not.toContain(AQP);
      const despues = await rosa.decir('quiero unirme al grupo');
      expect(despues.body).toContain('Ya te pasé el enlace del grupo de Cusco');
      await entrarEnLaConsola(page);
      const filas = await buscarEnLaBandeja(page, rosa.numero);
      await filas.first().click();
      await expect(page.getByText('Actualicé tu ciudad a Cusco').first()).toBeVisible();
      await captura(page, '06-bandeja-mudanza-a-cusco');
    });

    await test.step('Tacna aún sin grupo: el de la campaña; «soy de Chile»: el de fuera del Perú', async () => {
      const marta = new Persona(bot);
      await marta.decir(`Hola, quiero información (c:${a.codigo})`);
      expect(enlaces(await marta.decir('soy de Tacna'))).toEqual([AQP]);
      const pedro = new Persona(bot);
      await pedro.decir('quiero unirme al grupo');
      expect(enlaces(await pedro.decir('soy de Chile'))).toEqual([FUERA]);
      expect(GENERAL).toContain('chat.whatsapp.com');
    });

    // ---- 4. Tacna: se agrega desde la consola y el bot lo usa sin tocar nada más.
    await test.step('el equipo agrega el grupo de Tacna', async () => {
      await crearGrupo(page, { nombre: 'Tacna', enlace: TACNA, ciudades: 'Tacna, Ilo' });
      await expect(page.locator('app-grupos-whatsapp')).toContainText('Ciudades: Tacna, Ilo');
      await captura(page, '07-ajustes-con-tacna');
      await page.waitForTimeout(75_000);
      const nora = new Persona(bot);
      const pregunta = await nora.decir('quiero unirme al grupo');
      expect(titulos(pregunta)).toEqual(['Arequipa', 'Cusco', 'Tacna', 'Otra ciudad', 'Fuera del Perú']);
      expect(enlaces(await nora.tocar('Tacna'))).toEqual([TACNA]);
      const luisa = new Persona(bot);
      await luisa.decir('quiero unirme al grupo');
      expect(enlaces(await luisa.decir('Ilo'))).toEqual([TACNA]);
    });
  } finally {
    await bot.dispose();
    await crm.dispose();
  }
});
