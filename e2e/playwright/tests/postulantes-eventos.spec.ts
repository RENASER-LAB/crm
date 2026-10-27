import { createHmac, randomBytes, randomInt, randomUUID } from 'node:crypto';
import { type APIRequestContext, expect, request, test } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, buscarEnLaBandeja, entrarEnLaConsola } from './consola';

// Postulantes hacia eventos (spec 014) contra el trabajo del harness: API y worker con
// CONVERSATION_EX_MODE=fake, motor y canal falsos, la cuenta renaser-demo (externa 111, en NUEVO), el CRM
// (E2E_CRM_URL) y la consola con la Bandeja (E2E_BASE_URL).
//
// Cada prueba hace de EX (llamadas firmadas a /v1/ex/*) y de Meta (mensajes entrantes firmados) con los secretos
// de desarrollo, con números y postulaciones propias de cada corrida. Se puede repetir sobre la misma base: al
// empezar se despublican los eventos que dejó una corrida anterior de este archivo, y el evento de esta corrida
// lleva su propio nombre.
//
// Las pruebas de vacante, etapas y resultados detectan la versión del contrato con EX con una llamada firmada a
// /v1/ex/resultados y comprueban lo que corresponde a la activa: con CONVERSATION_EX_VERSION=2 (el preview del
// harness), los hechos del EX simulado; con la 1 (la de producción), que esa información no está disponible y se
// ofrece el portal o una persona (AC-38). Ninguna se omite.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const SECRETO_EX = 'solo-desarrollo-ex-entrada';
const PREFIJO_EVENTO = 'Charla postulantes e2e';
const ELEGIR = 'Elige una opción en «Ver opciones» 👇';
const PERSONA = '¡Claro! 🙋 Ya le aviso al equipo: una persona te escribe por aquí lo antes posible.';
const PIDE_NOMBRE = 'Con gusto te ayudo a inscribirte. ¿Cómo te llamas? Escríbelo así: Me llamo Nombre Apellido.';
const INSCRITA = 'Tu inscripción quedó registrada. Pulsa un botón para recibir tu entrada.';
// Con CONVERSATION_EX_VERSION=1 (AC-38): vacante, etapas y resultado no se consultan; se ofrece el portal o una persona.
const SIN_V2 = 'Por ahora no puedo consultar por aquí los detalles de la vacante ni de sus etapas. Puedes verlos en el portal, en «Mis procesos», o pedir que te escriba una persona del equipo.';
const SIN_V2_RESULTADO = 'Por ahora no puedo confirmar por aquí el resultado de tu postulación. Revisa el portal, en «Mis procesos», o pide que te escriba una persona del equipo.';
const PORTAL_O_PERSONA = ['postulante:proceso', 'postulante:persona'];
const FILAS = [
  'postulante:proceso', 'postulante:vacante', 'postulante:etapas', 'postulante:eventos',
  'postulante:dudas', 'postulante:persona', 'postulante:baja',
];

type Opcion = { id: string; title: string; description?: string };
type Contenido = { type?: string; body?: string; buttons?: Opcion[]; rows?: Opcion[]; button_text?: string };
type Mensaje = { direction: 'ENTRANTE' | 'SALIENTE'; source: string; content: Contenido };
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

function firmaEx(ruta: string, cuerpo: string): Record<string, string> {
  const marca = Math.floor(Date.now() / 1000);
  const firma = createHmac('sha256', SECRETO_EX).update(`${marca}.${ruta}.${cuerpo}`, 'utf8').digest('hex');
  return { 'Content-Type': 'application/json', 'X-Renaser-Marca': String(marca), 'X-Renaser-Firma': firma };
}

class Bot {
  private constructor(readonly api: APIRequestContext, readonly accountId: string) {}

  static async abrir(): Promise<Bot> {
    const api = await request.newContext({ baseURL: variable('E2E_API_URL') });
    const sesion = await api.post('/v1/sesion', { data: { login: variable('E2E_USUARIO'), password: variable('E2E_CLAVE') } });
    expect(sesion.status(), await sesion.text()).toBe(200);
    const cuentas = (await (await api.get('/v1/cuentas')).json()) as { items: { account_id: string; cuenta_externa: string }[] };
    const cuenta = cuentas.items.find((item) => item.cuenta_externa === CUENTA_EXTERNA);
    expect(cuenta, `El operador no tiene la cuenta ${CUENTA_EXTERNA}`).toBeTruthy();
    return new Bot(api, cuenta!.account_id);
  }

  async ex(ruta: string, cuerpo: unknown) {
    const texto = JSON.stringify(cuerpo);
    return this.api.post(ruta, { data: texto, headers: firmaEx(ruta, texto) });
  }

  /** La versión del contrato con EX del bot (CONVERSATION_EX_VERSION): con la 1, /v1/ex/resultados responde
   * 404 ruta_no_disponible (AC-38); con la 2, un cuerpo vacío firmado no cumple el contrato (400 validacion). */
  async versionEx(): Promise<1 | 2> {
    const r = await this.ex('/v1/ex/resultados', {});
    const { code } = (await r.json()) as { code: string };
    expect([`${r.status()} ${code}`]).toEqual([expect.stringMatching(/^(404 ruta_no_disponible|400 validacion)$/)]);
    return r.status() === 400 ? 2 : 1;
  }

  async anunciar(numero: string, ref: string) {
    const r = await this.ex('/v1/ex/esperas', {
      telefono: `+${numero}`,
      postulacionRef: ref,
      caducaEn: new Date(Date.now() + 24 * 3600 * 1000).toISOString(),
      consentimiento: { tipo: 'WHATSAPP', version: '1.0', texto: 'Acepto que RENASER me escriba por WhatsApp sobre esta postulación.', aceptadoEn: new Date().toISOString() },
    });
    expect(r.status(), await r.text()).toBe(204);
  }

  async avisar(numero: string, ref: string, texto: string) {
    const r = await this.ex('/v1/ex/avisos', {
      avisoId: uuidv7(), telefono: `+${numero}`, postulacionRef: ref, tipo: 'POSTULACION_AVANZA',
      nombre: 'Ana', vacante: 'Vacante de prueba', texto,
    });
    expect(r.status(), await r.text()).toBe(202);
  }

  async escribir(numero: string, mensaje: Record<string, unknown>) {
    const cuerpo = JSON.stringify({
      object: 'whatsapp_business_account',
      entry: [{ changes: [{ field: 'messages', value: { metadata: { phone_number_id: CUENTA_EXTERNA }, messages: [{ id: `wamid.e2e-pe-${numero}-${uuidv7()}`, from: numero, timestamp: String(Math.floor(Date.now() / 1000)), ...mensaje }] } }] }],
    });
    const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
    const r = await this.api.post('/webhooks/whatsapp', { data: cuerpo, headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` } });
    expect(r.status(), await r.text()).toBe(200);
  }

  async conversacion(numero: string): Promise<{ conversation_id: string; state: string } | undefined> {
    for (const postulantes of ['solo', 'excluir']) {
      const r = await this.api.get('/v1/conversaciones', { params: { account_id: this.accountId, search: numero, postulantes } });
      const [item] = ((await r.json()) as Pagina<{ conversation_id: string; state: string }>).items;
      if (item) return item;
    }
    return undefined;
  }

  async salientes(numero: string): Promise<Mensaje[]> {
    const c = await this.conversacion(numero);
    if (!c) return [];
    const r = await this.api.get(`/v1/conversaciones/${c.conversation_id}/mensajes`, { params: { limit: '100' } });
    return ((await r.json()) as Pagina<Mensaje>).items.filter((m) => m.direction === 'SALIENTE');
  }

  /** Envía un mensaje y espera la respuesta del bot (sin contar los avisos de EX). */
  async turno(numero: string, mensaje: Record<string, unknown>): Promise<Contenido> {
    const antes = (await this.salientes(numero)).filter((m) => m.source !== 'POSTULACION').length;
    await this.escribir(numero, mensaje);
    let ultimo: Mensaje | undefined;
    await expect.poll(async () => {
      const respuestas = (await this.salientes(numero)).filter((m) => m.source !== 'POSTULACION');
      ultimo = respuestas.at(-1);
      return respuestas.length;
    }, { timeout: 45_000 }).toBeGreaterThan(antes);
    return ultimo!.content;
  }

  texto(numero: string, body: string) {
    return this.turno(numero, { type: 'text', text: { body } });
  }

  fila(numero: string, id: string, title = 'Opción') {
    return this.turno(numero, { type: 'interactive', interactive: { type: 'list_reply', list_reply: { id, title } } });
  }

  boton(numero: string, id: string, title = 'Botón') {
    return this.turno(numero, { type: 'interactive', interactive: { type: 'button_reply', button_reply: { id, title } } });
  }

  async vincular(numero: string, ...refs: string[]): Promise<Contenido> {
    for (const ref of refs) await this.anunciar(numero, ref);
    return this.texto(numero, 'Hola, escribo por mi postulación');
  }
}

/** Despublica los eventos de una corrida anterior de este archivo y publica uno nuevo con inscripción. */
async function eventoPublicado(crm: APIRequestContext): Promise<{ nombre: string; eventoId: string }> {
  for (const e of (await (await crm.get('/api/admin/eventos')).json()) as { id: string; nombre: string; publicado?: boolean }[]) {
    if ((e.nombre ?? '').includes(PREFIJO_EVENTO) && e.publicado !== false) {
      await crm.put(`/api/admin/eventos/${e.id}`, { data: { nombre: e.nombre, publicado: false } });
    }
  }
  // «A» delante: el menú de inscripción ordena por nombre y así queda entre los primeros.
  const nombre = `A ${PREFIJO_EVENTO} ${randomInt(1000, 9999)}`;
  const fecha = new Date(Date.now() + 25 * 86_400_000).toISOString().slice(0, 10);
  const alta = await crm.post('/api/admin/altas', {
    headers: { 'Idempotency-Key': randomUUID() },
    data: {
      evento: { nombre, quienDirige: 'Ana Torres' },
      campana: { dias: [{ fecha, inicio: '18:00', fin: '20:00' }], ciudad: 'Lima', sede: 'Sede ficticia', direccion: 'Av. Ficticia 123' },
      prepararConIA: false,
    },
  });
  expect(alta.status(), await alta.text()).toBe(201);
  const { eventoId } = (await alta.json()) as { eventoId: string };
  const publicar = await crm.put(`/api/admin/eventos/${eventoId}`, { data: { nombre, publicado: true, inscripcionWhatsapp: true } });
  expect(publicar.status(), await publicar.text()).toBe(200);
  return { nombre, eventoId };
}

let bot: Bot;
let crm: APIRequestContext;
let evento: { nombre: string; eventoId: string };

test.beforeAll(async () => {
  test.setTimeout(240_000);
  bot = await Bot.abrir();
  crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  evento = await eventoPublicado(crm);
  // El bot lee el feed del CRM cada minuto: una persona que no es postulante pregunta por el evento hasta que
  // el bot lo conoce.
  const sonda = numeroNuevo();
  await expect.poll(async () => {
    const respuesta = await bot.texto(sonda, evento.nombre);
    return respuesta.body ?? '';
  }, { timeout: 200_000, intervals: [15_000] }).toContain(evento.nombre);
});

test.afterAll(async () => {
  await bot?.api.dispose();
  await crm?.dispose();
});

test('la lista de postulante, los eventos y la inscripción completa con texto, sin novedades de por medio (AC-01, AC-05, AC-06, AC-11, AC-12, AC-13)', async () => {
  test.setTimeout(240_000);
  const numero = numeroNuevo();
  const otra = numeroNuevo();

  // Un vinculado recibe la bienvenida con la lista «Ver opciones» de siete filas.
  const bienvenida = await bot.vincular(numero, `e2e-pe-a-${numero}`);
  expect(bienvenida.body).toContain('👋 Ya estamos conectados.');
  expect(bienvenida.button_text).toBe('Ver opciones');
  expect(bienvenida.rows?.map((f) => f.id)).toEqual(FILAS);

  // «hola» da sus novedades con formato y la lista, sin modelo.
  const hola = await bot.texto(numero, 'hola');
  expect(hola.body).toMatch(/^\*Tu proceso en RENASER\* 💼\n\n📌 \*Vacante de prueba\*/);
  expect(hola.body).toContain(ELEGIR);
  expect(hola.body).not.toContain('último correo');

  // «📅 Eventos de RENASER» contesta lo mismo que «📅 Próximos eventos» a quien no es postulante.
  const eventos = await bot.fila(numero, 'postulante:eventos', '📅 Eventos de RENASER');
  const general = await bot.boton(otra, 'menu:eventos', '📅 Próximos eventos');
  expect(eventos.body).toBe(general.body);
  expect(eventos.buttons?.map((b) => b.id)).toEqual(['menu:eventos', 'menu:inscribir', 'menu:persona']);

  // «📝 Inscribirme» lleva a la inscripción y, a mitad del trámite, EX manda un aviso y una espera nueva.
  expect((await bot.boton(numero, 'menu:inscribir', '📝 Inscribirme')).body).toBe(PIDE_NOMBRE);
  await bot.avisar(numero, `e2e-pe-a-${numero}`, 'Te toca el siguiente paso de tu postulación.');
  await bot.anunciar(numero, `e2e-pe-b-${numero}`);

  // Su nombre sigue el trámite: ni novedades ni bienvenida de postulación.
  let oferta = await bot.texto(numero, 'Me llamo Rosa Prueba');
  expect(oferta.body ?? '').not.toContain('Tu proceso en RENASER');
  expect(oferta.body ?? '').not.toContain('Ya estamos conectados');
  const titulo = evento.nombre.slice(0, 19);
  const elegir = [...(oferta.buttons ?? []), ...(oferta.rows ?? [])].find((o) => o.id.startsWith('evento:') && o.title.startsWith(titulo.slice(0, 15)));
  if (elegir) oferta = await bot.boton(numero, elegir.id, elegir.title);
  const acepto = (oferta.buttons ?? []).find((b) => b.id.startsWith('inscribir:'));
  expect(acepto, `Esperaba el consentimiento de «${evento.nombre}»: ${oferta.body}`).toBeTruthy();
  expect(oferta.body).toContain(evento.nombre);
  const acuse = await bot.boton(numero, acepto!.id, acepto!.title);
  if (acuse.body !== INSCRITA) {
    await expect.poll(async () => (await bot.salientes(numero)).map((m) => m.content.body ?? ''), { timeout: 60_000 }).toContain(INSCRITA);
  }

  // Pedir su postulación explícitamente atiende la espera vigente (bienvenida con las dos) y vuelve al modo
  // postulación; después, sus novedades.
  const vuelta = await bot.texto(numero, '¿Cómo va mi postulación?');
  expect(vuelta.body).toContain('Ya estamos conectados');
  expect(vuelta.body?.split('📌 *Vacante de prueba*')).toHaveLength(3);
  const novedades = await bot.texto(numero, 'mi postulación');
  expect(novedades.body).toMatch(/^\*Tu proceso en RENASER\* 💼/);
});

test('«📋 Mi proceso» de un menú anterior vuelve del modo y «🙋 Hablar con alguien» espera a una persona en la Bandeja (AC-04, AC-11)', async ({ page }) => {
  test.setTimeout(120_000);
  const numero = numeroNuevo();
  await bot.vincular(numero, `e2e-pe-c-${numero}`);
  // Sale al flujo normal escribiendo «eventos»; lo siguiente lo atiende el flujo normal.
  expect((await bot.texto(numero, 'quiero ver los eventos')).buttons?.map((b) => b.id)).toEqual(['menu:eventos', 'menu:inscribir', 'menu:persona']);
  expect((await bot.texto(numero, 'menú')).body).toContain('Soy el asistente de RENASER');
  // Una fila de la lista anterior: vuelve a su proceso.
  expect((await bot.fila(numero, 'postulante:proceso', '📋 Mi proceso')).body).toMatch(/^\*Tu proceso en RENASER\*/);
  // «❓ Dudas del proceso» responde con la lista.
  expect((await bot.fila(numero, 'postulante:dudas', '❓ Dudas del proceso')).rows).toHaveLength(7);
  // Pedir una persona: pasa al equipo y aparece en la Bandeja sin el filtro de postulantes.
  expect((await bot.fila(numero, 'postulante:persona', '🙋 Hablar con alguien')).body).toBe(PERSONA);
  await expect.poll(async () => (await bot.conversacion(numero))?.state, { timeout: 30_000 }).toBe('PENDIENTE_HUMANO');
  await entrarEnLaConsola(page);
  await expect(await buscarEnLaBandeja(page, numero)).toHaveCount(1);
});

test('«me pasas con un asesor» pasa a una persona y «🔕 Dejar de recibir» es la misma baja que escribirla (AC-04, AC-09)', async () => {
  test.setTimeout(120_000);
  const conAsesor = numeroNuevo();
  await bot.vincular(conAsesor, `e2e-pe-d-${conAsesor}`);
  expect((await bot.texto(conAsesor, 'me pasas con un asesor')).body).toBe(PERSONA);

  const baja = numeroNuevo();
  const ref = `e2e-pe-e-${baja}`;
  await bot.vincular(baja, ref);
  const antes = (await bot.salientes(baja)).length;
  await bot.escribir(baja, { type: 'interactive', interactive: { type: 'list_reply', list_reply: { id: 'postulante:baja', title: '🔕 Dejar de recibir' } } });
  // Como con BAJA escrita: no contesta y un aviso posterior queda omitido.
  await bot.avisar(baja, ref, 'Aviso después de la baja');
  await new Promise((r) => setTimeout(r, 3_000));
  expect((await bot.salientes(baja)).length).toBe(antes);
});

// ------------------------------------------------------------------ vacante, etapas y resultados (contrato EX v2)

test.describe('vacante, etapas y resultados según el contrato EX activo', () => {
  let version: 1 | 2;
  test.beforeEach(async () => {
    version = await bot.versionEx();
  });

  test('horario, sueldo no publicado, cuéntame más y plazos de la prueba (AC-20, AC-21, AC-37, AC-41; con v1, AC-38)', async () => {
    test.setTimeout(120_000);
    const numero = numeroNuevo();
    await bot.vincular(numero, `e2e-pe-v-${numero}`);
    const horario = await bot.texto(numero, '¿qué horario tiene?');
    if (version === 1) {
      expect(horario.body).toBe(SIN_V2);
      expect(horario.buttons?.map((b) => b.id)).toEqual(PORTAL_O_PERSONA);
      expect((await bot.boton(numero, 'postulante:ingresar', 'Ver cómo ingresar')).body).toBe(SIN_V2);
      expect((await bot.fila(numero, 'postulante:vacante', '💼 Sobre la vacante')).body).toBe(SIN_V2);
      return;
    }
    expect(horario.body).toContain('*Vacante de prueba* 💼');
    expect(horario.body).toContain('🕘 *Horario*');
    expect(horario.body).not.toContain('Tu proceso en RENASER');
    const sueldo = await bot.texto(numero, '¿cuánto pagan?');
    expect(sueldo.body).toContain('aún no está publicado');
    expect(sueldo.buttons?.map((b) => b.id)).toContain('postulante:persona');
    const mas = await bot.texto(numero, 'cuéntame más de mi vacante');
    expect(mas.body).toContain('*Requisitos*');
    const plazos = await bot.texto(numero, '¿hasta cuándo tengo para hacer la prueba?');
    expect(plazos.body).toContain('(hora de Lima)');
    expect(plazos.body).toContain('*90 minutos*');
    const etapa = await bot.texto(numero, '¿qué tengo que hacer?');
    expect(etapa.buttons?.[0]?.id).toBe('postulante:ingresar');
    const ingreso = await bot.boton(numero, 'postulante:ingresar', 'Ver cómo ingresar');
    expect(ingreso.body).toMatch(/^\*Cómo ingresar a tu prueba\* 🔐\n\n👉 https:\/\//);
  });

  test('dos postulaciones con el mismo título: elegir una responde lo pendiente; una prueba vencida no se presenta abierta (AC-22, AC-23, AC-26; con v1, AC-38)', async () => {
    test.setTimeout(120_000);
    const numero = numeroNuevo();
    await bot.vincular(numero, `fx-mismo-titulo-1-${numero}`, `fx-mismo-titulo-2-${numero}`);
    const pregunta = await bot.texto(numero, '¿en qué etapa voy?');
    if (version === 1) {
      expect(pregunta.body).toBe(SIN_V2);
      expect(pregunta.buttons?.map((b) => b.id)).toEqual(PORTAL_O_PERSONA);
      expect((await bot.fila(numero, 'postulante:etapas', '🧭 Etapas del proceso')).body).toBe(SIN_V2);
      return;
    }
    expect(pregunta.body).toBe('¿Sobre cuál de tus postulaciones quieres saber?');
    const filas = pregunta.rows ?? [];
    expect(new Set(filas.map((f) => f.title))).toEqual(new Set(['Asistente Contable']));
    expect(new Set(filas.map((f) => f.description)).size).toBe(2);
    const segunda = filas.find((f) => f.id.includes('fx-mismo-titulo-2'))!;
    expect((await bot.fila(numero, segunda.id, segunda.title)).body).toContain('Estás en *Evaluación inicial*.');
    expect((await bot.texto(numero, '¿y el horario?')).body).toContain('Lunes a sábado, de 14:00 a 22:00.');
    const ajena = await bot.fila(numero, `postulante:sel:fx-vencida-${numeroNuevo()}`, 'Otra');
    expect(ajena.body).toBe('Esa postulación ya no está disponible por aquí.');

    const vencida = numeroNuevo();
    await bot.vincular(vencida, `fx-vencida-${vencida}`);
    const etapa = await bot.texto(vencida, '¿qué tengo que hacer?');
    expect(etapa.body).toContain('venció');
    expect((etapa.buttons ?? []).map((b) => b.id)).not.toContain('postulante:ingresar');
  });

  // Regresión de QA (hallazgo QA-014-01): con más de 9 postulaciones la lista de selección pagina y una postulación
  // elegida en la segunda página debe seguir siendo el contexto de la pregunta siguiente, como en la primera.
  test('más de 9 postulaciones: la lista pagina con «Ver más» y la elegida en la segunda página se conserva para «¿y el horario?» (AC-22, AC-34; con v1, AC-38)', async () => {
    test.setTimeout(120_000);
    const numero = numeroNuevo();
    const refs = Array.from({ length: 10 }, (_, i) => `e2e-pe-p${String(i + 1).padStart(2, '0')}-${numero}`);
    await bot.vincular(numero, ...refs);
    const pregunta = await bot.texto(numero, '¿en qué etapa voy?');
    if (version === 1) {
      expect(pregunta.body).toBe(SIN_V2);
      expect(pregunta.buttons?.map((b) => b.id)).toEqual(PORTAL_O_PERSONA);
      return;
    }
    expect(pregunta.body).toBe('¿Sobre cuál de tus postulaciones quieres saber?');
    const primera = pregunta.rows ?? [];
    // Hasta 10 filas: 9 postulaciones y «Ver más»; cada fila dentro de los límites de WhatsApp.
    expect(primera).toHaveLength(10);
    expect(primera.at(-1)?.id).toBe('postulante:mas');
    for (const fila of primera) {
      expect(fila.title.length).toBeLessThanOrEqual(24);
      expect((fila.description ?? '').length).toBeLessThanOrEqual(72);
    }
    const segunda = await bot.fila(numero, 'postulante:mas', 'Ver más');
    const ids = (segunda.rows ?? []).map((f) => f.id);
    expect(ids).not.toContain('postulante:mas');
    const ultima = (segunda.rows ?? []).find((f) => f.id.startsWith('postulante:sel:'));
    expect(ultima, `Esperaba la décima postulación en la segunda página: ${JSON.stringify(segunda)}`).toBeTruthy();
    expect(primera.map((f) => f.id)).not.toContain(ultima!.id);
    // Elegirla responde lo pendiente («¿en qué etapa voy?») sin pedir que lo repita.
    expect((await bot.fila(numero, ultima!.id, ultima!.title)).body).toContain('Estás en *Prueba del puesto*.');
    // «¿y el horario?» conserva esa selección (punto 34): responde el horario, no vuelve a pedir elegir.
    const horario = await bot.texto(numero, '¿y el horario?');
    expect(horario.body).not.toBe('¿Sobre cuál de tus postulaciones quieres saber?');
    expect(horario.body).toContain('🕘 *Horario*\nLunes a viernes, de 9:00 a 18:00.');
  });

  // Regresión de QA (hallazgo QA-014-02): una FAQ para postulantes que contradice un hecho vigente de EX no lo
  // reemplaza (punto 33). La FAQ es propia de la corrida (su palabra clave lleva el número) y se retira al terminar.
  test('una FAQ para postulantes que contradice el horario de EX no reemplaza el hecho de la postulación (AC-33; con v1, AC-38)', async () => {
    test.setTimeout(300_000);
    const numero = numeroNuevo();
    await bot.vincular(numero, `e2e-pe-f-${numero}`);
    if (version === 1) {
      expect((await bot.fila(numero, 'postulante:vacante', '💼 Sobre la vacante')).body).toBe(SIN_V2);
      return;
    }
    const clave = `e2eqa${numero}`;
    const alta = await crm.post('/api/admin/conocimiento/faq', {
      headers: { 'Idempotency-Key': uuidv7() },
      data: {
        pregunta: `¿Qué horario tiene la vacante? (e2e ${numero})`,
        palabras: [clave],
        respuesta: 'Todas las vacantes trabajan de 8:00 a 17:00 (e2e).',
        publico: 'POSTULANTES',
      },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    const { id } = (await alta.json()) as { id: string };
    try {
      // El bot lee el feed del CRM cada minuto.
      await expect.poll(async () => {
        const faqs = (await (await crm.get('/api/admin/conocimiento/faq')).json()) as { id: string; elBotLaConoce?: boolean }[];
        return faqs.find((f) => f.id === id)?.elBotLaConoce;
      }, { timeout: 200_000, intervals: [5_000] }).toBe(true);
      // Pregunta por el horario de SU vacante: manda el hecho de EX (contexto por defecto del EX simulado).
      const horario = await bot.texto(numero, `¿qué horario tiene mi vacante? ${clave}`);
      expect(horario.body).not.toContain('8:00 a 17:00');
      expect(horario.body).toContain('Lunes a viernes, de 9:00 a 18:00.');
    } finally {
      await crm.delete(`/api/admin/conocimiento/faq/${id}`);
    }
  });

  // Regresión de QA (hallazgo QA-014-03): una FAQ aprobada para postulantes sobre otro asunto del proceso (la entrevista)
  // que menciona una palabra de la ficha («presencial») no contradice ningún hecho de EX: se responde tal cual (punto 12,
  // AC-07), sin cambiarla por la modalidad de la vacante. La FAQ es propia de la corrida y se retira al terminar.
  test('una FAQ para postulantes sobre la entrevista que dice «presencial» se responde tal cual, sin la modalidad de la vacante (AC-07, AC-33)', async () => {
    test.setTimeout(300_000);
    const numero = numeroNuevo();
    await bot.vincular(numero, `e2e-pe-g-${numero}`);
    const clave = `e2eqa${numero}`;
    const respuesta = 'Las entrevistas son virtuales, por videollamada (e2e).';
    const alta = await crm.post('/api/admin/conocimiento/faq', {
      headers: { 'Idempotency-Key': uuidv7() },
      data: { pregunta: `¿La entrevista es presencial o virtual? (e2e ${numero})`, palabras: [clave], respuesta, publico: 'POSTULANTES' },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    const { id } = (await alta.json()) as { id: string };
    try {
      // El bot lee el feed del CRM cada minuto.
      await expect.poll(async () => {
        const faqs = (await (await crm.get('/api/admin/conocimiento/faq')).json()) as { id: string; elBotLaConoce?: boolean }[];
        return faqs.find((f) => f.id === id)?.elBotLaConoce;
      }, { timeout: 200_000, intervals: [5_000] }).toBe(true);
      const duda = await bot.texto(numero, `¿la entrevista es presencial? ${clave}`);
      expect(duda.body).not.toContain('*Modalidad*');
      expect(duda.body).toBe(`${respuesta}\n\n${ELEGIR}`);
    } finally {
      await crm.delete(`/api/admin/conocimiento/faq/${id}`);
    }
  });

  test('un descarte se avisa una sola vez y se puede seguir consultando la otra postulación activa (AC-27, AC-29, AC-31; con v1, AC-38)', async () => {
    test.setTimeout(120_000);
    const numero = numeroNuevo();
    const descartada = `fx-mismo-titulo-1-${numero}`;
    await bot.vincular(numero, descartada, `fx-mismo-titulo-2-${numero}`);
    const ocurrido = new Date(Date.now() - 60_000);
    const evento = {
      eventoId: uuidv7(), tipo: 'RESULTADO', telefono: `+${numero}`, postulacionRef: descartada, nombre: 'Ana',
      vacante: 'Asistente Contable', ocurridoEn: ocurrido.toISOString(),
      resultado: { tipo: 'NO_CONTINUA', fecha: ocurrido.toISOString(), revision: 1, explicacion: null, esCorreccion: false, consultableHasta: new Date(Date.now() + 29 * 86_400_000).toISOString() },
      aviso: { autorizado: true, caducaEn: new Date(Date.now() + 20 * 3600_000).toISOString() }, cierraVinculo: true,
    };
    if (version === 1) {
      // Sin el contrato v2 el evento no se acepta, no sale ningún aviso y el resultado no se afirma.
      const rechazo = await bot.ex('/v1/ex/resultados', evento);
      expect(rechazo.status()).toBe(404);
      expect((await rechazo.json()).code).toBe('ruta_no_disponible');
      const resultado = await bot.texto(numero, '¿me descartaron?');
      expect(resultado.body).toBe(SIN_V2_RESULTADO);
      expect(resultado.buttons?.map((b) => b.id)).toEqual(PORTAL_O_PERSONA);
      expect((await bot.salientes(numero)).filter((m) => m.source === 'POSTULACION')).toHaveLength(0);
      return;
    }
    for (let i = 0; i < 2; i++) expect((await bot.ex('/v1/ex/resultados', evento)).status()).toBe(202);
    await expect.poll(async () => (await bot.salientes(numero)).filter((m) => m.source === 'POSTULACION').length, { timeout: 20_000 }).toBe(1);
    const aviso = (await bot.salientes(numero)).find((m) => m.source === 'POSTULACION')!;
    expect(aviso.content).toEqual({ type: 'text', body: 'Gracias por tu interés en *Asistente Contable*. En esta ocasión tu postulación no continuará en el proceso.' });
    const proceso = await bot.fila(numero, 'postulante:proceso', '📋 Mi proceso');
    expect(proceso.body).toContain('En esta ocasión tu postulación no continuará en el proceso.');
    expect(proceso.body).toContain('Estás en *Evaluación inicial*');
  });
});
