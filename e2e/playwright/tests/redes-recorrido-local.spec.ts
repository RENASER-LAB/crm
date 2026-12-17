import { expect, request as contextos, test, type APIRequestContext } from '@playwright/test';
import { createHmac } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import { abrirFicha, abrirMasFiltros, entrarEnLaConsola } from './consola';

// Recorrido local COMPLETO de redes (spec 014, cierre): consola -> CRM real -> portero real -> bot real, con Meta
// falso (el CRM en `fake` y el portero con canales falsos). Lo levanta pila-redes.py; nada sale a internet.
//
//   1. conectar la cuenta de Instagram que ve el token de System User (modo fake: @renaser_ig) y encenderla;
//   2. crear una regla para «catálogo» con respuesta pública, mensaje privado y botón a WhatsApp;
//   3. una persona comenta «Catálogo!!! 😍»: webhook FIRMADO al portero;
//   4. el portero responde en público, entrega el DISPARO al bot y el bot ordena el DM (el portero lo envía);
//   5. el CRM recibe el contacto de red (con su etiqueta) y el Registro lo muestra con usuario y estado de cada pierna;
//   6. la Bandeja muestra la conversación con el chip de la red; se filtra por red en el servidor;
//   7. la persona escribe el código por WhatsApp, confirma «Sí» y queda vinculada: la ficha del contacto lo dice.
//
// Se puede repetir sobre la misma base: la persona, su usuario, los comentarios y el teléfono son propios de cada
// corrida, y al empezar se desconecta la cuenta (y se borran sus reglas) que dejó una corrida anterior. Meta falso
// solo tiene UNA cuenta de Instagram, así que reconectarla devuelve la misma fila del CRM.

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'test-results/capturas';
mkdirSync(CAPTURAS, { recursive: true });
const PORTERO = process.env.E2E_PORTERO_URL!;
const CRM = process.env.E2E_CRM_URL!;
const BOT = process.env.E2E_API_URL!;
const SECRETO_IG = process.env.E2E_SECRETO_IG!;
// La cuenta de Instagram que lista FalsoConexionMeta (modo fake del CRM) con cualquier token de System User.
const ID_IG = '17841400000000001';
const CUENTA_IG = 'renaser_ig';
const API = `${CRM}/api/admin/redes/automatizaciones`;
const CORRIDA = Date.now().toString(36);
const PERSONA = `900${Date.now().toString().slice(-9)}`;
const USUARIO = `rosa_ig_${CORRIDA}`;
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
  await sinLaCuentaDeOtraCorrida(request);
  const vinculadosAntes = await vinculados(request);
  await entrarEnLaConsola(page);

  // ---- 1. conectar la cuenta y encenderla
  await page.goto('/redes');
  await page.getByRole('tab', { name: 'Automatizaciones' }).click();
  await expect(page.getByRole('heading', { name: 'Automatizaciones', level: 1 })).toBeVisible();
  await expect(page.getByText('Todavía no hay cuentas conectadas')).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/01-sin-cuentas.png` });
  // Desde #26 hay un solo «Conectar» para Instagram y Facebook: la lista sale del token de System User. El CRM local no
  // tiene uno en el servidor, así que la consola pide pegarlo (en `fake` sirve cualquiera) y se elige la cuenta.
  await page.getByRole('button', { name: 'Conectar', exact: true }).click();
  const panel = page.getByRole('region', { name: 'Conectar una cuenta' });
  await expect(panel.getByRole('button', { name: 'Instagram', exact: true })).toHaveAttribute('aria-pressed', 'true');
  await expect(panel.getByRole('alert')).toContainText('Pega el token de System User');
  await panel.getByLabel('Token de System User').fill('token-system-user-e2e');
  await panel.getByRole('button', { name: 'Ver las cuentas' }).click();
  // La única cuenta libre queda elegida sola.
  await expect(panel.getByRole('radio', { name: new RegExp(`@${CUENTA_IG}`) })).toBeChecked();
  await panel.getByRole('button', { name: 'Conectar la cuenta' }).click();
  await expect(page.getByText(`@${CUENTA_IG} quedó conectada.`)).toBeVisible();
  // Nace apagada. Recién conectada todavía no tiene propósito (spec 016): al encenderla la consola avisa que no
  // contestará mensajes directos; los comentarios con regla sí, que es lo que recorre esta prueba.
  const interruptor = page.getByRole('switch', { name: `Cuenta @${CUENTA_IG}` });
  await expect(interruptor).toHaveAttribute('aria-checked', 'false');
  await interruptor.click();
  await expect(page.getByText('Esta cuenta todavía no sabe qué contestar.')).toBeVisible();
  await page.getByRole('button', { name: 'Encender sin contestar mensajes' }).click();
  await expect(page.getByText(`@${CUENTA_IG} quedó encendida.`)).toBeVisible();
  await expect(interruptor).toHaveAttribute('aria-checked', 'true');
  await expect(page.getByText('Funciona').first()).toBeVisible();
  await page.screenshot({ path: `${CAPTURAS}/02-cuenta-encendida.png` });

  // ---- 2. la regla
  await page.getByRole('button', { name: 'Reglas', exact: true }).click();
  await page.getByRole('button', { name: 'Crear la primera regla' }).click();
  const editor = page.locator('form.editor');
  await editor.locator('select').nth(0).selectOption({ label: `Instagram · @${CUENTA_IG}` });
  await editor.getByLabel('Todas las publicaciones').check();
  await editor.getByLabel('Palabras (sepáralas con comas)').fill('catálogo, precio');
  await editor.getByLabel('No responder si dice (opcional)').fill('no quiero');
  await editor.getByLabel(/Respuestas \(una por renglón/).fill('¡Te lo enviamos por mensaje privado!');
  await editor.locator('textarea').nth(1).fill('Hola, gracias por escribirnos. Aquí tienes el catálogo de octubre.');
  await editor.getByPlaceholder('Ir a WhatsApp').fill('Ir a WhatsApp');
  // Spec 016: la regla ofrece «la campaña de cada cuenta» (lo de siempre) y esta cuenta no tiene: contesta sin evento.
  await expect(editor.getByRole('radio', { name: /^La de cada cuenta/ })).toBeChecked();
  await expect(editor.getByRole('status', { name: 'Avisos sobre la campaña' })).toContainText(`En @${CUENTA_IG} no hay campaña`);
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
  // El portero toma las cuentas y reglas del catálogo del CRM cada 60 s. Mientras no conoce la cuenta, ignora el
  // comentario sin guardarlo (se manda el mismo otra vez). Si lo guarda con una copia vieja —la cuenta apagada o sin
  // la regla, p. ej. al repetir la prueba sobre la misma base—, el Registro lo cuenta como IGNORADO y la persona
  // comenta otra vez (otro id). Nunca hay dos comentarios en curso.
  let intento = 1;
  let w = firmado(comentario(`c-e2e-${CORRIDA}-${intento}`, 'Catálogo!!! 😍'));
  let guardados = 0;

  // ---- 4/5. el contacto de red llega al CRM y el Registro lo cuenta con usuario y piernas
  const interaccion = await hasta('la regla responde el comentario en público y en privado (Registro del CRM)', async () => {
    const mias = await interaccionesDe(request);
    const lista = mias.find((i) => i.resultado === 'COINCIDIO' && i.piernaPublica === 'ENVIADA' && i.piernaPrivada === 'ENVIADA');
    if (lista) return lista;
    // El comentario guardado todavía no llega al Registro, o la regla ya respondió y faltan los envíos: esperar.
    if (mias.length < guardados || mias.some((i) => i.resultado === 'COINCIDIO')) return null;
    if (guardados > 0) w = firmado(comentario(`c-e2e-${CORRIDA}-${++intento}`, 'Catálogo!!! 😍'));
    const r = await request.post(`${PORTERO}/webhooks/instagram`, { data: w.cuerpo, headers: w.cabeceras });
    expect(r.ok()).toBe(true);
    if ((await r.json()).nuevos === 1) guardados += 1;
    return null;
  }, 240);
  expect(interaccion.resultado).toBe('COINCIDIO');
  // ---- Registro en la consola: se busca a la persona
  await page.getByRole('button', { name: 'Registro', exact: true }).click();
  await page.reload();
  await page.getByRole('tab', { name: 'Automatizaciones' }).click();
  await page.getByRole('button', { name: 'Registro', exact: true }).click();
  // Se busca por la parte propia de la corrida: el CRM quita «_» y «%» de lo buscado (RepositorioRedes.resumenes), así
  // que «rosa_ig_…» completo hoy no encuentra nada.
  await page.getByLabel('Buscar por usuario o comentario').fill(CORRIDA);
  const movimiento = page.locator('li.fila[data-resultado="COINCIDIO"]', { hasText: `@${USUARIO} · Comentario` });
  await expect(movimiento).toBeVisible();
  await expect(movimiento).toContainText('Respuesta pública publicada');
  await expect(movimiento).toContainText('Mensaje privado enviado');
  await page.screenshot({ path: `${CAPTURAS}/05-registro.png` });

  // repetir el comentario no duplica nada
  const antes = (await interaccionesDe(request)).length;
  const repetido = await request.post(`${PORTERO}/webhooks/instagram`, { data: w.cuerpo, headers: w.cabeceras });
  expect((await repetido.json()).nuevos).toBe(0);
  await new Promise((res) => setTimeout(res, 4000));
  expect((await interaccionesDe(request)).length).toBe(antes);

  // ---- 6. la Bandeja: la conversación de Instagram, con chip de red; filtro en el servidor
  // Desde #30 la fila lleva el @ de la persona y el chip la red y NUESTRA cuenta («IG · @renaser_ig»).
  const fila = page.locator('.cv-fila', { hasText: `@${USUARIO}` });
  await hasta('la Bandeja muestra la conversación de Instagram (la consola del CRM recibe la cuenta en ≤ 60 s)', async () => {
    await page.goto('/conversaciones?pestana=bandeja&vista=todas');
    await page.locator('.cv-filas .cv-fila').first().waitFor({ timeout: 10_000 }).catch(() => undefined);
    return (await fila.count()) > 0;
  }, 150);
  await expect(fila).toHaveCount(1);
  await expect(fila).toContainText(`IG · @${CUENTA_IG}`);
  await page.screenshot({ path: `${CAPTURAS}/06-bandeja-con-chip.png` });
  await abrirMasFiltros(page);
  const red = page.getByLabel('Red', { exact: true });
  await red.selectOption('instagram');
  await expect(fila).toBeVisible();
  // Solo conversaciones de Instagram (en la base pueden quedar las de corridas anteriores).
  await expect(page.locator('.cv-fila').filter({ hasNotText: 'IG · ' })).toHaveCount(0);
  await page.getByLabel('Cuenta', { exact: true }).selectOption({ label: `@${CUENTA_IG}` });
  await expect(fila).toBeVisible();
  await expect(page.locator('.cv-fila').filter({ hasNotText: `IG · @${CUENTA_IG}` })).toHaveCount(0);
  await red.selectOption('whatsapp');
  await expect(page.locator('.cv-fila', { hasText: 'IG · ' })).toHaveCount(0);
  await expect(fila).toHaveCount(0);
  await red.selectOption('');
  await fila.click();
  await expect(page.locator('.cv-hilo-titulo')).toHaveText(`@${USUARIO}`);
  await page.screenshot({ path: `${CAPTURAS}/07-conversacion-de-instagram.png` });

  // ---- 7. el vínculo: el DM trae el enlace a WhatsApp con el código; la persona lo escribe y confirma «Sí»
  // Se lee por el proxy de la Bandeja del CRM: su credencial ve las cuentas de redes (la del operador de prueba, no).
  const bot = await contextos.newContext({ baseURL: BOT });
  type Mensaje = { direction: string; content: { body?: string; buttons?: { id: string; title: string }[] } };
  const mensajes = async (search: string): Promise<Mensaje[]> => {
    const l = (await (await request.get(`${CRM}/api/bandeja/conversaciones`, { params: { search, limit: '30' } })).json()) as { items?: { conversation_id: string }[] };
    if (!l.items?.[0]) return [];
    return ((await (await request.get(`${CRM}/api/bandeja/conversaciones/${l.items[0].conversation_id}/mensajes`)).json()) as { items: Mensaje[] }).items;
  };
  const dm = await hasta('el DM de Instagram de la regla', async () => {
    const m = (await mensajes(USUARIO)).find((x) => x.direction === 'SALIENTE' && (x.content.body ?? '').includes('Aquí tienes el catálogo de octubre.'));
    return m ?? null;
  }, 60);
  // El botón «Ir a WhatsApp» llega como texto con el enlace wa.me y el código (r:…). El portero solo lo arma si tiene
  // el número de WhatsApp (CONVERSATION_WHATSAPP_NUMERO, como en pila-redes.py y deploy/compose.yaml); sin él, el DM
  // sale sin botón y no hay vínculo posible.
  expect(dm.content.body, 'el DM trae el botón «Ir a WhatsApp» con el enlace wa.me (¿el portero tiene CONVERSATION_WHATSAPP_NUMERO?)').toMatch(/wa\.me/);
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
  expect(await vinculados(request)).toBe(vinculadosAntes);
  await entrada({ type: 'interactive', interactive: { type: 'button_reply', button_reply: { id: 'vinculo:si', title: 'Sí, soy yo' } } });
  await hasta('el CRM registra el vínculo confirmado', async () => (await vinculados(request)) === vinculadosAntes + 1, 60);

  // La conversación de WhatsApp ahora dice de qué red vino.
  await page.goto(`/conversaciones?pestana=bandeja&vista=todas&q=${TELEFONO}`);
  await page.locator('.cv-fila').first().click();
  await abrirFicha(page);
  // Sigue siendo una conversación de WhatsApp (se puede responder), pero dice de qué red vino.
  await expect(page.locator('.vino-de')).toContainText('Vino de un comentario en Instagram', { timeout: 30_000 });
  await expect(page.locator('app-responder .cerrada')).toHaveCount(0);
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

/** Lo que el Registro del CRM cuenta de la persona de esta corrida (se busca sin «_»: ver el paso del Registro). */
async function interaccionesDe(request: APIRequestContext): Promise<Interaccion[]> {
  const r = await request.get(`${API}/interacciones`, { params: { q: CORRIDA } });
  return r.ok() ? ((await r.json()) as Interaccion[]).filter((i) => i.usuario === USUARIO) : [];
}

/**
 * Deja la base como si la cuenta nunca se hubiera conectado: si una corrida anterior la dejó conectada, se borran sus
 * reglas y se desconecta (el CRM la deja como tombstone y el portero la apaga en ≤ 60 s).
 */
async function sinLaCuentaDeOtraCorrida(request: APIRequestContext): Promise<void> {
  const cuentas = (await (await request.get(`${API}/cuentas`)).json()) as { id: string; red: string; idExterno: string }[];
  for (const c of cuentas.filter((x) => x.red === 'INSTAGRAM' && x.idExterno === ID_IG)) {
    const reglas = (await (await request.get(`${API}/reglas`, { params: { cuenta: c.id } })).json()) as { id: string }[];
    for (const r of reglas) expect((await request.delete(`${API}/reglas/${r.id}`)).ok()).toBe(true);
    expect((await request.post(`${API}/cuentas/${c.id}/desconectar`)).ok()).toBe(true);
  }
}

async function vinculados(request: APIRequestContext): Promise<number> {
  const r = await request.get(`${API}/medicion`);
  const m = (await r.json()) as { pasaronAWhatsapp: number };
  return m.pasaronAWhatsapp;
}
