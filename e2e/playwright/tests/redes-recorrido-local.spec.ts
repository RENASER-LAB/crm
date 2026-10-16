import { expect, request as contextos, test } from '@playwright/test';
import { createHmac } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import { entrarEnLaConsola } from './consola';

// Recorrido local COMPLETO de redes (spec 014, cierre): consola -> CRM real -> portero real -> bot real, con Meta
// falso (el CRM en `fake` y el portero con canales falsos). Lo levanta pila-redes.py; nada sale a internet.
//
//   1. conectar una cuenta de Instagram (modo fake) y encenderla;
//   2. crear una regla para «catálogo» con respuesta pública, mensaje privado y botón a WhatsApp;
//   3. una persona comenta «Catálogo!!! 😍»: webhook FIRMADO al portero;
//   4. el portero responde en público, entrega el DISPARO al bot y el bot ordena el DM (el portero lo envía);
//   5. el CRM recibe el contacto de red (con su etiqueta) y el Registro lo muestra con usuario y estado de cada pierna;
//   6. la Bandeja muestra la conversación con el chip de la red; se filtra por red en el servidor;
//   7. la persona escribe el código por WhatsApp, confirma «Sí» y queda vinculada: la ficha del contacto lo dice.

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'test-results/capturas';
mkdirSync(CAPTURAS, { recursive: true });
const PORTERO = process.env.E2E_PORTERO_URL!;
const CRM = process.env.E2E_CRM_URL!;
const BOT = process.env.E2E_API_URL!;
const SECRETO_IG = process.env.E2E_SECRETO_IG!;
const ID_IG = '17841400000000001';
const PERSONA = '90012345';
const USUARIO = 'rosa_ig';
const TELEFONO = `5198${Date.now().toString().slice(-7)}`;

test.use({ viewport: { width: 1366, height: 820 }, serviceWorkers: 'block' });

function firmado(carga: object): { cuerpo: string; cabeceras: Record<string, string> } {
  const cuerpo = JSON.stringify(carga);
  const firma = 'sha256=' + createHmac('sha256', SECRETO_IG).update(cuerpo).digest('hex');
  return { cuerpo, cabeceras: { 'content-type': 'application/json', 'x-hub-signature-256': firma } };
}

function comentario(id: string, texto: string) {
  return {
    object: 'instagram',
    eco: [],
    falso: [
      {
        evento_id: `instagram:${ID_IG}:${id}`, red: 'instagram', cuenta_externa: ID_IG, tipo: 'COMENTARIO',
        ocurrio_en: new Date().toISOString(), persona: { id_externo: PERSONA, usuario: USUARIO }, texto,
        comentario_id: id, publicacion: '18000000000000001', publicacion_origen: null, comentario_padre_id: null,
        mensaje_id: null, adjuntos: [], payload: null, respuesta_a_historia: null, mencion_historia: null, ref: null,
        marca: null,
      },
    ],
  };
}

async function hasta<T>(descripcion: string, f: () => Promise<T | null | undefined | false>, segundos = 90): Promise<T> {
  for (let i = 0; i < segundos * 2; i++) {
    const r = await f();
    if (r) return r;
    await new Promise((res) => setTimeout(res, 500));
  }
  throw new Error(`No pasó a tiempo: ${descripcion}`);
}

test('comentario -> regla -> respuesta pública y DM -> contacto de red -> Registro -> Bandeja -> vínculo', async ({ page, request }) => {
  test.setTimeout(420_000);
  page.on('pageerror', (e) => console.log('ERROR EN LA PÁGINA:', e.message));
  await entrarEnLaConsola(page);

  // ---- 1. conectar la cuenta y encenderla
  await page.goto('/redes');
  await page.getByRole('tab', { name: 'Automatizaciones' }).click();
  await expect(page.getByRole('heading', { name: 'Automatizaciones', level: 1 })).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/01-sin-cuentas.png` });
  await page.getByRole('button', { name: 'Ya tengo la clave' }).click();
  const form = page.locator('form.con-clave');
  await form.getByPlaceholder('renaser.pe').fill('renaser.pe');
  await form.locator('input[inputmode="numeric"]').fill(ID_IG);
  await form.locator('input[type="password"]').fill('IGAAclave-larga-de-prueba-e2e-0001');
  await form.getByRole('button', { name: 'Conectar la cuenta' }).click();
  await expect(page.getByText('@renaser.pe quedó conectada.')).toBeVisible();
  const interruptor = page.getByRole('switch', { name: 'Cuenta @renaser.pe' });
  await interruptor.click();
  await expect(page.getByText('Funciona').first()).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/02-cuenta-encendida.png` });

  // ---- 2. la regla
  await page.getByRole('button', { name: 'Reglas', exact: true }).click();
  await page.getByRole('button', { name: 'Crear la primera regla' }).click();
  const editor = page.locator('form.editor');
  await editor.locator('select').nth(0).selectOption({ label: 'Instagram · @renaser.pe' });
  await editor.getByLabel('Todas las publicaciones').check();
  await editor.getByLabel('Palabras (sepáralas con comas)').fill('catálogo, precio');
  await editor.getByLabel('No responder si dice (opcional)').fill('no quiero');
  await editor.getByLabel(/Respuestas \(una por renglón/).fill('¡Te lo enviamos por mensaje privado!');
  await editor.locator('textarea').nth(1).fill('Hola, gracias por escribirnos. Aquí tienes el catálogo de octubre.');
  await editor.getByPlaceholder('Ir a WhatsApp').fill('Ir a WhatsApp');
  await editor.getByLabel('Etiqueta (opcional)').fill('catalogo-e2e');
  await editor.getByLabel('Comentario de ejemplo').fill('CATÁLOGO!!');
  await editor.getByRole('button', { name: 'Probar' }).click();
  await page.screenshot({ path: `${CAPTURAS}/03-regla-simulada.png` });
  await editor.getByRole('button', { name: 'Crear regla' }).click();
  await expect(page.getByText('La regla quedó creada.')).toBeVisible();
  // La regla nace apagada: se enciende.
  await page.getByRole('switch', { name: /^Regla / }).click();
  await expect(page.getByText('Encendida').first()).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/04-regla-encendida.png` });

  // ---- 3. una persona comenta: webhook FIRMADO al portero (sin firma válida, 401)
  const mala = await request.post(`${PORTERO}/webhooks/instagram`, { data: comentario('c-sin-firma', 'catálogo'), headers: { 'x-hub-signature-256': 'sha256=00' } });
  expect(mala.status()).toBe(401);
  const w = firmado(comentario('c-e2e-1', 'Catálogo!!! 😍'));
  // El portero toma la cuenta del catálogo del CRM cada 60 s: mientras no la tenga, ignora el evento y se reintenta.
  await hasta('el portero guarda el comentario (ya conoce la cuenta)', async () => {
    const r = await request.post(`${PORTERO}/webhooks/instagram`, { data: w.cuerpo, headers: w.cabeceras });
    const j = await r.json();
    return r.ok() && (j.nuevos === 1 || j.ignorados === 1 && j.nuevos === 0 && (await hayInteraccion(request))) ? true : null;
  }, 150);

  // ---- 4/5. el contacto de red llega al CRM y el Registro lo cuenta con usuario y piernas
  const interaccion = await hasta('el Registro del CRM recibe la interacción con sus dos piernas enviadas', async () => {
    const lista = await interacciones(request);
    return lista.find((i) => i.usuario === USUARIO && i.piernaPublica === 'ENVIADA' && i.piernaPrivada === 'ENVIADA') ?? null;
  }, 150);
  expect(interaccion.resultado).toBe('COINCIDIO');
  // ---- Registro en la consola
  await page.getByRole('button', { name: 'Registro', exact: true }).click();
  await page.reload();
  await page.getByRole('tab', { name: 'Automatizaciones' }).click();
  await page.getByRole('button', { name: 'Registro', exact: true }).click();
  await expect(page.getByText(`@${USUARIO} · Comentario`)).toBeVisible();
  await expect(page.getByText('Respuesta pública publicada')).toBeVisible();
  await expect(page.getByText('Mensaje privado enviado')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/05-registro.png` });

  // repetir el comentario no duplica nada
  await request.post(`${PORTERO}/webhooks/instagram`, { data: w.cuerpo, headers: w.cabeceras });
  await new Promise((res) => setTimeout(res, 4000));
  const tras = await (await request.get(`${CRM}/api/admin/redes/automatizaciones/interacciones`)).json();
  expect((tras as { usuario?: string }[]).filter((i) => i.usuario === USUARIO).length).toBe(1);

  // ---- 6. la Bandeja: la conversación de Instagram, con chip de red; filtro en el servidor
  const fila = await hasta('la Bandeja muestra la conversación de Instagram (la consola del CRM recibe la cuenta en ≤ 60 s)', async () => {
    await page.goto('/conversaciones?pestana=bandeja&vista=todas');
    const f = page.locator('.cv-fila', { hasText: `Instagram · @${USUARIO}` });
    return (await f.count()) > 0 ? f : null;
  }, 150);
  await expect(fila.first()).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/06-bandeja-con-chip.png` });
  await page.getByLabel('Red', { exact: true }).selectOption('instagram');
  await expect(page.locator('.cv-fila')).toHaveCount(1);
  await page.getByLabel('Red', { exact: true }).selectOption('whatsapp');
  await expect(page.locator('.cv-fila', { hasText: 'Instagram' })).toHaveCount(0);
  await page.getByLabel('Red', { exact: true }).selectOption('');
  await page.locator('.cv-fila', { hasText: `@${USUARIO}` }).first().click();
  await expect(page.locator('.cv-hilo-titulo')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/07-conversacion-de-instagram.png` });

  // ---- 7. el vínculo: el DM trae el enlace a WhatsApp con el código; la persona lo escribe y confirma «Sí»
  const bot = await contextos.newContext({ baseURL: BOT });
  const sesion = await bot.post('/v1/sesion', { data: { login: process.env.E2E_USUARIO, password: process.env.E2E_CLAVE } });
  expect(sesion.status()).toBe(200);
  const cuentas = (await (await bot.get('/v1/cuentas')).json()) as { items: { account_id: string; cuenta_externa: string }[] };
  const wa = cuentas.items.find((c) => c.cuenta_externa === (process.env.E2E_CUENTA_EXTERNA ?? '111'))!.account_id;
  const mensajes = async (search: string) => {
    const l = (await (await bot.get('/v1/conversaciones', { params: { account_id: wa, canal: 'todos', search } })).json()) as { items: { conversation_id: string }[] };
    if (!l.items[0]) return [];
    return ((await (await bot.get(`/v1/conversaciones/${l.items[0].conversation_id}/mensajes`)).json()) as { items: { direction: string; content: { body?: string; buttons?: { id: string; title: string }[] } }[] }).items;
  };
  const dm = await hasta('el DM de Instagram con el enlace a WhatsApp', async () => {
    const m = (await mensajes(USUARIO)).find((x) => x.direction === 'SALIENTE' && /wa\.me/.test(x.content.body ?? ''));
    return m ?? null;
  }, 60);
  const token = /\(r:([0-9a-z]{8})\)/.exec(decodeURIComponent(dm.content.body!))![1];
  expect(dm.content.body).toContain('Ir a WhatsApp');

  const entrada = async (mensaje: Record<string, unknown>) => {
    const cuerpo = JSON.stringify({ object: 'whatsapp_business_account', entry: [{ changes: [{ field: 'messages', value: {
      metadata: { phone_number_id: process.env.E2E_CUENTA_EXTERNA ?? '111' },
      contacts: [{ profile: { name: 'Persona de prueba' }, wa_id: TELEFONO }],
      messages: [{ id: `wamid.e2e-redes-${Date.now()}-${Math.random()}`, from: TELEFONO, timestamp: String(Math.floor(Date.now() / 1000)), ...mensaje }],
    } }] }] });
    const firma = createHmac('sha256', process.env.E2E_SECRETO_META!).update(cuerpo, 'utf8').digest('hex');
    const r = await bot.post('/webhooks/whatsapp', { data: cuerpo, headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` } });
    expect(r.status()).toBe(200);
  };
  await entrada({ type: 'text', text: { body: `Hola, quiero inscribirme (r:${token})` } });
  const pregunta = await hasta('el bot pregunta «¿Eres @usuario de Instagram?»', async () =>
    (await mensajes(TELEFONO)).filter((x) => x.direction === 'SALIENTE').find((x) => (x.content.body ?? '').includes(`¿Eres @${USUARIO} de Instagram?`)) ?? null, 60);
  expect(pregunta.content.buttons?.map((b) => b.title)).toEqual(['Sí, soy yo', 'No']);
  // Aún no hay vínculo: el código por sí solo no une nada.
  expect(await vinculados(request)).toBe(0);
  await entrada({ type: 'interactive', interactive: { type: 'button_reply', button_reply: { id: 'vinculo:si', title: 'Sí, soy yo' } } });
  await hasta('el CRM registra el vínculo confirmado', async () => (await vinculados(request)) === 1, 60);

  // La conversación de WhatsApp ahora dice de qué red vino.
  await page.goto(`/conversaciones?pestana=bandeja&vista=todas&q=${TELEFONO}`);
  const filaWa = page.locator('.cv-fila').first();
  await expect(filaWa).toContainText('Instagram', { timeout: 30_000 });
  await page.screenshot({ path: `${CAPTURAS}/08-whatsapp-vinculado.png` });

  // La ficha del contacto muestra «De las redes».
  const lista = (await (await request.get(`${CRM}/api/admin/contactos`, { params: { q: TELEFONO.slice(-7) } })).json()) as { items?: { id: string }[]; content?: { id: string }[] };
  const id = (lista.items ?? lista.content ?? [])[0]?.id;
  if (id) {
    await page.goto(`/contactos/${id}`);
    await expect(page.getByText('De las redes')).toBeVisible();
    await page.screenshot({ path: `${CAPTURAS}/09-ficha-de-las-redes.png` });
  }
});

type Interaccion = { usuario?: string; piernaPublica?: string; piernaPrivada?: string; resultado: string };

async function interacciones(request: import('@playwright/test').APIRequestContext): Promise<Interaccion[]> {
  const r = await request.get(`${CRM}/api/admin/redes/automatizaciones/interacciones`);
  return r.ok() ? ((await r.json()) as Interaccion[]) : [];
}

async function hayInteraccion(request: import('@playwright/test').APIRequestContext): Promise<boolean> {
  return (await interacciones(request)).some((i) => i.usuario === USUARIO);
}

async function vinculados(request: import('@playwright/test').APIRequestContext): Promise<number> {
  const r = await request.get(`${CRM}/api/admin/redes/automatizaciones/medicion`);
  const m = (await r.json()) as { pasaronAWhatsapp: number };
  return m.pasaronAWhatsapp;
}
