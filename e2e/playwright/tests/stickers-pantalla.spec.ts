import { expect, test, type Page } from '@playwright/test';

// Mandar, guardar y crear stickers desde el chat (spec 055), con la API simulada. Se corre con `npm run test:pantalla`.

const idDeChat = (n: number) => `aaaaaaaa-0000-4000-8000-${String(n).padStart(12, '0')}`;
const MARCO = idDeChat(2);
interface Enviado { chat: string; texto: string; archivo?: string }

const fila = (p: Page, nombre: string) => p.locator('.cv-fila', { hasText: nombre }).first();
const titulo = (p: Page) => p.locator('app-cabecera-chat .cv-hilo-titulo');
const cuadro = (p: Page) => p.getByRole('textbox', { name: 'Mensaje' });
const cara = (p: Page) => p.getByRole('button', { name: 'Emojis', exact: true });
const pestana = (p: Page, n: string) => p.getByRole('tab', { name: n });
const deLaColeccion = (p: Page) => p.locator('app-selector-stickers [data-sticker]');
const enElHilo = (p: Page, quien: 'el equipo' | 'la persona') => p.locator('.cv-mensajes').getByRole('button', { name: `Sticker enviado por ${quien}` });
const enCamino = (p: Page) => p.locator('app-archivo-en-camino');
const grande = (p: Page) => p.getByRole('dialog', { name: 'Sticker' });
const enviados = async (p: Page) => (await (await p.request.get('/__enviados')).json()) as Enviado[];
const modo = (p: Page, m: string) => p.request.get(`/__archivos?modo=${m}`);
const cargados = (p: Page) => expect.poll(() => deLaColeccion(p).locator('img').evaluateAll((x) => x.length > 0 && x.every((i) => (i as HTMLImageElement).naturalWidth === 512))).toBe(true);

async function entrar(p: Page, chat = 2): Promise<void> {
  await p.request.get('/__reinicia?numeros=3');
  await p.goto(`/conversaciones?numero=todos&id=${idDeChat(chat)}`);
  await expect(titulo(p)).toBeVisible();
}
async function abrir(p: Page): Promise<void> {
  await cara(p).click();
  await pestana(p, 'Stickers').click();
  await expect(deLaColeccion(p).first()).toBeVisible();
}
/** Una foto apaisada con medio lado transparente, como PNG. */
const foto = async (p: Page) => ({
  name: 'foto.png', mimeType: 'image/png',
  buffer: Buffer.from(await p.evaluate(() => {
    const l = document.createElement('canvas');
    [l.width, l.height] = [900, 450];
    const c = l.getContext('2d')!;
    c.fillStyle = '#d6456b';
    c.fillRect(0, 0, 900, 450);
    return l.toDataURL('image/png').split(',')[1];
  }), 'base64'),
});
/** Los puntos de una esquina y del centro del sticker que se enseña: su transparencia. */
const transparencia = (p: Page) => p.locator('app-crear-sticker .muestra img').evaluate(async (i: HTMLImageElement) => {
  await i.decode();
  const l = document.createElement('canvas');
  l.width = l.height = 512;
  const c = l.getContext('2d')!;
  c.drawImage(i, 0, 0);
  return { lados: [i.naturalWidth, i.naturalHeight], esquina: c.getImageData(5, 5, 1, 1).data[3], centro: c.getImageData(256, 256, 1, 1).data[3] };
});
async function elegirFoto(p: Page, archivo: { name: string; mimeType: string; buffer: Buffer }): Promise<void> {
  const [ventana] = await Promise.all([p.waitForEvent('filechooser'), p.getByRole('button', { name: 'Crear sticker' }).click()]);
  await ventana.setFiles(archivo);
}

test.describe('Stickers en la computadora', () => {
  test('tocar uno lo manda en el acto, el panel se cierra y el borrador se queda; la lista dice «Sticker» y sigue ahí al recargar', async ({ page }) => {
    await entrar(page);
    await cuadro(page).fill('A medio escribir');
    await abrir(page);
    await cargados(page);
    await deLaColeccion(page).nth(1).click();
    await expect(page.locator('.emojis')).toHaveCount(0);
    await expect(cuadro(page)).toBeFocused();
    await expect(cuadro(page)).toHaveValue('A medio escribir');
    await expect(enElHilo(page, 'el equipo')).toHaveCount(1);
    await expect.poll(() => enviados(page)).toMatchObject([{ chat: MARCO, texto: 'Sticker' }]);
    await expect(fila(page, 'Marco Quispe')).toContainText('Sticker');
    await expect(enCamino(page)).toHaveCount(0);
    await page.reload();
    await expect(enElHilo(page, 'el equipo').locator('img')).toHaveJSProperty('naturalWidth', 512);
    // Se abre donde se dejó, con el que se mandó arriba.
    await cara(page).click();
    await expect(pestana(page, 'Stickers')).toHaveAttribute('aria-selected', 'true');
    await expect(page.getByRole('region', { name: 'Recientes' }).locator('[data-sticker]')).toHaveCount(1);
    await expect(deLaColeccion(page)).toHaveCount(7);
  });

  test('un doble clic manda uno solo y no abre nada de lo que queda debajo', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    await deLaColeccion(page).first().dblclick();
    await expect.poll(() => enviados(page)).toHaveLength(1);
    await page.waitForTimeout(1200);
    expect(await enviados(page)).toHaveLength(1);
    await expect(page.locator('dialog[open]')).toHaveCount(0);
  });

  test('cambiar de chat mientras sale no cambia a quién le llega, y recargar no lo manda otra vez', async ({ page }) => {
    await entrar(page);
    await modo(page, 'lento');
    await abrir(page);
    await deLaColeccion(page).first().click();
    await expect(enCamino(page)).toHaveCount(1);
    await fila(page, 'Rosa Huamán').click();
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await expect(page.locator('.emojis')).toHaveCount(0);
    await expect(enCamino(page)).toHaveCount(0);
    await expect.poll(() => enviados(page), { timeout: 10_000 }).toMatchObject([{ chat: MARCO }]);

    await fila(page, 'Marco Quispe').click();
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await expect(enElHilo(page, 'el equipo')).toHaveCount(1);
    await abrir(page);
    await deLaColeccion(page).nth(2).click();
    await expect(enCamino(page)).toHaveCount(1);
    await page.reload();
    await expect(titulo(page)).toBeVisible();
    await page.waitForTimeout(3000);
    expect((await enviados(page)).length).toBeLessThanOrEqual(2);
    expect((await enviados(page)).every((x) => x.chat === MARCO)).toBe(true);
  });

  test('si se corta la red insiste y sale una vez; quitarlo de la colección mientras tanto no lo pierde', async ({ page }) => {
    await entrar(page);
    await modo(page, 'corta');
    await abrir(page);
    await deLaColeccion(page).first().click();
    await expect(enCamino(page)).toHaveCount(1);
    await cara(page).click();
    await page.getByRole('button', { name: 'Quitar', exact: true }).click();
    await page.getByRole('button', { name: 'Quitar el sticker 1' }).click();
    await expect(deLaColeccion(page)).toHaveCount(6);
    await modo(page, 'normal');
    await expect.poll(() => enviados(page), { timeout: 15_000 }).toHaveLength(1);
    await expect(enElHilo(page, 'el equipo').locator('img')).toHaveJSProperty('naturalWidth', 512);
    await page.waitForTimeout(1000);
    expect(await enviados(page)).toHaveLength(1);
  });

  test('con el bot anterior se explica y «Reintentar» lo manda; si WhatsApp no lo entrega, también', async ({ page }) => {
    await entrar(page);
    await modo(page, 'bot-sin-stickers');
    await abrir(page);
    await deLaColeccion(page).first().click();
    await expect(enCamino(page).getByRole('alert')).toContainText('El bot se está actualizando');
    expect(await enviados(page)).toEqual([]);
    await modo(page, 'falla');
    await enCamino(page).getByRole('button', { name: 'Reintentar' }).click();
    await expect.poll(() => enviados(page)).toHaveLength(1);
    const otra = page.locator('.cv-mensajes').getByRole('button', { name: 'Reintentar' });
    await expect(otra).toBeVisible({ timeout: 15_000 });
    await modo(page, 'normal');
    await otra.click();
    await expect.poll(() => enviados(page)).toHaveLength(2);
    expect(new Set((await enviados(page)).map((x) => x.archivo)).size).toBe(1);
  });

  test('uno que llega se guarda y se quita al tocarlo; guardado una vez, no se repite', async ({ page }) => {
    await entrar(page);
    await page.request.get('/__llega?i=1&sticker=sorpresa');
    await enElHilo(page, 'la persona').click({ timeout: 20_000 });
    await grande(page).getByRole('button', { name: 'Guardar sticker' }).click();
    await expect(grande(page).getByRole('button', { name: 'Quitar de tus stickers' })).toBeVisible();
    await grande(page).getByRole('button', { name: 'Cerrar' }).click();
    await cara(page).click();
    await pestana(page, 'Stickers').click();
    await expect(deLaColeccion(page)).toHaveCount(8);
    await page.keyboard.press('Escape');
    // Al volver a abrirlo ya sabe que está.
    await enElHilo(page, 'la persona').click();
    await grande(page).getByRole('button', { name: 'Quitar de tus stickers' }).click();
    await expect(grande(page).getByRole('button', { name: 'Guardar sticker' })).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(grande(page)).toHaveCount(0);
    await cara(page).click();
    await expect(deLaColeccion(page)).toHaveCount(7);
  });

  test('sin ninguno, el panel explica cómo guardarlos; crear uno enseña cómo queda, entero o recortado', async ({ page }) => {
    await entrar(page);
    await page.request.get('/__stickers');
    await cara(page).click();
    await pestana(page, 'Stickers').click();
    await expect(page.locator('app-selector-stickers')).toContainText('Mándalos desde tu celular al WhatsApp del CRM');
    await elegirFoto(page, await foto(page));
    const crear = page.getByRole('dialog', { name: 'Crear sticker' });
    await expect(crear.getByRole('img')).toBeVisible();
    // Apaisada: arriba y abajo queda transparente.
    expect(await transparencia(page)).toEqual({ lados: [512, 512], esquina: 0, centro: 255 });
    await crear.getByRole('radio', { name: 'Recortada' }).check();
    await expect.poll(() => transparencia(page)).toEqual({ lados: [512, 512], esquina: 255, centro: 255 });
    await crear.getByRole('button', { name: 'Guardar' }).click();
    await expect(crear).toHaveCount(0);
    await expect(deLaColeccion(page)).toHaveCount(1);
    await deLaColeccion(page).first().click();
    await expect.poll(() => enviados(page)).toHaveLength(1);
  });

  test('donde el navegador no sabe hacer WebP (Safari) se hace igual, sin pedir nada a otro servidor', async ({ page }) => {
    await page.addInitScript(() => {
      const de = HTMLCanvasElement.prototype.toBlob;
      HTMLCanvasElement.prototype.toBlob = function (cb, tipo, calidad) { return de.call(this, cb, tipo === 'image/webp' ? 'image/png' : tipo, calidad); };
    });
    const pedidos: string[] = [];
    page.on('request', (r) => pedidos.push(r.url()));
    await entrar(page);
    await abrir(page);
    await elegirFoto(page, await foto(page));
    await expect(page.locator('app-crear-sticker .muestra img')).toBeVisible();
    expect(await transparencia(page)).toEqual({ lados: [512, 512], esquina: 0, centro: 255 });
    expect(pedidos.some((u) => u.endsWith('/wasm/webp_enc.wasm'))).toBe(true);
    expect(pedidos.filter((u) => !/^(http:\/\/127\.0\.0\.1|blob:|data:)/.test(u))).toEqual([]);
    await page.getByRole('dialog', { name: 'Crear sticker' }).getByRole('button', { name: 'Guardar' }).click();
    await expect(deLaColeccion(page)).toHaveCount(8);
  });

  test('un archivo que no es una foto se dice y no se guarda; un sticker ya hecho, también animado, se guarda tal cual', async ({ page }) => {
    await entrar(page);
    await page.request.get('/__stickers');
    await cara(page).click();
    await pestana(page, 'Stickers').click();
    const crear = page.getByRole('dialog', { name: 'Crear sticker' });
    await elegirFoto(page, { name: 'roto.png', mimeType: 'image/png', buffer: Buffer.from('no soy una foto') });
    await expect(crear.getByRole('alert')).toContainText('No se pudo abrir esa foto');
    await expect(crear.getByRole('button', { name: 'Guardar' })).toHaveCount(0);
    await page.keyboard.press('Escape');
    await expect(crear).toHaveCount(0);
    await elegirFoto(page, { name: 'late.webp', mimeType: 'image/webp', buffer: (await import('node:fs')).readFileSync(`${__dirname}/../simulado/stickers/late.webp`) });
    await expect(crear).toContainText('Ya es un sticker');
    await crear.getByRole('button', { name: 'Guardar' }).click();
    await expect(deLaColeccion(page)).toHaveCount(1);
  });

  test('quitar se puede deshacer y vuelve a su sitio', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    const antes = await deLaColeccion(page).evaluateAll((x) => x.map((b) => (b as HTMLElement).dataset['sticker']));
    await page.getByRole('button', { name: 'Quitar', exact: true }).click();
    await page.getByRole('button', { name: 'Quitar el sticker 3' }).click();
    await expect(deLaColeccion(page)).toHaveCount(6);
    await page.getByRole('button', { name: 'Deshacer' }).click();
    await expect.poll(() => deLaColeccion(page).evaluateAll((x) => x.map((b) => (b as HTMLElement).dataset['sticker']))).toEqual(antes);
    expect(await enviados(page)).toEqual([]);
  });

  test('con el teclado: las flechas pasan de pestaña y recorren los stickers, Intro manda uno y Escape cierra', async ({ page }) => {
    await entrar(page);
    await cara(page).click();
    await pestana(page, 'Emojis').focus();
    await page.keyboard.press('ArrowRight');
    await expect(pestana(page, 'Stickers')).toHaveAttribute('aria-selected', 'true');
    await expect(page.locator('app-selector-stickers .lista')).toBeFocused();
    await page.keyboard.press('ArrowDown');
    await page.keyboard.press('ArrowRight');
    await expect(page.getByRole('button', { name: 'Sticker 2', exact: true })).toBeFocused();
    await page.keyboard.press('Enter');
    await expect.poll(() => enviados(page)).toHaveLength(1);
    await expect(cuadro(page)).toBeFocused();
    await cara(page).click();
    await page.keyboard.press('Escape');
    await expect(page.locator('.emojis')).toHaveCount(0);
  });

  test('en Instagram no hay pestaña, y con la ventana cerrada no hay panel', async ({ page }) => {
    await entrar(page, 10);
    await page.evaluate(() => localStorage.setItem('crm.chats.panel', 'stickers'));
    await page.reload();
    await cara(page).click();
    await expect(page.getByRole('searchbox', { name: 'Buscar un emoji' })).toBeVisible();
    await expect(page.getByRole('tab')).toHaveCount(0);
    await fila(page, 'Diego Salas').click();
    await expect(titulo(page)).toHaveText('Diego Salas');
    await expect(cara(page)).toHaveCount(0);
  });

  test('con el CRM lento, lo escrito después de un sticker llega después, y así se ve mientras sale', async ({ page }) => {
    await entrar(page);
    await modo(page, 'lento');
    await abrir(page);
    await deLaColeccion(page).first().click();
    await cuadro(page).fill('Te espero');
    await cuadro(page).press('Enter');
    const [sticker, texto] = [enCamino(page), page.locator('app-pendiente-chat', { hasText: 'Te espero' })];
    expect((await sticker.boundingBox())!.y).toBeLessThan((await texto.boundingBox())!.y);
    await expect.poll(async () => (await enviados(page)).map((x) => x.texto), { timeout: 10_000 }).toEqual(['Sticker', 'Te espero']);
  });

  test('quitar varios y pasar por los emojis: «Deshacer» los devuelve todos', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    const ids = () => deLaColeccion(page).evaluateAll((x) => x.map((b) => (b as HTMLElement).dataset['sticker']));
    const antes = await ids();
    await page.getByRole('button', { name: 'Quitar', exact: true }).click();
    for (const n of [2, 4, 1]) await page.getByRole('button', { name: `Quitar el sticker ${n}`, exact: true }).or(page.getByRole('button', { name: `Quitar el sticker ${n}, se mueve` })).click();
    await expect(deLaColeccion(page)).toHaveCount(4);
    await pestana(page, 'Emojis').click();
    await pestana(page, 'Stickers').click();
    await expect(page.locator('app-selector-stickers')).toContainText('3 stickers quitados');
    await page.getByRole('button', { name: 'Deshacer' }).click();
    await expect.poll(ids).toEqual(antes);
    await expect(page.getByRole('button', { name: 'Deshacer' })).toHaveCount(0);
  });

  test('al crear, el foco entra en el diálogo y Escape cierra solo el diálogo', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    await elegirFoto(page, await foto(page));
    const crear = page.getByRole('dialog', { name: 'Crear sticker' });
    await expect(crear.locator(':focus')).toHaveCount(1);
    await page.keyboard.press('Escape');
    await expect(crear).toHaveCount(0);
    await expect(page.locator('.emojis')).toBeVisible();
  });

  test('si el archivo no sirve se puede elegir otro ahí mismo; un GIF y uno repetido se avisan', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    const crear = page.getByRole('dialog', { name: 'Crear sticker' });
    const elegirOtra = async (archivo: { name: string; mimeType: string; buffer: Buffer }) => {
      const [ventana] = await Promise.all([page.waitForEvent('filechooser'), crear.getByRole('button', { name: 'Elegir otra' }).click()]);
      await ventana.setFiles(archivo);
    };
    // Dice que se mueve y que mide 256: no se puede rehacer aquí y el CRM no lo acepta.
    const late = (await import('node:fs')).readFileSync(`${__dirname}/../simulado/stickers/late.webp`);
    const chico = Buffer.from(late);
    for (const en of [24, 27]) chico.writeUIntLE(255, en, 3);
    await elegirFoto(page, { name: 'chico.webp', mimeType: 'image/webp', buffer: chico });
    await expect(crear.getByRole('alert')).toContainText('512 × 512');
    await expect(crear.locator('.muestra')).toHaveCount(0);
    expect((await page.request.post('/api/bandeja/stickers', { data: chico, headers: { 'content-type': 'image/webp' } })).status()).toBe(422);

    // Este lo descubre el CRM: también ofrece otra.
    await elegirOtra({ name: 'cortado.webp', mimeType: 'image/webp', buffer: late.subarray(0, late.length - 50) });
    await crear.getByRole('button', { name: 'Guardar' }).click();
    await expect(crear.getByRole('alert')).toBeVisible();
    await expect(crear.getByRole('button', { name: 'Elegir otra' })).toBeFocused();
    await elegirOtra({ name: 'a.gif', mimeType: 'image/gif', buffer: Buffer.from('R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7', 'base64') });
    await expect(crear.getByRole('img')).toBeVisible();
    await expect(crear.getByRole('alert')).toHaveCount(0);
    await expect(crear).toContainText('Un GIF queda quieto');
    await page.keyboard.press('Escape');

    await elegirFoto(page, { name: 'late.webp', mimeType: 'image/webp', buffer: late });
    await crear.getByRole('button', { name: 'Guardar' }).click();
    await expect(crear).toHaveCount(0);
    await expect(page.locator('app-selector-stickers')).toContainText('Ese sticker ya estaba guardado');
    await expect(deLaColeccion(page)).toHaveCount(7);
  });

  test('uno que no salió lleva un borde parejo', async ({ page }) => {
    await entrar(page);
    await modo(page, 'bot-sin-stickers');
    await abrir(page);
    await deLaColeccion(page).first().click();
    await expect(enCamino(page).getByRole('alert')).toBeVisible();
    const esquinas = await enCamino(page).locator('app-burbuja-chat').evaluate((e) => {
      const s = getComputedStyle(e);
      return [s.borderTopLeftRadius, s.borderTopRightRadius, s.borderBottomRightRadius, s.borderBottomLeftRadius];
    });
    expect(new Set(esquinas).size).toBe(1);
    expect(esquinas[0]).not.toBe('0px');
  });

  test('si una imagen no carga se dice, y tocarla la pide otra vez sin mandarla', async ({ page }) => {
    await entrar(page);
    let corta = true;
    await page.route('**/api/bandeja/stickers/*/medio', (r) => (corta ? r.abort() : r.continue()));
    await abrir(page);
    const rota = page.getByRole('button', { name: 'Sticker 1, sin cargar. Reintentar' });
    await expect(rota).toBeVisible();
    await expect(rota.locator('img')).toHaveCount(0);
    corta = false;
    await rota.click();
    await expect(deLaColeccion(page).first().locator('img')).toHaveJSProperty('naturalWidth', 512);
    await page.waitForTimeout(500);
    expect(await enviados(page)).toEqual([]);
    await expect(page.locator('.emojis')).toBeVisible();
  });

  test('en grande, mientras la imagen no llega dice que está cargando', async ({ page }) => {
    await entrar(page);
    await page.request.get('/__llega?i=1&sticker=sorpresa');
    await expect(enElHilo(page, 'la persona')).toBeVisible({ timeout: 20_000 });
    await page.evaluate(() => {
      // Al abrirlo se pide otra vez: la segunda tarda.
      const src = Object.getOwnPropertyDescriptor(HTMLImageElement.prototype, 'src')!;
      Object.defineProperty(HTMLImageElement.prototype, 'src', { ...src, set(v: string) { setTimeout(() => src.set!.call(this, v), 1500); } });
    });
    await enElHilo(page, 'la persona').click();
    await expect(grande(page).getByText('Cargando…')).toBeVisible();
    await expect(grande(page).getByRole('img')).toHaveJSProperty('naturalWidth', 512);
    await expect(grande(page).getByText('Cargando…')).toHaveCount(0);
  });

  test('para el lector de pantalla y el teclado: cada pestaña con su panel, los que se mueven, Inicio y Fin', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    for (const n of ['Stickers', 'Emojis']) {
      await pestana(page, n).click();
      const panel = page.getByRole('tabpanel', { name: n });
      await expect(panel).toBeVisible();
      expect(await panel.getAttribute('id')).toBe(await pestana(page, n).getAttribute('aria-controls'));
    }
    await pestana(page, 'Stickers').click();
    await expect(page.getByRole('button', { name: 'Sticker 3, se mueve' })).toBeVisible();
    await page.locator('app-selector-stickers .lista').focus();
    await page.keyboard.press('End');
    await expect(deLaColeccion(page).last()).toBeFocused();
    await page.keyboard.press('Home');
    await expect(deLaColeccion(page).first()).toBeFocused();
  });

  test('si no se sabe si llegó, no deja mandar otro hasta comprobarlo', async ({ page }) => {
    await entrar(page);
    await modo(page, 'duda');
    await abrir(page);
    await deLaColeccion(page).first().click();
    await expect.poll(() => enviados(page)).toHaveLength(1);
    await expect(page.locator('.cv-mensajes')).toContainText('No sabemos si llegó', { timeout: 15_000 });
    expect(await enviados(page)).toHaveLength(1);
  });
});

test.describe('Stickers en el celular', () => {
  test('el panel ocupa el sitio del teclado, un toque manda uno y se queda abierto; «atrás» lo cierra', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    await cargados(page);
    const [panel, escribir] = await Promise.all([page.locator('.emojis').boundingBox(), cuadro(page).boundingBox()]);
    expect(panel!.y).toBeGreaterThan(escribir!.y);
    expect(panel!.width).toBe(390);
    await deLaColeccion(page).first().tap();
    await deLaColeccion(page).first().tap();
    await expect.poll(() => enviados(page)).toHaveLength(1);
    await page.waitForTimeout(1000);
    expect(await enviados(page)).toHaveLength(1);
    await expect(page.locator('.emojis')).toBeVisible();
    await deLaColeccion(page).nth(2).tap();
    await expect.poll(() => enviados(page)).toHaveLength(2);
    await page.goBack();
    await expect(page.locator('.emojis')).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
  });

  test('tocar cinco distintos seguidos los manda todos y en orden; el mismo muy seguido, no', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    await cargados(page);
    const pedidos: string[] = [];
    page.on('request', (r) => { if (r.method() === 'POST' && r.url().endsWith('/archivos')) pedidos.push((r.postDataJSON() as { sticker_id: string }).sticker_id); });
    const cajas = await deLaColeccion(page).evaluateAll((x) => x.slice(0, 5).map((b) => { const c = b.getBoundingClientRect(); return { id: (b as HTMLElement).dataset['sticker'], x: c.x + 20, y: c.y + 20 }; }));
    for (const c of cajas) {
      await page.touchscreen.tap(c.x, c.y);
      await page.waitForTimeout(120);
    }
    await expect.poll(() => enviados(page), { timeout: 20_000 }).toHaveLength(5);
    expect(pedidos).toEqual(cajas.map((c) => c.id));
    // Un toque doble manda uno; pasado un momento, el mismo sale otra vez.
    for (const espera of [120, 500]) {
      await page.touchscreen.tap(cajas[0].x, cajas[0].y);
      await page.waitForTimeout(espera);
    }
    await page.touchscreen.tap(cajas[0].x, cajas[0].y);
    await expect.poll(() => enviados(page), { timeout: 10_000 }).toHaveLength(7);
    await page.waitForTimeout(1000);
    expect(await enviados(page)).toHaveLength(7);
  });

  test('con uno sin confirmar, el panel dice por qué no sale otro', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    let n = 0;
    await page.route('**/mensajes', async (r) => {
      if (r.request().method() !== 'POST' || n++) return r.continue();
      await r.fetch();
      await r.abort('connectionreset');
    });
    await deLaColeccion(page).first().tap();
    const aviso = page.locator('app-selector-stickers').getByRole('status').filter({ hasText: 'Pulsa «Comprobar»' });
    await expect(aviso).toBeVisible();
    await deLaColeccion(page).nth(2).tap();
    await page.waitForTimeout(500);
    expect(await enviados(page)).toHaveLength(1);
    await page.getByRole('button', { name: 'Comprobar' }).tap();
    await expect(aviso).toHaveCount(0);
    await deLaColeccion(page).nth(2).tap();
    await expect.poll(() => enviados(page)).toHaveLength(2);
  });

  test('al quitar, un toque doble quita uno, y el aviso no tapa ninguno', async ({ page }) => {
    await entrar(page);
    await abrir(page);
    await cargados(page);
    await page.getByRole('button', { name: 'Quitar', exact: true }).tap();
    await expect(page.locator('app-selector-stickers .cruz')).toHaveCount(7);
    const c = (await deLaColeccion(page).first().boundingBox())!;
    for (let i = 0; i < 2; i++) {
      await page.touchscreen.tap(c.x + 20, c.y + 20);
      await page.waitForTimeout(100);
    }
    await expect(deLaColeccion(page)).toHaveCount(6);
    await page.waitForTimeout(600);
    await page.touchscreen.tap(c.x + 20, c.y + 20);
    await expect(deLaColeccion(page)).toHaveCount(5);
    const [lista, aviso] = await Promise.all([page.locator('app-selector-stickers .lista').boundingBox(), page.locator('app-selector-stickers .pie').boundingBox()]);
    expect(lista!.y + lista!.height).toBeLessThanOrEqual(aviso!.y);
    await page.getByRole('button', { name: 'Deshacer' }).tap();
    await expect(deLaColeccion(page)).toHaveCount(7);
  });

  test('en pantalla dividida todo cabe', async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 340 });
    await entrar(page);
    await cuadro(page).fill('Un borrador largo que ocupa más de un renglón mientras elijo');
    await abrir(page);
    for (const x of [page.locator('.cambio'), cuadro(page)]) {
      const c = (await x.boundingBox())!;
      expect(c.y).toBeGreaterThanOrEqual(0);
      expect(c.y + c.height).toBeLessThanOrEqual(340);
    }
    expect((await page.locator('app-selector-stickers .lista').boundingBox())!.height).toBeGreaterThan(60);
  });

  test('mientras se busca un emoji las pestañas dejan su sitio al teclado, y vuelven al cerrar y abrir el panel', async ({ page }) => {
    await entrar(page);
    await cara(page).tap();
    await page.getByRole('searchbox', { name: 'Buscar un emoji' }).tap();
    await expect(page.getByRole('tab')).toHaveCount(0);
    await page.goBack();
    await expect(page.locator('.emojis')).toHaveCount(0);
    await cara(page).tap();
    await expect(pestana(page, 'Stickers')).toBeVisible();
  });

  test('echado, los stickers siguen a la vista y todo cabe', async ({ page }) => {
    await page.setViewportSize({ width: 844, height: 390 });
    await entrar(page);
    await abrir(page);
    await expect(deLaColeccion(page).first()).toBeInViewport();
    await expect(pestana(page, 'Emojis')).toBeInViewport();
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  });

  test('guardar uno que llegó y crear otro, con «atrás» que cierra lo de encima', async ({ page }) => {
    await entrar(page);
    await page.request.get('/__llega?i=1&sticker=sorpresa');
    await enElHilo(page, 'la persona').tap({ timeout: 20_000 });
    await grande(page).getByRole('button', { name: 'Guardar sticker' }).tap();
    await expect(grande(page).getByRole('button', { name: 'Quitar de tus stickers' })).toBeVisible();
    await page.goBack();
    await expect(grande(page)).toHaveCount(0);
    await abrir(page);
    await expect(deLaColeccion(page)).toHaveCount(8);
    await elegirFoto(page, await foto(page));
    await expect(page.locator('app-crear-sticker .muestra img')).toBeVisible();
    await page.goBack();
    await expect(page.getByRole('dialog', { name: 'Crear sticker' })).toHaveCount(0);
    await expect(deLaColeccion(page)).toHaveCount(8);
  });
});
