import { createHmac, randomBytes, randomInt } from 'node:crypto';
import { type APIRequestContext, expect, request, test } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, buscarEnLaBandeja, entrarEnLaConsola, filasDeTodos, legible } from './consola';

// Recorrido de los postulantes de EX (spec 007) contra el trabajo del harness: API y worker con
// CONVERSATION_EX_MODE=fake y canal falso de Meta, cuenta renaser-demo (externa 111, en NUEVO), y la
// consola del CRM con la bandeja encendida (spec 011) en E2E_BASE_URL.
// Cada prueba hace de EX (llamadas firmadas a /v1/ex/*) y de Meta (mensajes entrantes firmados)
// con los secretos de desarrollo, y usa sus propios números y postulaciones: no toca datos ajenos.
// Lo que crea queda oculto de la Bandeja por defecto (postulantes) y no necesita limpieza.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const SECRETO_EX = 'solo-desarrollo-ex-entrada';
const BIENVENIDA = '¡Hola, Postulante de prueba! 👋 Ya estamos conectados.';
// Spec 014: una tarjeta por novedad (vacante en negrita) y la lista «Ver opciones».
const TARJETA_FAKE = '📌 *Vacante de prueba*\nEstamos calificando tus respuestas. Suele tardar poco.';
const ELEGIR = 'Elige una opción en «Ver opciones» 👇';
const SIN_PROCESOS = 'No tienes procesos activos con avisos por WhatsApp. Puedes ver todo en el portal, en «Mis procesos».';

type Mensaje = { direction: 'ENTRANTE' | 'SALIENTE'; source: string; execution: string | null; content: Record<string, unknown> };
type Conversacion = { conversation_id: string; interlocutor: string; state: string };
type Pagina<T> = { items: T[]; next_cursor: string | null };

function uuidv7(): string {
  const bytes = randomBytes(16);
  const ms = BigInt(Date.now());
  for (let i = 0; i < 6; i++) bytes[i] = Number((ms >> BigInt(8 * (5 - i))) & 0xffn);
  bytes[6] = (bytes[6]! & 0x0f) | 0x70;
  bytes[8] = (bytes[8]! & 0x3f) | 0x80;
  const hex = bytes.toString('hex');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

function numeroNuevo(): string {
  return `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;
}

function firmaEx(ruta: string, cuerpo: string, marca = Math.floor(Date.now() / 1000)): Record<string, string> {
  const firma = createHmac('sha256', SECRETO_EX).update(`${marca}.${ruta}.${cuerpo}`, 'utf8').digest('hex');
  return { 'Content-Type': 'application/json', 'X-Renaser-Marca': String(marca), 'X-Renaser-Firma': firma };
}

class Entorno {
  private constructor(readonly api: APIRequestContext, readonly accountId: string) {}

  static async abrir(): Promise<Entorno> {
    const api = await request.newContext({ baseURL: variable('E2E_API_URL') });
    const sesion = await api.post('/v1/sesion', { data: { login: variable('E2E_USUARIO'), password: variable('E2E_CLAVE') } });
    expect(sesion.status(), await sesion.text()).toBe(200);
    const cuentas = (await (await api.get('/v1/cuentas')).json()) as { items: { account_id: string; cuenta_externa: string }[] };
    const cuenta = cuentas.items.find((item) => item.cuenta_externa === CUENTA_EXTERNA);
    expect(cuenta, `El operador no tiene la cuenta ${CUENTA_EXTERNA}`).toBeTruthy();
    return new Entorno(api, cuenta!.account_id);
  }

  async ex(ruta: string, cuerpo: unknown, cabeceras?: Record<string, string>) {
    const texto = typeof cuerpo === 'string' ? cuerpo : JSON.stringify(cuerpo);
    return this.api.post(ruta, { data: texto, headers: cabeceras ?? firmaEx(ruta, texto) });
  }

  /** La versión del contrato con EX del bot (CONVERSATION_EX_VERSION): con la 1, /v1/ex/resultados responde
   * 404 ruta_no_disponible (AC-38); con la 2, un cuerpo vacío firmado no cumple el contrato (400 validacion). */
  async versionEx(): Promise<1 | 2> {
    const respuesta = await this.ex('/v1/ex/resultados', {});
    const { code } = (await respuesta.json()) as { code: string };
    expect([`${respuesta.status()} ${code}`]).toEqual([expect.stringMatching(/^(404 ruta_no_disponible|400 validacion)$/)]);
    return respuesta.status() === 400 ? 2 : 1;
  }

  espera(numero: string, ref: string, caducaEn = new Date(Date.now() + 24 * 3600 * 1000)) {
    return {
      telefono: `+${numero}`,
      postulacionRef: ref,
      caducaEn: caducaEn.toISOString(),
      consentimiento: { tipo: 'WHATSAPP', version: '1.0', texto: 'Acepto que RENASER me escriba por WhatsApp sobre esta postulación.', aceptadoEn: new Date().toISOString() },
    };
  }

  async anunciar(numero: string, ref: string, caducaEn?: Date) {
    const respuesta = await this.ex('/v1/ex/esperas', this.espera(numero, ref, caducaEn));
    expect(respuesta.status(), await respuesta.text()).toBe(204);
  }

  async avisar(numero: string, ref: string, cambios: Record<string, string> = {}) {
    const cuerpo = { avisoId: uuidv7(), telefono: `+${numero}`, postulacionRef: ref, tipo: 'PRUEBA_DISPONIBLE', nombre: 'Ana', vacante: 'Asistente Contable', texto: 'Tu prueba del puesto ya está disponible en el portal.', ...cambios };
    return { cuerpo, respuesta: await this.ex('/v1/ex/avisos', cuerpo) };
  }

  async revocar(numero: string, ref: string, motivo: string) {
    return this.ex('/v1/ex/revocaciones', { telefono: `+${numero}`, postulacionRef: ref, motivo });
  }

  async escribir(numero: string, mensaje: Record<string, unknown>) {
    const cuerpo = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [{ changes: [{ field: 'messages', value: { metadata: { phone_number_id: CUENTA_EXTERNA }, messages: [{ id: `wamid.e2e-${numero}-${uuidv7()}`, from: numero, timestamp: String(Math.floor(Date.now() / 1000)), ...mensaje }] } }] }],
    });
    const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
    const respuesta = await this.api.post('/webhooks/whatsapp', { data: cuerpo, headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` } });
    expect(respuesta.status(), await respuesta.text()).toBe(200);
  }

  texto(numero: string, body: string) {
    return this.escribir(numero, { type: 'text', text: { body } });
  }

  async lista(params: Record<string, string>): Promise<Pagina<Conversacion>> {
    const respuesta = await this.api.get('/v1/conversaciones', { params: { account_id: this.accountId, ...params } });
    expect(respuesta.status(), await respuesta.text()).toBe(200);
    return (await respuesta.json()) as Pagina<Conversacion>;
  }

  async conversacion(numero: string): Promise<Conversacion | undefined> {
    for (const postulantes of ['solo', 'excluir']) {
      const [item] = (await this.lista({ search: numero, postulantes })).items;
      if (item) return item;
    }
    return undefined;
  }

  async salientes(numero: string): Promise<Mensaje[]> {
    const conversacion = await this.conversacion(numero);
    if (!conversacion) return [];
    const respuesta = await this.api.get(`/v1/conversaciones/${conversacion.conversation_id}/mensajes`, { params: { limit: '100' } });
    return ((await respuesta.json()) as Pagina<Mensaje>).items.filter((m) => m.direction === 'SALIENTE');
  }

  /** Espera a que haya `n` mensajes salientes y devuelve el contenido del n-ésimo. */
  async esperarContenido(numero: string, n: number): Promise<Record<string, unknown>> {
    await expect.poll(async () => (await this.salientes(numero)).length, { timeout: 30_000 }).toBeGreaterThanOrEqual(n);
    const salientes = await this.salientes(numero);
    return salientes[n - 1]!.content;
  }

  /** Espera a que haya `n` mensajes salientes y devuelve el texto del n-ésimo. */
  async esperarSaliente(numero: string, n: number): Promise<string> {
    return String((await this.esperarContenido(numero, n))['body'] ?? '');
  }

  async vincular(numero: string, ref: string) {
    await this.anunciar(numero, ref);
    await this.texto(numero, 'Hola, escribo por mi postulación');
    expect(await this.esperarSaliente(numero, 1)).toContain(BIENVENIDA);
  }

  async metricas() {
    const respuesta = await this.api.get('/v1/metricas', { params: { account_id: this.accountId } });
    expect(respuesta.status()).toBe(200);
    return (await respuesta.json()) as { conversations: number; pending: number; executions_by_model: Record<string, number> };
  }
}

let entorno: Entorno;
test.beforeAll(async () => {
  entorno = await Entorno.abrir();
});
test.afterAll(async () => {
  await entorno?.api.dispose();
});

test('recorrido completo con el EX simulado: anuncio, bienvenida, novedades, aviso y baja (AC-04, AC-06, AC-07, AC-12, AC-13, AC-14, AC-24)', async ({ page }) => {
  const numero = numeroNuevo();
  const refA = `e2e-a-${numero}`;
  const refB = `e2e-b-${numero}`;

  // Anuncio y primer mensaje: bienvenida con su tarjeta y la lista, sin IA ni persona, y marca de postulante.
  await entorno.anunciar(numero, refA);
  await entorno.texto(numero, 'Hola, vengo del portal por la vacante');
  expect(await entorno.esperarSaliente(numero, 1)).toBe(`${BIENVENIDA}\n\n${TARJETA_FAKE}\n\nTe avisaremos por aquí cuando te toque hacer algo.\n\n${ELEGIR}`);
  const conversacion = (await entorno.lista({ search: numero, postulantes: 'solo' })).items[0];
  expect(conversacion?.state).toBe('AUTOMATICA');
  expect((await entorno.lista({ search: numero })).items).toHaveLength(0);

  // Mensaje posterior: su proceso con formato y la lista; ningún «último correo» (spec 014, AC-03). Con el
  // contrato v1 son las novedades de EX; con el v2, la situación que da /contexto (C-3): la etapa actual, qué
  // significa y qué le toca hacer (AC-24) con la prueba del contexto por defecto del EX simulado (C-9).
  await entorno.texto(numero, '¿Cómo va mi proceso?');
  const novedades = await entorno.esperarSaliente(numero, 2);
  if ((await entorno.versionEx()) === 2) {
    const cabecera = '*Tu proceso en RENASER* 💼\n\n📌 *Vacante de prueba*\nEstás en *Prueba del puesto*. Resuelves un caso parecido al trabajo real.\n';
    expect(novedades.slice(0, cabecera.length)).toBe(cabecera);
    expect(novedades).toContain('*Qué te toca:* Resolver la prueba del puesto. Tienes 90 minutos desde que confirmes el inicio.\n⏰ Puedes empezarla hasta el *');
    expect(novedades).toContain('(hora de Lima).');
    expect(novedades.slice(-ELEGIR.length - 2)).toBe(`\n\n${ELEGIR}`);
    expect(novedades).not.toContain(TARJETA_FAKE);
  } else {
    expect(novedades).toBe(`*Tu proceso en RENASER* 💼\n\n${TARJETA_FAKE}\n\n${ELEGIR}`);
  }
  expect(novedades).not.toContain('último correo');

  // Anunciado para B estando vinculado a A: bienvenida con una línea por postulación.
  await entorno.anunciar(numero, refB);
  await entorno.texto(numero, 'Postulé a otra vacante');
  const bienvenidaDoble = await entorno.esperarSaliente(numero, 3);
  expect(bienvenidaDoble.split(TARJETA_FAKE)).toHaveLength(3);

  // Aviso con la ventana abierta: sale el texto de EX como envío POSTULACION.
  const { cuerpo, respuesta } = await entorno.avisar(numero, refA);
  expect(respuesta.status(), await respuesta.text()).toBe(202);
  expect(await respuesta.json()).toEqual({ avisoId: cuerpo.avisoId });
  let salientes = await entorno.salientes(numero);
  const aviso = salientes.at(-1)!;
  expect(aviso.source).toBe('POSTULACION');
  expect(aviso.content).toEqual({ type: 'text', body: cuerpo.texto });
  expect(aviso.execution).not.toBe('RECHAZADO');

  // El mismo avisoId: igual, 202 sin otro envío; con otro contenido, 409 aviso_distinto.
  const repetido = await entorno.ex('/v1/ex/avisos', cuerpo);
  expect(repetido.status()).toBe(202);
  const distinto = await entorno.ex('/v1/ex/avisos', { ...cuerpo, texto: 'Otro texto' });
  expect(distinto.status()).toBe(409);
  expect((await distinto.json()).code).toBe('aviso_distinto');
  salientes = await entorno.salientes(numero);
  expect(salientes.filter((m) => m.source === 'POSTULACION')).toHaveLength(1);

  // En la consola, con «Postulantes», se ve el historial con la bienvenida y el aviso.
  await entrarEnLaConsola(page);
  await expect((await filasDeTodos(page)).filter({ hasText: legible(numero) })).toHaveCount(0);
  const fila = await buscarEnLaBandeja(page, numero, true);
  await fila.first().click();
  const historial = page.locator('.cv-mensajes');
  await expect(historial.locator('li.saliente').filter({ hasText: BIENVENIDA }).first()).toBeVisible();
  await expect(historial.locator('li.saliente').filter({ hasText: cuerpo.texto })).toContainText('Aviso de postulación');

  // «baja» en minúsculas suprime como hoy: después, un aviso queda omitido y no sale nada.
  const antes = (await entorno.salientes(numero)).length;
  await entorno.texto(numero, 'baja');
  const { respuesta: tras } = await entorno.avisar(numero, refA, { texto: 'Aviso después de la baja' });
  expect(tras.status()).toBe(202);
  expect((await entorno.salientes(numero)).length).toBe(antes);
  // Y no contesta nada a la baja ni a lo que escriba después (el turno no corre para un suprimido).
  await entorno.texto(numero, '¿Sigo recibiendo avisos?');
  await page.waitForTimeout(3_000);
  expect((await entorno.salientes(numero)).length).toBe(antes);
});

test('una llamada de EX sin firma válida responde 401 y no deja anuncio (AC-03, AC-05)', async () => {
  const numero = numeroNuevo();
  const cuerpo = JSON.stringify(entorno.espera(numero, `e2e-f-${numero}`));
  const ruta = '/v1/ex/esperas';
  const casos: Record<string, Record<string, string>> = {
    'sin firma': { 'Content-Type': 'application/json' },
    'firma de otra ruta': firmaEx('/v1/ex/avisos', cuerpo),
    'firma de otro cuerpo': firmaEx(ruta, `${cuerpo} `),
    'marca de hace 6 minutos': firmaEx(ruta, cuerpo, Math.floor(Date.now() / 1000) - 360),
  };
  for (const [nombre, cabeceras] of Object.entries(casos)) {
    const respuesta = await entorno.ex(ruta, cuerpo, cabeceras);
    expect(respuesta.status(), nombre).toBe(401);
    expect((await respuesta.json()).code, nombre).toBe('firma_invalida');
  }
  for (const rutaEx of ['/v1/ex/esperas', '/v1/ex/avisos', '/v1/ex/revocaciones']) {
    const invalido = await entorno.ex(rutaEx, '{no es json', { 'Content-Type': 'application/json' });
    expect(invalido.status(), rutaEx).toBe(401);
    expect((await invalido.json()).code, rutaEx).toBe('firma_invalida');
  }

  // Sin anuncio guardado, el número escribe y el bot lo atiende como hoy: sin bienvenida ni marca.
  await entorno.texto(numero, 'Hola, quiero información');
  expect(await entorno.esperarSaliente(numero, 1)).not.toContain('Ya estamos conectados');
  expect((await entorno.lista({ search: numero, postulantes: 'solo' })).items).toHaveLength(0);
  expect((await entorno.lista({ search: numero })).items).toHaveLength(1);
});

test('un anuncio caducado no vincula y el turno sigue como hoy (AC-08)', async () => {
  const numero = numeroNuevo();
  await entorno.anunciar(numero, `e2e-c-${numero}`, new Date(Date.now() - 60_000));
  await entorno.texto(numero, 'Hola');
  expect(await entorno.esperarSaliente(numero, 1)).not.toContain('Ya estamos conectados');
  expect((await entorno.lista({ search: numero, postulantes: 'solo' })).items).toHaveLength(0);
});

test('un botón de un vinculado sigue el flujo de siempre (AC-19)', async () => {
  const numero = numeroNuevo();
  await entorno.vincular(numero, `e2e-i-${numero}`);
  await entorno.escribir(numero, { type: 'interactive', interactive: { type: 'button_reply', button_reply: { id: 'inscribirme', title: 'Inscribirme' } } });
  const respuesta = await entorno.esperarSaliente(numero, 2);
  expect(respuesta).not.toContain('Tu proceso en RENASER');
  expect(respuesta).not.toBe(SIN_PROCESOS);
});

test('tope diario, revocación y proceso terminado (AC-20, AC-21, AC-22)', async () => {
  const numero = numeroNuevo();
  const ref = `e2e-d-${numero}`;
  await entorno.vincular(numero, ref);

  // Cinco avisos de la postulación en el día salen; el sexto queda omitido.
  for (let i = 1; i <= 6; i++) {
    const { respuesta } = await entorno.avisar(numero, ref, { texto: `Aviso ${i} de la postulación` });
    expect(respuesta.status(), `aviso ${i}`).toBe(202);
  }
  const avisos = (await entorno.salientes(numero)).filter((m) => m.source === 'POSTULACION').map((m) => m.content['body']);
  expect(avisos).toEqual([1, 2, 3, 4, 5].map((i) => `Aviso ${i} de la postulación`));

  // La revocación responde 204, también repetida o sin vínculo, y los avisos posteriores no salen.
  expect((await entorno.revocar(numero, ref, 'PROCESO_TERMINADO')).status()).toBe(204);
  expect((await entorno.revocar(numero, ref, 'PROCESO_TERMINADO')).status()).toBe(204);
  expect((await entorno.revocar(numeroNuevo(), `e2e-nada-${numero}`, 'CAMBIO_CELULAR')).status()).toBe(204);
  const antes = (await entorno.salientes(numero)).length;
  const { respuesta } = await entorno.avisar(numero, ref, { texto: 'Aviso tras la revocación' });
  expect(respuesta.status()).toBe(202);
  expect((await entorno.salientes(numero)).length).toBe(antes);

  // Con el proceso terminado hace menos de 30 días, contesta «sin procesos activos» con los tres botones del
  // menú general (punto 25, AC-14), con el contrato v1 o el v2: un cierre legado sin resultado no se presenta
  // como una postulación en curso ni como un descarte.
  await entorno.texto(numero, '¿Cómo va mi proceso?');
  const sinProcesos = await entorno.esperarContenido(numero, antes + 1);
  expect(sinProcesos['body']).toBe(SIN_PROCESOS);
  expect((sinProcesos['buttons'] as { id: string }[] | undefined)?.map((b) => b.id)).toEqual(['menu:eventos', 'menu:inscribir', 'menu:persona']);
});

test('la bandeja pagina con «Postulantes» y muestra sin filtro a quien espera a una persona (AC-23)', async ({ page }) => {
  // Recorre de una en una todas las conversaciones de la base, que crece con cada ejecución sobre el mismo
  // clon: los 30 s por defecto no alcanzan.
  test.setTimeout(180_000);
  const automatico = numeroNuevo();
  const conPersona = numeroNuevo();
  const metricasAntes = await entorno.metricas();
  await entorno.vincular(automatico, `e2e-p1-${automatico}`);
  await entorno.vincular(conPersona, `e2e-p2-${conPersona}`);
  // Una imagen se deja pendiente para una persona, como a cualquiera. (Un audio ya no sirve: desde
  // main, una nota de voz sin transcripción recibe el menú y la conversación sigue automática).
  await entorno.escribir(conPersona, { type: 'image', image: { id: `media-e2e-${conPersona}`, mime_type: 'image/jpeg' } });
  await expect.poll(async () => (await entorno.lista({ search: conPersona, postulantes: 'solo' })).items[0]?.state, { timeout: 30_000 }).toBe('PENDIENTE_HUMANO');

  // Con el filtro, página a página (de una en una), salen las dos sin repetirse.
  const vistas: string[] = [];
  let cursor: string | null = null;
  do {
    const pagina: Pagina<Conversacion> = await entorno.lista({ postulantes: 'solo', limit: '1', ...(cursor ? { cursor } : {}) });
    vistas.push(...pagina.items.map((item) => item.interlocutor));
    cursor = pagina.next_cursor;
  } while (cursor);
  expect(vistas).toEqual(expect.arrayContaining([automatico, conPersona]));
  expect(new Set(vistas).size).toBe(vistas.length);

  // Sin el filtro, igual página a página: solo sale la que espera a una persona.
  const porDefecto: string[] = [];
  cursor = null;
  do {
    const pagina: Pagina<Conversacion> = await entorno.lista({ limit: '1', ...(cursor ? { cursor } : {}) });
    porDefecto.push(...pagina.items.map((item) => item.interlocutor));
    cursor = pagina.next_cursor;
  } while (cursor);
  expect(porDefecto).toContain(conPersona);
  expect(porDefecto).not.toContain(automatico);

  // El cursor de una consulta no vale para la otra.
  const primera = await entorno.lista({ postulantes: 'solo', limit: '1' });
  expect(primera.next_cursor).toBeTruthy();
  const mezclado = await entorno.api.get('/v1/conversaciones', { params: { account_id: entorno.accountId, limit: '1', cursor: primera.next_cursor! } });
  expect(mezclado.status()).toBe(422);

  // Las métricas no cuentan sus mensajes, ejecuciones ni su espera de una persona.
  const metricasDespues = await entorno.metricas();
  expect(metricasDespues.conversations).toBe(metricasAntes.conversations);
  expect(metricasDespues.pending).toBe(metricasAntes.pending);
  expect(metricasDespues.executions_by_model['postulantes-v1']).toBeUndefined();

  // En la consola: sin filtro aparece la que espera a una persona y no la automática.
  await entrarEnLaConsola(page);
  const todos = await filasDeTodos(page);
  await expect(todos.filter({ hasText: legible(conPersona) })).toHaveCount(1);
  await expect(todos.filter({ hasText: legible(automatico) })).toHaveCount(0);
  await expect(await buscarEnLaBandeja(page, automatico, true)).toHaveCount(1);
});
