import { expect, test, type Locator, type Page, type Route } from '@playwright/test';

// La pantalla de Conversaciones con la API simulada (`simulado/servidor.mjs`): datos inventados, sin CRM ni bot.
// Se corre con `npm run test:pantalla` (ver el README). «en la computadora» y «en el celular» eligen el tamaño de pantalla.

const idDeChat = (n: number) => `aaaaaaaa-0000-4000-8000-${String(n).padStart(12, '0')}`;
const ENVIO = /\/api\/bandeja\/conversaciones\/[^/]+\/mensajes$/;

const fila = (p: Page, nombre: string) => p.locator('.cv-fila', { hasText: nombre }).first();
const cuenta = (p: Page, nombre: string) => p.locator('app-cuentas-chat .cuenta', { hasText: nombre });
const titulo = (p: Page) => p.locator('app-cabecera-chat .cv-hilo-titulo');
const encabezado = (p: Page) => p.locator('.barra h1');
const cuadro = (p: Page) => p.getByRole('textbox', { name: 'Mensaje', exact: true });
const buscador = (p: Page) => p.getByRole('searchbox');
const archivados = (p: Page) => p.getByRole('button', { name: /^Archivados/ });
const emojis = (p: Page) => p.locator('app-selector-emojis');
const opciones = async (p: Page) => (await p.getByRole('menuitem').allInnerTexts()).map((t) => t.trim());
const avisoBreve = (p: Page) => p.locator('app-aviso-breve.visible');

async function entrar(p: Page, ruta = '/conversaciones', numeros = 3): Promise<void> {
  await p.request.get(`/__reinicia?numeros=${numeros}`);
  await p.goto(ruta);
}
const enviados = async (p: Page) => (await (await p.request.get('/__enviados')).json()) as { chat: string; texto: string }[];

/** Lo que se mande a partir de ahora tarda en salir, o se corta sin que se sepa si llegó. */
async function alEnviar(p: Page, hacer: (r: Route) => Promise<void>): Promise<void> {
  await p.route(ENVIO, (r) => (r.request().method() === 'POST' ? hacer(r) : r.continue()));
}
const lento = (ms: number) => async (r: Route) => {
  await new Promise((listo) => setTimeout(listo, ms));
  await r.continue();
};

/** El dedo se queda puesto `ms` y se levanta donde estaba. */
async function mantenerPulsado(p: Page, donde: Locator, ms: number, mientras?: () => Promise<void>): Promise<void> {
  const caja = (await donde.boundingBox())!;
  const cdp = await p.context().newCDPSession(p);
  const punto = { x: caja.x + caja.width / 2, y: caja.y + caja.height / 2 };
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [punto] });
  await p.waitForTimeout(ms);
  await mientras?.();
  await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
}

test.describe('Conversaciones en la computadora', () => {
  test('con un mensaje saliendo se abre otro chat al instante, y cada texto llega a quien se le escribió', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await alEnviar(page, lento(1500));
    await fila(page, 'Marco Quispe').click();
    await cuadro(page).fill('Para Marco');
    await cuadro(page).press('Enter');
    await fila(page, 'Rosa Huamán').click();
    await expect(titulo(page)).toHaveText('Rosa Huamán', { timeout: 700 });
    await cuadro(page).fill('Para Rosa');
    await expect(fila(page, 'Marco Quispe')).toContainText('Enviando…');
    await expect.poll(() => enviados(page), { timeout: 8000 }).toEqual([{ chat: idDeChat(2), texto: 'Para Marco' }]);
    // Terminar el envío de antes no cambia de chat ni toca lo que se escribe.
    await expect(fila(page, 'Marco Quispe')).not.toContainText('Enviando…');
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await expect(cuadro(page)).toHaveValue('Para Rosa');
    await cuadro(page).press('Enter');
    await expect.poll(() => enviados(page), { timeout: 8000 }).toEqual([{ chat: idDeChat(2), texto: 'Para Marco' }, { chat: idDeChat(4), texto: 'Para Rosa' }]);
  });

  test('si no se sabe si llegó, se puede salir del chat y comprobarlo después sin mandarlo dos veces', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    const claves: (string | undefined)[] = [];
    await alEnviar(page, async (r) => {
      claves.push(r.request().headers()['idempotency-key']);
      await (claves.length === 1 ? r.abort() : r.continue());
    });
    await fila(page, 'Marco Quispe').click();
    await cuadro(page).fill('Hola, Marco');
    await cuadro(page).press('Enter');
    await expect(page.getByRole('button', { name: 'Comprobar' })).toBeVisible();
    await fila(page, 'Rosa Huamán').click();
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await expect(cuadro(page)).toBeEnabled();
    await expect(fila(page, 'Marco Quispe')).toContainText('No sabemos si llegó tu mensaje');
    await fila(page, 'Marco Quispe').click();
    await page.getByRole('button', { name: 'Comprobar' }).click();
    await expect(page.locator('.cv-mensajes')).toContainText('Hola, Marco');
    await expect(page.getByRole('button', { name: 'Comprobar' })).toHaveCount(0);
    expect(claves).toHaveLength(2);
    expect(claves[1]).toBe(claves[0]);
    await expect.poll(() => enviados(page)).toHaveLength(1);
    // Un rato después sigue siendo uno.
    await page.waitForTimeout(1000);
    expect(await enviados(page)).toHaveLength(1);
  });

  /** El chat del enlace se busca aparte de la lista: esa búsqueda tarda. */
  const enlaceLento = (p: Page, ms: number) => p.route(/\/api\/bandeja\/conversaciones\?.*limit=100/, lento(ms));

  test('al recargar, si se pulsa otro chat antes de que cargue el del enlace, ese se queda y lo escrito le llega a él', async ({ page }) => {
    await entrar(page, `/conversaciones?numero=todos&id=${idDeChat(4)}`);
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await enlaceLento(page, 1200);
    await page.reload();
    await fila(page, 'Marco Quispe').click();
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await cuadro(page).pressSequentially('Marco, tu entrada cuesta 120 soles', { delay: 60 });
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await cuadro(page).press('Enter');
    await expect.poll(() => enviados(page), { timeout: 8000 }).toEqual([{ chat: idDeChat(2), texto: 'Marco, tu entrada cuesta 120 soles' }]);
    await expect(page).toHaveURL(new RegExp(idDeChat(2)));
  });

  test('al recargar, si se pulsa otro WhatsApp antes de que cargue el chat del enlace, se queda ese', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(4)}`);
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await enlaceLento(page, 1500);
    await page.reload();
    await cuenta(page, 'Ventas').click();
    await page.waitForTimeout(2500);
    await expect(encabezado(page)).toHaveText('Ventas');
    await expect(titulo(page)).toHaveCount(0);
  });

  test('recargar con tres mensajes en camino no pierde ninguno: se comprueban y sale uno de cada', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await expect(cuadro(page)).toBeEnabled();
    await alEnviar(page, async (r) => {
      // El primero llega, pero la respuesta no alcanza a volver.
      await r.fetch();
      await new Promise((listo) => setTimeout(listo, 4000));
      await r.abort().catch(() => undefined);
    });
    for (const t of ['uno', 'dos', 'tres']) {
      await cuadro(page).fill(t);
      await cuadro(page).press('Enter');
    }
    await expect.poll(() => enviados(page)).toHaveLength(1);
    await page.reload();
    await page.unroute(ENVIO);
    await expect(page.locator('app-pendiente-chat')).toHaveCount(3);
    await expect(page.locator('app-responder')).toContainText('no sabemos si llegó');
    // Nada sale solo.
    await page.waitForTimeout(1500);
    expect(await enviados(page)).toHaveLength(1);
    await page.getByRole('button', { name: 'Comprobar' }).click();
    await expect.poll(async () => (await enviados(page)).map((x) => x.texto), { timeout: 12_000 }).toEqual(['uno', 'dos', 'tres']);
    await expect(page.locator('app-pendiente-chat')).toHaveCount(0);
    await expect(cuadro(page)).toBeEnabled();
    await page.reload();
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await expect(page.getByRole('button', { name: 'Comprobar' })).toHaveCount(0);
  });

  test('lo que quedó sin confirmar sigue ahí al ir a Contactos y volver', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await alEnviar(page, (r) => r.abort());
    await cuadro(page).fill('Antes de irme');
    await cuadro(page).press('Enter');
    // Quien usa el teclado sigue en su sitio: el foco pasa al botón que hay que pulsar.
    await expect(page.getByRole('button', { name: 'Comprobar' })).toBeFocused();
    await page.getByRole('button', { name: 'Menú del CRM' }).click();
    await page.locator('.lateral a', { hasText: 'Contactos' }).first().click();
    await expect(page).toHaveURL(/contactos/);
    await page.goBack();
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await expect(page.getByRole('button', { name: 'Comprobar' })).toBeVisible();
    await expect(page.locator('app-pendiente-chat')).toContainText('Antes de irme');
    expect(await enviados(page)).toHaveLength(0);
  });

  test('Escape cierra el menú del CRM o la ventana, nunca el chat de detrás', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await page.getByRole('button', { name: 'Menú del CRM' }).click();
    await page.keyboard.press('Escape');
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await page.getByRole('button', { name: 'Más opciones' }).click();
    await page.getByRole('menuitem', { name: 'Exportar a Excel' }).click();
    const ventana = page.getByRole('dialog', { name: 'Exportar a Excel' });
    await ventana.getByRole('heading').click();
    await page.keyboard.press('Escape');
    await expect(ventana).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
  });

  test('una foto guarda su sitio desde antes de cargar, y si falla la red se puede reintentar', async ({ page }) => {
    let falla = true;
    await page.route(/\/medio$/, async (r) => (falla ? r.fulfill({ status: 503, json: {} }) : lento(800)(r)));
    await entrar(page, '/conversaciones?numero=todos');
    await fila(page, 'Lucía Paredes').click();
    const roto = page.locator('.no-disponible').first();
    await expect(roto).toContainText('No se pudo cargar');
    await expect(page.getByText('Ya no está disponible')).toHaveCount(0);
    falla = false;
    await roto.getByRole('button', { name: 'Reintentar' }).click();
    const marco = page.locator('.ampliar').first();
    const antes = (await marco.boundingBox())!;
    expect(antes.height).toBeGreaterThan(200);
    await expect(page.locator('.miniatura.cargada')).toBeVisible();
    expect((await marco.boundingBox())!.height).toBe(antes.height);
  });

  test('el buscador y la lista dicen siempre lo mismo', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await expect(fila(page, 'Rosa Huamán')).toBeVisible();
    await buscador(page).pressSequentially('rosa');
    await page.getByRole('button', { name: 'No leídos' }).click();
    await expect(buscador(page)).toHaveValue('');
    await expect(fila(page, 'Lucía Paredes')).toBeVisible();
    await buscador(page).fill('rosa');
    await expect(page.locator('.cv-fila')).toHaveCount(1);
    await expect(fila(page, 'Rosa Huamán')).toBeVisible();
  });

  test('archivar avisa y «Deshacer» lo devuelve', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await fila(page, 'Marco Quispe').click({ button: 'right' });
    await page.getByRole('menuitem', { name: 'Archivar' }).click();
    await expect(avisoBreve(page)).toContainText('Chat archivado');
    await expect(fila(page, 'Marco Quispe')).toHaveCount(0);
    await avisoBreve(page).getByRole('button', { name: 'Deshacer' }).click();
    await expect(fila(page, 'Marco Quispe')).toBeVisible();
    await expect(avisoBreve(page)).toHaveCount(0);
  });

  test('el clic que cierra un menú no abre el chat de debajo', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await fila(page, 'Lucía Paredes').click({ button: 'right' });
    await expect(page.getByRole('menu')).toBeVisible();
    await fila(page, 'Gloria Apaza').click({ position: { x: 20, y: 20 } });
    await expect(page.getByRole('menu')).toHaveCount(0);
    await expect(titulo(page)).toHaveCount(0);
    await fila(page, 'Gloria Apaza').click();
    await expect(titulo(page)).toHaveText('Gloria Apaza');
  });

  test('las respuestas rápidas se eligen con el teclado y se cierran con Escape o con un clic fuera', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await cuadro(page).pressSequentially('/');
    const opciones = page.locator('.rapida');
    const segunda = (await opciones.nth(1).innerText()).trim();
    await cuadro(page).press('ArrowDown');
    await cuadro(page).press('Enter');
    await expect(cuadro(page)).toHaveValue(segunda);
    const rayo = page.locator('button.rapido');
    await rayo.click();
    await expect(opciones.first()).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(opciones).toHaveCount(0);
    await expect(rayo).toBeFocused();
    await rayo.click();
    await page.locator('.hilo').click();
    await expect(opciones).toHaveCount(0);
  });

  test('«Marcar resuelto» aguanta un doble clic, y «Que siga el bot» se puede deshacer', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    const franja = page.locator('app-turno-chat');
    await franja.getByRole('button', { name: 'Marcar resuelto' }).dblclick();
    await expect(page.getByRole('dialog', { name: '¿Marcar como resuelto?' })).toBeVisible();
    await page.getByRole('button', { name: 'Cancelar' }).click();
    await franja.getByRole('button', { name: 'Que siga el bot' }).click();
    await expect(franja).toContainText('Responde el bot');
    await expect(cuadro(page)).toBeFocused();
    await page.locator('.chat .aviso').getByRole('button', { name: 'Deshacer' }).click();
    await expect(franja).toContainText('Respondes tú');
  });

  test('los emojis se buscan en español y se ponen donde está el cursor', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await cuadro(page).fill('Hola Marco');
    await cuadro(page).evaluate((c: HTMLTextAreaElement) => c.setSelectionRange(4, 4));
    await page.getByRole('button', { name: 'Emojis', exact: true }).click();
    const buscarEmoji = page.getByRole('searchbox', { name: 'Buscar un emoji' });
    await expect(buscarEmoji).toBeFocused();
    await buscarEmoji.fill('corazón rojo');
    await buscarEmoji.press('Enter');
    await expect(cuadro(page)).toHaveValue('Hola❤️ Marco');
    // El panel sigue abierto; Escape cierra el panel, y otra vez, el chat.
    await expect(emojis(page)).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(emojis(page)).toHaveCount(0);
    await expect(cuadro(page)).toBeFocused();
    await cuadro(page).press('Enter');
    await expect.poll(() => enviados(page), { timeout: 8000 }).toEqual([{ chat: idDeChat(2), texto: 'Hola❤️ Marco' }]);
    // La próxima vez, el usado sale primero.
    await page.getByRole('button', { name: 'Emojis', exact: true }).click();
    await expect(emojis(page).locator('section').first()).toContainText('Recientes');
    await page.locator('.hilo').click();
    await expect(emojis(page)).toHaveCount(0);
  });

  test('con las flechas se recorren los emojis por renglones', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await page.getByRole('button', { name: 'Emojis', exact: true }).click();
    await expect(page.getByRole('searchbox', { name: 'Buscar un emoji' })).toBeFocused();
    await page.keyboard.press('ArrowDown');
    const enfocado = page.locator('[data-emoji]:focus');
    const primero = (await enfocado.boundingBox())!;
    await page.keyboard.press('ArrowDown');
    const debajo = (await enfocado.boundingBox())!;
    expect(debajo.x).toBe(primero.x);
    expect(debajo.y).toBeGreaterThan(primero.y);
    await page.keyboard.press('Enter');
    await expect(cuadro(page)).not.toHaveValue('');
  });

  test('Escape cierra la información del contacto y después el chat, sin perder lo escrito', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await fila(page, 'Marco Quispe').click();
    await cuadro(page).fill('A medias');
    await titulo(page).click();
    const ficha = page.locator('app-ficha-chat');
    await expect(ficha).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(ficha).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await page.keyboard.press('Escape');
    await expect(titulo(page)).toHaveCount(0);
    await expect(fila(page, 'Marco Quispe')).toBeFocused();
    await fila(page, 'Marco Quispe').click();
    await expect(cuadro(page)).toHaveValue('A medias');
  });

  test('después de leer «Ver resumen» se escribe sin pulsar el cuadro', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await fila(page, 'Carmen').click();
    const franja = page.locator('app-turno-chat');
    await franja.getByRole('button', { name: 'Ver resumen' }).click();
    await expect(franja.locator('.resumen')).toBeVisible();
    await page.keyboard.type('Hola, ya lo reviso');
    await expect(cuadro(page)).toHaveValue('Hola, ya lo reviso');
    await expect(franja.locator('.resumen')).toBeVisible();
  });

  test('los menús tienen el orden y los nombres de WhatsApp', async ({ page }) => {
    await entrar(page, '/conversaciones?numero=todos');
    await fila(page, 'Marco Quispe').click({ button: 'right' });
    await expect(page.getByRole('menu')).toBeVisible();
    expect(await opciones(page)).toEqual(['Archivar chat', 'Fijar chat', 'Marcar como no leído']);
    await page.keyboard.press('Escape');
    await fila(page, 'Marco Quispe').click();
    await page.getByRole('button', { name: 'Opciones del chat' }).click();
    await expect(page.getByRole('menu')).toBeVisible();
    expect((await opciones(page)).slice(0, 4)).toEqual(['Información del contacto', 'Fijar chat', 'Marcar como no leído', 'Archivar chat']);
    // Escape cierra el menú, no el chat.
    await page.keyboard.press('Escape');
    await expect(page.getByRole('menu')).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await page.getByRole('button', { name: 'Opciones del chat' }).click();
    await page.getByRole('menuitem', { name: 'Cerrar chat' }).click();
    await expect(titulo(page)).toHaveCount(0);
  });

  test('la barra del chat es blanca, el fondo tiene dibujos y enviar sale al escribir', async ({ page }) => {
    const fondo = page.waitForResponse(/fondo-chats\.svg/);
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    expect((await fondo).ok()).toBe(true);
    await expect(page.locator('app-cabecera-chat')).toHaveCSS('background-color', 'rgb(255, 255, 255)');
    const enviar = page.locator('button.enviar');
    await expect(enviar).toBeHidden();
    const antes = (await cuadro(page).boundingBox())!;
    await cuadro(page).fill('Hola');
    await expect(enviar).toBeVisible();
    // El texto no se mueve cuando aparece.
    expect((await cuadro(page).boundingBox())!.width).toBe(antes.width);
  });

  test('si algo no carga se dice qué fue y se puede reintentar', async ({ page }) => {
    let falla = true;
    await page.route(/numeros-whatsapp|\/api\/bandeja\/conversaciones\?/, (r) => (falla ? r.fulfill({ status: 503, json: { code: 'bandeja_no_disponible' } }) : r.continue()));
    await entrar(page);
    await expect(page.locator('.lista')).toContainText('No se pudieron cargar tus números.');
    await expect(page.locator('.lista')).toContainText('No se pudieron cargar los chats.');
    falla = false;
    await page.locator('.nota').getByRole('button', { name: 'Reintentar' }).click();
    await expect(fila(page, 'Rosa Huamán')).toBeVisible();
    await expect(cuenta(page, 'Ventas')).toBeVisible({ timeout: 8000 });
  });
});

test.describe('Conversaciones en el celular', () => {
  const atras = (p: Page) => p.evaluate(() => history.back());

  test('«atrás» recorre el camino al revés: chat, archivados, chats y WhatsApp', async ({ page }) => {
    await entrar(page);
    await cuenta(page, 'Eventos').tap();
    await expect(encabezado(page)).toHaveText('Eventos');
    await archivados(page).tap();
    await fila(page, 'Silvia Montes').tap();
    await expect(titulo(page)).toHaveText('Silvia Montes');
    await atras(page);
    await expect(page.locator('button.aparte')).toContainText('Archivados');
    await expect(fila(page, 'Silvia Montes')).toBeVisible();
    await atras(page);
    await expect(page.locator('button.aparte')).toHaveCount(0);
    await expect(fila(page, 'Rosa Huamán')).toBeVisible();
    await atras(page);
    await expect(cuenta(page, 'Ventas')).toBeVisible();
  });

  /** En un chat de Eventos, con todo cerrado encima. */
  async function enElChat(p: Page): Promise<void> {
    await entrar(p);
    await cuenta(p, 'Eventos').tap();
    await fila(p, 'Marco Quispe').tap();
    await expect(titulo(p)).toHaveText('Marco Quispe');
  }
  /** No sobra ninguna página: el siguiente «atrás» sale del chat, y el otro, a los WhatsApp. */
  async function salirDeDos(p: Page): Promise<void> {
    await p.waitForTimeout(200);
    await atras(p);
    await expect(titulo(p)).toHaveCount(0);
    await expect(encabezado(p)).toHaveText('Eventos');
    await atras(p);
    await expect(cuenta(p, 'Ventas')).toBeVisible();
  }

  test('emojis, «+» y respuestas rápidas, uno tras otro: «atrás» cierra lo que se ve y después sale del chat', async ({ page }) => {
    await enElChat(page);
    await page.getByRole('button', { name: 'Emojis', exact: true }).tap();
    await expect(emojis(page)).toBeVisible();
    await page.getByRole('button', { name: 'Agregar' }).tap();
    await page.getByRole('menuitem', { name: 'Respuestas rápidas' }).tap();
    await expect(page.locator('.rapida').first()).toBeVisible();
    await expect(emojis(page)).toHaveCount(0);
    await page.waitForTimeout(200);
    await atras(page);
    await expect(page.locator('.rapida')).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await salirDeDos(page);
  });

  test('de los emojis a la información del contacto y a las plantillas: ninguna página de más', async ({ page }) => {
    await enElChat(page);
    const ficha = page.locator('app-ficha-chat');
    await page.getByRole('button', { name: 'Emojis', exact: true }).tap();
    await expect(emojis(page)).toBeVisible();
    await titulo(page).tap();
    await expect(ficha).toBeVisible();
    await page.waitForTimeout(200);
    await atras(page);
    await expect(ficha).toHaveCount(0);
    await expect(emojis(page)).toHaveCount(0);
    await page.getByRole('button', { name: 'Agregar' }).tap();
    await page.getByRole('menuitem', { name: 'Plantilla' }).tap();
    const plantillas = page.getByRole('dialog', { name: 'Elige una plantilla' });
    await expect(plantillas).toBeVisible();
    await plantillas.getByRole('button', { name: 'Cerrar' }).first().tap();
    await expect(plantillas).toHaveCount(0);
    await salirDeDos(page);
  });

  test('al recargar con un panel abierto, «atrás» no pide un toque de más', async ({ page }) => {
    await enElChat(page);
    await page.getByRole('button', { name: 'Emojis', exact: true }).tap();
    await expect(emojis(page)).toBeVisible();
    await page.reload();
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await expect(emojis(page)).toHaveCount(0);
    await salirDeDos(page);
  });

  test('«Chats antiguos» suma una página: «atrás» y su botón vuelven a la misma lista', async ({ page }) => {
    await entrar(page);
    await cuenta(page, 'Eventos').tap();
    const antiguos = page.getByRole('heading', { name: 'Chats antiguos' });
    for (const volver of [() => atras(page), () => page.getByRole('button', { name: 'Chats', exact: true }).tap()]) {
      await page.getByRole('button', { name: 'Más opciones' }).tap();
      await page.getByRole('menuitem', { name: 'Chats antiguos' }).tap();
      await expect(antiguos).toBeVisible();
      await page.waitForTimeout(200);
      await volver();
      await expect(antiguos).toHaveCount(0);
      await expect(encabezado(page)).toHaveText('Eventos');
      await page.waitForTimeout(200);
    }
    await atras(page);
    await expect(cuenta(page, 'Ventas')).toBeVisible();
  });

  test('un filtro de «Más» ocupa una sola página, también si se cambia por otro', async ({ page }) => {
    await entrar(page);
    await cuenta(page, 'Eventos').tap();
    const aparte = page.locator('button.aparte');
    const elegir = async (nombre: string) => {
      await page.getByRole('button', { name: 'Más filtros' }).tap();
      await page.getByRole('menuitem', { name: nombre }).tap();
      await expect(aparte).toContainText(nombre);
      // La página del menú se quita un instante después.
      await page.waitForTimeout(200);
    };
    await elegir('Respondes tú');
    await aparte.tap();
    await expect(aparte).toHaveCount(0);
    await page.waitForTimeout(200);
    await elegir('Resueltos');
    await atras(page);
    await expect(page.locator('button.aparte')).toHaveCount(0);
    await expect(encabezado(page)).toHaveText('Eventos');
    await atras(page);
    await expect(cuenta(page, 'Ventas')).toBeVisible();
  });

  for (const [tamano, width, height] of [['celular acostado', 844, 390], ['tableta', 768, 1024]] as const) {
    test(`con el chat al lado de la lista (${tamano}), filtrar y buscar no dejan ningún «atrás» sin efecto`, async ({ page }) => {
      await page.setViewportSize({ width, height });
      await enElChat(page);
      const deVuelta = async () => {
        await archivados(page).tap();
        await expect(page.locator('button.aparte')).toContainText('Archivados');
        await page.locator('button.aparte').tap();
        await expect(page.locator('button.aparte')).toHaveCount(0);
        await buscador(page).fill('rosa');
        await expect(page).toHaveURL(/q=rosa/);
        await buscador(page).fill('');
        await expect(page).not.toHaveURL(/q=rosa/);
      };
      await deVuelta();
      await deVuelta();
      await salirDeDos(page);
      // Y la flecha de la lista llega a la primera.
      await cuenta(page, 'Eventos').tap();
      await fila(page, 'Marco Quispe').tap();
      await deVuelta();
      await page.getByRole('button', { name: 'Volver a tus WhatsApp' }).tap();
      await expect(cuenta(page, 'Ventas')).toBeVisible();
    });
  }

  test('del teclado a los emojis y de vuelta, el último mensaje sigue a la vista', async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 });
    await entrar(page);
    await cuenta(page, 'Eventos').tap();
    await fila(page, 'Carmen').tap();
    // El teclado tapa la página: solo se achica lo que queda a la vista.
    const teclado = (alto: number) => page.evaluate((h) => {
      const v = window.visualViewport!;
      Object.defineProperty(v, 'height', { configurable: true, get: () => h });
      v.dispatchEvent(new Event('resize'));
    }, alto);
    const falta = () => page.locator('.hilo').evaluate((h) => Math.round(h.scrollHeight - h.scrollTop - h.clientHeight));
    await cuadro(page).tap();
    await teclado(440);
    await cuadro(page).fill('Hola');
    await expect.poll(falta).toBeLessThan(5);
    await page.getByRole('button', { name: 'Emojis', exact: true }).tap();
    await page.waitForTimeout(150);
    await teclado(740);
    await expect(emojis(page)).toBeVisible();
    await page.waitForTimeout(400);
    expect(await falta()).toBeLessThan(5);
    await cuadro(page).tap();
    await teclado(440);
    await expect(emojis(page)).toHaveCount(0);
    await page.waitForTimeout(400);
    expect(await falta()).toBeLessThan(5);
  });

  test('con un solo número, «atrás» en una búsqueda vuelve a los chats y no se sale', async ({ page }) => {
    await entrar(page, '/conversaciones', 1);
    await expect(fila(page, 'Rosa Huamán')).toBeVisible();
    await buscador(page).fill('rosa');
    await expect(page.locator('.cv-fila')).toHaveCount(1);
    await expect(page).toHaveURL(/q=rosa/);
    await atras(page);
    await expect(buscador(page)).toHaveValue('');
    await expect(fila(page, 'Marco Quispe')).toBeVisible();
    await expect(page).toHaveURL(/\/conversaciones$/);
  });

  test('mantener pulsado abre las opciones con el dedo puesto; soltarlo no las cierra ni pulsa ninguna', async ({ page }) => {
    await entrar(page);
    await cuenta(page, 'Eventos').tap();
    const hoja = page.getByRole('menu');
    // El dedo queda sobre una opción de la hoja, que sube desde abajo.
    const abajo = page.locator('.cv-fila').nth(6);
    await mantenerPulsado(page, abajo, 750, () => expect(hoja).toBeVisible());
    await page.waitForTimeout(400);
    await expect(hoja).toBeVisible();
    await expect(avisoBreve(page)).toHaveCount(0);
    await page.getByRole('menuitem', { name: 'Archivar' }).tap();
    await expect(avisoBreve(page)).toContainText('Chat archivado');
  });

  test('de la información del contacto al chat de la misma persona en otro WhatsApp, y vuelta', async ({ page }) => {
    await entrar(page);
    await cuenta(page, 'Eventos').tap();
    await fila(page, 'Lucía Paredes').tap();
    await titulo(page).tap();
    const ficha = page.getByRole('dialog', { name: 'Información del contacto' });
    await expect(ficha).toBeVisible();
    await ficha.getByRole('button', { name: /Ventas/ }).tap();
    await expect(ficha).toHaveCount(0);
    await expect(page.locator('app-cabecera-chat')).toContainText('Ventas');
    await expect(page.locator('.cv-mensajes')).toContainText('¿Puedo pagar con Yape?');
    await atras(page);
    await expect(page.locator('app-cabecera-chat')).toContainText('Eventos');
    await expect(page.locator('.cv-mensajes')).toContainText('masterclass');
  });

  test('los emojis ocupan el sitio del teclado, y «atrás» los cierra sin salir del chat', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await cuadro(page).fill('Hola');
    await page.getByRole('button', { name: 'Emojis', exact: true }).tap();
    await emojis(page).locator('[data-emoji="👍"]').first().tap();
    await emojis(page).locator('[data-emoji="👏"]').first().tap();
    await expect(cuadro(page)).toHaveValue('Hola👍👏');
    // Sin el cursor en el cuadro, el celular no saca el teclado.
    await expect(cuadro(page)).not.toBeFocused();
    const panel = (await emojis(page).boundingBox())!;
    const caja = (await cuadro(page).boundingBox())!;
    expect(panel.y).toBeGreaterThanOrEqual(caja.y + caja.height);
    expect(panel.y + panel.height).toBeLessThanOrEqual(844);
    await atras(page);
    await expect(emojis(page)).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await page.getByRole('button', { name: 'Emojis', exact: true }).tap();
    await expect(emojis(page)).toBeVisible();
    await cuadro(page).tap();
    await expect(emojis(page)).toHaveCount(0);
  });

  test('lejos del final aparece un botón para bajar', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(4)}`);
    const bajar = page.getByRole('button', { name: 'Bajar al último mensaje' });
    const hilo = page.locator('.hilo');
    await expect(page.locator('.cv-mensajes')).toContainText('auditorio principal');
    await expect(bajar).toHaveCount(0);
    await hilo.evaluate((h) => { h.dispatchEvent(new Event('touchmove')); h.scrollTop = 800; });
    await bajar.tap();
    await expect.poll(() => hilo.evaluate((h) => h.scrollHeight - h.scrollTop - h.clientHeight)).toBeLessThan(5);
    await expect(bajar).toHaveCount(0);
  });

  test('sin internet se dice en el chat, y se quita al volver', async ({ page, context }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await context.setOffline(true);
    await expect(page.locator('.sin-red')).toContainText('Sin internet');
    await context.setOffline(false);
    await expect(page.locator('.sin-red')).toHaveCount(0, { timeout: 10_000 });
  });

  test('una foto se ve a pantalla completa y «atrás» la cierra sin salir del chat', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(1)}`);
    await page.getByRole('button', { name: 'Ver la imagen grande' }).tap();
    const foto = page.getByRole('dialog', { name: 'Foto' });
    await expect(foto).toBeVisible();
    expect(await foto.boundingBox()).toMatchObject({ x: 0, y: 0, width: 390, height: 844 });
    await atras(page);
    await expect(foto).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Lucía Paredes');
  });

  test('con muy poca altura, el cuadro y las respuestas rápidas siguen a la vista', async ({ page }) => {
    await entrar(page, `/conversaciones?id=${idDeChat(2)}`);
    await cuadro(page).tap();
    // Lo que queda a la vista con el teclado abierto en un celular pequeño.
    await page.setViewportSize({ width: 360, height: 320 });
    await cuadro(page).fill('/');
    await expect(page.locator('.rapida').first()).toBeVisible();
    const caja = (await cuadro(page).boundingBox())!;
    expect(caja.y).toBeGreaterThan(0);
    expect(caja.y + caja.height).toBeLessThanOrEqual(320);
  });
});
