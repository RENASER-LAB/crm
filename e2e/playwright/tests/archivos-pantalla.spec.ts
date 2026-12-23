import { expect, test, type Page } from '@playwright/test';

// Mandar fotos, videos, documentos y notas de voz desde el chat (spec 053), con la API simulada. Se corre con `npm run test:pantalla`.

const idDeChat = (n: number) => `aaaaaaaa-0000-4000-8000-${String(n).padStart(12, '0')}`;
const MARCO = idDeChat(2);
const ENVIO = /\/api\/bandeja\/conversaciones\/[^/]+\/mensajes$/;
interface Subido { id: string; chat: string; clase: string; tipo: string; nombre: string; bytes: number; ancho?: number; alto?: number; nota_de_voz: boolean; llegaron: number; subidas: number }
interface Enviado { chat: string; texto: string; archivo?: string; pie?: string }

const fila = (p: Page, nombre: string) => p.locator('.cv-fila', { hasText: nombre }).first();
const titulo = (p: Page) => p.locator('app-cabecera-chat .cv-hilo-titulo');
const vista = (p: Page) => p.getByRole('dialog', { name: /^Archivos para / });
const enCamino = (p: Page) => p.locator('app-archivo-en-camino');
const microfono = (p: Page) => p.getByRole('button', { name: 'Grabar una nota de voz' });
const enviados = async (p: Page) => (await (await p.request.get('/__enviados')).json()) as Enviado[];
const archivos = async (p: Page) => ((await (await p.request.get('/__archivos')).json()) as { archivos: Subido[] }).archivos;
const modo = (p: Page, m: string) => p.request.get(`/__archivos?modo=${m}`);

const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==', 'base64');
const foto = (name = 'entrada.png') => ({ name, mimeType: 'image/png', buffer: PNG });
const pdf = (name = 'Temario.pdf', bytes = 300_000) => ({ name, mimeType: 'application/pdf', buffer: Buffer.concat([Buffer.from('%PDF-1.4\n'), Buffer.alloc(bytes, 'x')]) });

async function entrar(p: Page, chat = 2): Promise<void> {
  await p.request.get('/__reinicia?numeros=3');
  await p.goto(`/conversaciones?numero=todos&id=${idDeChat(chat)}`);
  await expect(titulo(p)).toBeVisible();
}
async function elegir(p: Page, opcion: string, lista: { name: string; mimeType: string; buffer: Buffer }[]): Promise<void> {
  await p.getByRole('button', { name: 'Agregar', exact: true }).click();
  const [ventana] = await Promise.all([p.waitForEvent('filechooser'), p.getByRole('menuitem', { name: opcion }).click()]);
  await ventana.setFiles(lista);
}
const enviar = (p: Page) => vista(p).getByRole('button', { name: /^Enviar/ }).click();
/** Suelta o pega unos archivos, como los da el navegador. Dice si la página se quedó con el gesto. */
const darle = (p: Page, donde: string, tipo: 'dragover' | 'drop' | 'paste', nombres: string[], textos: Record<string, string> = {}) =>
  p.evaluate(({ donde, tipo, nombres, textos, png }) => {
    const datos = new DataTransfer();
    const bytes = Uint8Array.from(atob(png), (c) => c.charCodeAt(0));
    nombres.forEach((n) => datos.items.add(new File([bytes], n, { type: 'image/png' })));
    Object.entries(textos).forEach(([t, v]) => datos.setData(t, v));
    const e = tipo === 'paste' ? new ClipboardEvent('paste', { clipboardData: datos, bubbles: true, cancelable: true }) : new DragEvent(tipo, { dataTransfer: datos, bubbles: true, cancelable: true });
    document.querySelector(donde)!.dispatchEvent(e);
    return e.defaultPrevented;
  }, { donde, tipo, nombres, textos, png: PNG.toString('base64') });

test.describe('Archivos en la computadora', () => {
  test('se eligen, se ven antes de mandarlos, salen en orden y siguen ahí al recargar', async ({ page }) => {
    await entrar(page);
    await elegir(page, 'Fotos y videos', [foto('una.png'), foto('dos.png'), foto('tres.png')]);
    await expect(vista(page).getByRole('button', { name: /^Ver / })).toHaveCount(3);
    await vista(page).getByRole('textbox').fill('Así es el local');
    await vista(page).getByRole('button', { name: 'Quitar dos.png' }).click();
    // Nada sale hasta pulsar el botón verde.
    expect(await archivos(page)).toEqual([]);
    await enviar(page);
    await expect(vista(page)).toHaveCount(0);
    await expect.poll(() => enviados(page)).toHaveLength(2);
    const [a, b] = await enviados(page);
    expect(a).toMatchObject({ chat: MARCO, texto: 'Foto', pie: 'Así es el local' });
    expect(b).toMatchObject({ chat: MARCO, texto: 'Foto' });
    expect((await archivos(page)).map((x) => x.nombre)).toEqual(['una.png', 'tres.png']);
    await expect(fila(page, 'Marco Quispe')).toContainText('Foto');
    await expect(enCamino(page)).toHaveCount(0);

    await page.reload();
    const fotos = page.locator('.cv-mensajes img.miniatura');
    await expect(fotos).toHaveCount(2);
    await expect.poll(() => fotos.evaluateAll((x) => x.every((i) => (i as HTMLImageElement).naturalWidth > 0))).toBe(true);
    await expect(page.locator('.cv-mensajes')).toContainText('Así es el local');
  });

  test('la foto va sin marco, con la hora encima; con texto, el texto va pegado debajo', async ({ page }) => {
    await entrar(page);
    await elegir(page, 'Fotos y videos', [foto('una.png')]);
    await enviar(page);
    await elegir(page, 'Fotos y videos', [foto('dos.png')]);
    await vista(page).getByRole('textbox').fill('Así es el local');
    await enviar(page);
    await expect.poll(() => enviados(page)).toHaveLength(2);
    await expect(enCamino(page)).toHaveCount(0);
    const burbujas = page.locator('.cv-mensajes app-burbuja-chat:has(.miniatura)');
    await expect(burbujas).toHaveCount(2);
    const cajas = async (i: number) => Promise.all(['.miniatura', '.hora'].map((s) => burbujas.nth(i).locator(s).boundingBox()).concat(burbujas.nth(i).boundingBox()));
    const [foto1, hora1, burbuja1] = await cajas(0);
    expect(foto1).toEqual(burbuja1);
    expect(hora1!.y + hora1!.height).toBeLessThan(foto1!.y + foto1!.height);
    const [foto2, hora2, burbuja2] = await cajas(1);
    expect([foto2!.x, foto2!.y, foto2!.width]).toEqual([burbuja2!.x, burbuja2!.y, burbuja2!.width]);
    expect(hora2!.y).toBeGreaterThan(foto2!.y + foto2!.height);
  });

  test('cambiar de chat a mitad de la subida no cambia a quién le llega, y lo elegido en uno no aparece en otro', async ({ page }) => {
    await entrar(page);
    await modo(page, 'lento');
    await elegir(page, 'Documento', [pdf()]);
    await enviar(page);
    await expect(enCamino(page).getByRole('progressbar')).toBeAttached();
    await fila(page, 'Rosa Huamán').click();
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await expect(enCamino(page)).toHaveCount(0);
    await expect.poll(() => enviados(page), { timeout: 10_000 }).toMatchObject([{ chat: MARCO, texto: 'Temario.pdf' }]);

    await elegir(page, 'Fotos y videos', [foto()]);
    await expect(vista(page)).toBeVisible();
    await fila(page, 'Marco Quispe').click();
    await expect(titulo(page)).toHaveText('Marco Quispe');
    await expect(vista(page)).toHaveCount(0);
    await fila(page, 'Rosa Huamán').click();
    await expect(vista(page)).toBeVisible();
    expect(await enviados(page)).toHaveLength(1);
  });

  test('si la red se corta mientras sube, insiste sola y sale una sola vez', async ({ page }) => {
    await entrar(page);
    await modo(page, 'corta');
    await elegir(page, 'Documento', [pdf()]);
    await enviar(page);
    await expect.poll(async () => (await archivos(page))[0]?.subidas).toBeGreaterThan(0);
    await modo(page, 'normal');
    await expect.poll(() => enviados(page), { timeout: 15_000 }).toHaveLength(1);
    expect(await archivos(page)).toHaveLength(1);
    await page.waitForTimeout(1500);
    expect(await enviados(page)).toHaveLength(1);
  });

  test('si se pierde la respuesta del envío, se comprueba con la misma clave, también después de recargar', async ({ page }) => {
    await entrar(page);
    const claves: (string | undefined)[] = [];
    await page.route(ENVIO, async (r) => {
      if (r.request().method() !== 'POST') return r.continue();
      claves.push(r.request().headers()['idempotency-key']);
      if (claves.length > 1) return r.continue();
      // Llega, pero la respuesta no vuelve.
      await r.fetch();
      await r.abort();
    });
    await elegir(page, 'Fotos y videos', [foto()]);
    await enviar(page);
    await expect(page.getByRole('button', { name: 'Comprobar' })).toBeVisible();
    await page.reload();
    await expect(page.getByRole('button', { name: 'Comprobar' })).toBeVisible();
    await page.waitForTimeout(1000);
    expect(claves).toHaveLength(1);
    await page.getByRole('button', { name: 'Comprobar' }).click();
    await expect(page.getByRole('button', { name: 'Comprobar' })).toHaveCount(0);
    expect(claves).toEqual([claves[0], claves[0]]);
    expect(await enviados(page)).toHaveLength(1);
    await expect(page.locator('.cv-mensajes img.miniatura')).toHaveCount(1);
  });

  test('al recargar a mitad de la subida no se manda nada y se dice qué faltó', async ({ page }) => {
    await entrar(page);
    await modo(page, 'lento');
    await elegir(page, 'Documento', [pdf()]);
    await enviar(page);
    await expect(enCamino(page).getByRole('progressbar')).toBeAttached();
    // La vista previa quita su página del historial al cerrarse: recargar en ese instante cancelaría la recarga.
    await expect.poll(() => page.evaluate(() => !!history.state?.capa)).toBe(false);
    await page.reload();
    await expect(page.locator('app-responder')).toContainText('no se mandó: Temario.pdf');
    await page.waitForTimeout(2000);
    expect(await enviados(page)).toEqual([]);
  });

  test('se cancela mientras sube, y lo que no salió se reintenta con el mismo archivo', async ({ page }) => {
    await entrar(page);
    await modo(page, 'lento');
    await elegir(page, 'Documento', [pdf()]);
    await enviar(page);
    await page.getByRole('button', { name: 'Cancelar: Temario.pdf' }).click();
    await expect(enCamino(page)).toHaveCount(0);
    await expect.poll(() => archivos(page)).toEqual([]);

    await modo(page, 'bot-anterior');
    await elegir(page, 'Fotos y videos', [foto()]);
    await enviar(page);
    await expect(enCamino(page)).toContainText('El bot se está actualizando');
    await modo(page, 'falla');
    await enCamino(page).getByRole('button', { name: 'Reintentar' }).click();
    // Sale, pero WhatsApp no lo entrega: se reintenta desde el hilo sin elegirlo ni subirlo otra vez.
    const otraVez = page.locator('.cv-mensajes button.reintentar');
    await expect(otraVez).toBeVisible({ timeout: 20_000 });
    await modo(page, 'normal');
    await otraVez.click();
    await expect.poll(() => enviados(page)).toHaveLength(2);
    const [x] = await archivos(page);
    expect(x.subidas).toBe(1);
    expect((await enviados(page)).map((e) => e.archivo)).toEqual([x.id, x.id]);
  });

  test('lo que WhatsApp no acepta se dice antes de subir, por lo que es y no por su nombre', async ({ page }) => {
    await entrar(page);
    await elegir(page, 'Fotos y videos', [
      foto(), { name: 'clip.mov', mimeType: 'video/quicktime', buffer: Buffer.from('\0\0\0\x14ftypqt  \0\0\0\0qt  ', 'latin1') },
      { name: 'falsa.jpg', mimeType: 'image/jpeg', buffer: Buffer.from('<html><script>alert(1)</script></html>') },
      { name: 'dibujo.svg', mimeType: 'image/svg+xml', buffer: Buffer.from('<svg xmlns="http://www.w3.org/2000/svg"/>') },
    ]);
    const avisos = vista(page).getByRole('alert');
    for (const n of ['clip.mov', 'falsa.jpg', 'dibujo.svg']) await expect(avisos).toContainText(n);
    await expect(vista(page).getByRole('button', { name: /^Ver / })).toHaveCount(1);
    await vista(page).press('Escape');
    await expect(vista(page)).toHaveCount(0);

    await elegir(page, 'Documento', [{ name: 'conferencia.mp3', mimeType: 'audio/mpeg', buffer: Buffer.concat([Buffer.from('ID3'), Buffer.alloc(17 * 1024 * 1024)]) }]);
    await expect(page.locator('app-adjuntos-chat').getByRole('alert')).toContainText('16 MB');
    await elegir(page, 'Fotos y videos', Array.from({ length: 12 }, (_, i) => foto(`f${i}.png`)));
    await expect(vista(page).getByRole('alert')).toContainText('hasta 10 archivos');
    await expect(vista(page).getByRole('button', { name: /^Ver / })).toHaveCount(10);
    await expect(vista(page).getByRole('button', { name: 'Agregar otro archivo' })).toHaveCount(0);
    expect(await archivos(page)).toEqual([]);
  });

  test('una foto enorme se achica en el navegador antes de subir', async ({ page }) => {
    await entrar(page);
    const enorme = await page.evaluate(async () => {
      const c = new OffscreenCanvas(6000, 3000);
      const x = c.getContext('2d')!;
      for (let i = 0; i < 3000; i++) { x.fillStyle = `hsl(${i * 7} 80% 50%)`; x.fillRect((i * 97) % 6000, (i * 53) % 3000, 90, 60); }
      const b = new Uint8Array(await (await c.convertToBlob({ type: 'image/png' })).arrayBuffer());
      let t = ''; for (let i = 0; i < b.length; i += 8192) t += String.fromCharCode(...b.subarray(i, i + 8192));
      return btoa(t);
    });
    await elegir(page, 'Fotos y videos', [{ name: 'enorme.png', mimeType: 'image/png', buffer: Buffer.from(enorme, 'base64') }]);
    await enviar(page);
    await expect.poll(() => enviados(page)).toHaveLength(1);
    const [x] = await archivos(page);
    expect(x).toMatchObject({ tipo: 'image/jpeg', ancho: 4096, alto: 2048 });
    expect(x.bytes).toBeLessThanOrEqual(5 * 1024 * 1024);
    const llego = await (await page.request.get(`/__archivo?id=${x.id}`)).body();
    expect([...llego.subarray(0, 3)]).toEqual([0xff, 0xd8, 0xff]);
  });

  test('se arrastran encima del chat o se pegan; copiar de Word sigue pegando el texto', async ({ page }) => {
    await entrar(page);
    expect(await darle(page, '.chat', 'dragover', ['a.png'])).toBe(true);
    await expect(page.locator('.soltar')).toContainText('Suelta los archivos aquí');
    expect(await darle(page, '.chat', 'drop', ['a.png'])).toBe(true);
    await expect(vista(page).getByRole('button', { name: /^Ver / })).toHaveCount(1);
    expect(await darle(page, '.vista textarea', 'paste', ['b.png'])).toBe(true);
    await expect(vista(page).getByRole('button', { name: /^Ver / })).toHaveCount(2);
    await vista(page).press('Escape');
    expect(await darle(page, 'textarea[aria-label="Mensaje"]', 'paste', ['w.png'], { 'text/plain': 'Hola', 'text/html': '<b>Hola</b>' })).toBe(false);
    await expect(vista(page)).toHaveCount(0);
  });

  test('en Instagram no hay archivos ni micrófono, y soltar uno no saca del CRM', async ({ page }) => {
    await entrar(page, 10);
    await expect(titulo(page)).toHaveText('Lucía Torres');
    await expect(microfono(page)).toHaveCount(0);
    // Solo quedarían las respuestas rápidas, que tienen su propio botón: ni sale el «+».
    await expect(page.getByRole('button', { name: 'Agregar', exact: true })).toBeHidden();
    expect(await darle(page, '.chat', 'drop', ['a.png'])).toBe(true);
    await expect(vista(page)).toHaveCount(0);
  });

  test('pasadas las 24 horas no se puede: queda la plantilla', async ({ page }) => {
    await entrar(page, 8);
    await expect(microfono(page)).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Elegir plantilla' })).toBeVisible();
    expect(await darle(page, '.chat', 'drop', ['a.png'])).toBe(true);
    await expect(vista(page)).toHaveCount(0);
    // Si se cierran mientras se elige, lo dice el servidor.
    await entrar(page);
    await modo(page, 'ventana');
    await elegir(page, 'Fotos y videos', [foto()]);
    await enviar(page);
    // Se dice una sola vez, y en vez de «Reintentar», que volvería a fallar, se ofrece la plantilla.
    await enCamino(page).getByRole('button', { name: 'Elegir plantilla' }).click();
    await expect(page.getByRole('dialog', { name: 'Elige una plantilla' })).toBeVisible();
    expect((await page.locator('.chat').innerText()).match(/24 horas/g)).toHaveLength(1);
    await expect(enCamino(page).getByRole('button', { name: 'Reintentar' })).toHaveCount(0);
    expect(await enviados(page)).toEqual([]);
  });

  test('la vista previa dice a quién se manda, y «atrás» la cierra sin salir de la página', async ({ page }) => {
    await entrar(page);
    const paginas = () => page.evaluate(() => history.length);
    await elegir(page, 'Documento', [pdf()]);
    await expect(vista(page).locator('header')).toHaveText('Para Marco Quispe');
    await page.goBack();
    await expect(vista(page)).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    expect(new URL(page.url()).searchParams.get('id')).toBe(MARCO);

    // Se pasa a otro chat con la vista abierta y se cierra con la ✕: sin páginas de más ni saltos de chat.
    await elegir(page, 'Documento', [pdf()]);
    const antes = await paginas();
    await fila(page, 'Rosa Huamán').click();
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await page.waitForTimeout(400);
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    expect(new URL(page.url()).searchParams.get('id')).toBe(idDeChat(4));
    await fila(page, 'Marco Quispe').click();
    await vista(page).getByRole('button', { name: 'Cerrar sin mandar' }).click();
    await expect(vista(page)).toHaveCount(0);
    await page.waitForTimeout(400);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    expect(new URL(page.url()).searchParams.get('id')).toBe(MARCO);
    expect(await paginas()).toBe(antes);
    expect(await archivos(page)).toEqual([]);
  });

  test('un documento dice «Subiendo…» hasta que termina', async ({ page }) => {
    await entrar(page);
    await modo(page, 'lento');
    await elegir(page, 'Documento', [pdf()]);
    await enviar(page);
    await expect(enCamino(page)).toContainText('Subiendo…');
    await expect(enCamino(page)).not.toContainText('Descargar');
    await expect(page.locator('.cv-mensajes a.documento').last()).toContainText('Descargar', { timeout: 10_000 });
  });

  test('si no se sabe si llegó, se dice, y «Seguir sin esperar» suelta lo que espera sin mandarlo otra vez', async ({ page }) => {
    await entrar(page);
    await modo(page, 'duda');
    await elegir(page, 'Fotos y videos', [foto()]);
    await enviar(page);
    const seguir = page.locator('.cv-mensajes').getByRole('button', { name: 'Seguir sin esperar' });
    await expect(seguir).toBeVisible({ timeout: 10_000 });
    await page.getByRole('textbox', { name: 'Mensaje', exact: true }).fill('¿Te llegó?');
    await page.keyboard.press('Enter');
    await expect.poll(() => enviados(page)).toHaveLength(2);
    await page.getByRole('button', { name: 'Que siga el bot' }).click();
    await expect(page.locator('.chat .tira[role="alert"]')).toContainText('No sabemos si llegó la foto de las');
    await expect(page.locator('.chat .tira[role="alert"]')).not.toContainText('unos segundos');

    await seguir.click();
    const pregunta = page.getByRole('dialog', { name: '¿Seguir sin esperar?' });
    await expect(pregunta).toContainText('no se manda otra vez');
    await pregunta.getByRole('button', { name: 'Seguir sin esperar' }).click();
    await expect(seguir).toHaveCount(0);
    await expect(page.locator('.cv-mensajes li.saliente').last().locator('[data-entrega="entregado"]')).toHaveCount(1);
    expect(await enviados(page)).toHaveLength(2);
    await page.getByRole('button', { name: 'Que siga el bot' }).click();
    await expect(page.locator('.chat')).toContainText('Ahora responde el bot');
  });

  test('una nota de voz: se pausa, se escucha, se sigue y sale como OGG Opus de un canal', async ({ page }) => {
    await entrar(page);
    await microfono(page).click();
    const voz = page.getByRole('group', { name: 'Nota de voz' });
    await expect(voz.getByRole('timer')).toHaveText('0:02', { timeout: 6000 });
    // Se ve lo que se oye.
    expect(await voz.locator('.onda i').evaluateAll((x) => Math.max(...x.map((i) => (i as HTMLElement).offsetHeight)))).toBeGreaterThan(10);
    await voz.getByRole('button', { name: 'Pausar' }).click();
    await voz.getByRole('button', { name: 'Escuchar lo grabado' }).click();
    await expect(voz.getByRole('button', { name: 'Dejar de escuchar' })).toBeVisible();
    await voz.getByRole('button', { name: 'Seguir grabando' }).click();
    await expect(voz.getByRole('timer')).toHaveText('0:03', { timeout: 6000 });
    await voz.getByRole('button', { name: 'Enviar la nota de voz' }).click();
    await expect.poll(() => enviados(page)).toMatchObject([{ chat: MARCO, texto: 'Nota de voz' }]);
    const [x] = await archivos(page);
    expect(x).toMatchObject({ clase: 'audio', tipo: 'audio/ogg', nota_de_voz: true });
    const ogg = await (await page.request.get(`/__archivo?id=${x.id}`)).body();
    expect(ogg.subarray(0, 4).toString()).toBe('OggS');
    const cabeza = ogg.indexOf('OpusHead');
    expect(cabeza).toBe(28);
    expect(ogg[cabeza + 9]).toBe(1);
    await expect(page.locator('.cv-mensajes app-nota-de-voz')).toHaveCount(1);
    await expect(fila(page, 'Marco Quispe')).toContainText('Nota de voz');
  });

  test('«atrás» mientras se graba no sale de la página ni pierde la nota: la pausa y pregunta', async ({ page }) => {
    await entrar(page);
    await microfono(page).click();
    const tiempo = page.getByRole('timer');
    await expect(tiempo).toHaveText('0:02', { timeout: 6000 });
    const pregunta = page.getByRole('dialog', { name: '¿Borrar la nota de voz?' });
    // Las veces que haga falta, también con la pregunta ya abierta.
    for (let i = 0; i < 3; i++) {
      await page.goBack();
      await expect(pregunta).toBeVisible();
      await expect(titulo(page)).toHaveText('Marco Quispe');
      expect(new URL(page.url()).searchParams.get('id')).toBe(MARCO);
    }
    await page.keyboard.press('Escape');
    await expect(pregunta).toHaveCount(0);
    await expect(tiempo).toHaveText('0:02');
    await page.getByRole('button', { name: 'Seguir grabando' }).click();
    await expect(tiempo).toHaveText('0:03', { timeout: 6000 });
    await page.goBack();
    await pregunta.getByRole('button', { name: 'Conservar' }).click();
    await page.getByRole('button', { name: 'Enviar la nota de voz' }).click();
    await expect.poll(() => enviados(page)).toMatchObject([{ chat: MARCO, texto: 'Nota de voz' }]);
    await page.waitForTimeout(400);
    await expect(titulo(page)).toHaveText('Marco Quispe');

    // Y se puede borrar.
    await microfono(page).click();
    await expect(tiempo).toHaveText('0:01', { timeout: 6000 });
    await page.goBack();
    await pregunta.getByRole('button', { name: 'Borrar', exact: true }).click();
    await expect(tiempo).toHaveCount(0);
    await page.waitForTimeout(400);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    expect(new URL(page.url()).searchParams.get('id')).toBe(MARCO);
    expect(await enviados(page)).toHaveLength(1);
  });

  test('salir del chat mientras se graba no manda nada y apaga el micrófono', async ({ page }) => {
    await page.addInitScript(() => {
      const pedir = navigator.mediaDevices.getUserMedia.bind(navigator.mediaDevices);
      navigator.mediaDevices.getUserMedia = async (c) => ((window as unknown as { mic: MediaStream }).mic = await pedir(c));
    });
    const vivo = () => page.evaluate(() => (window as unknown as { mic: MediaStream }).mic.getTracks().some((t) => t.readyState === 'live'));
    await entrar(page);
    await microfono(page).click();
    await expect(page.getByRole('timer')).toHaveText('0:01', { timeout: 6000 });
    expect(await vivo()).toBe(true);
    await fila(page, 'Rosa Huamán').click();
    await expect(titulo(page)).toHaveText('Rosa Huamán');
    await expect(page.getByRole('timer')).toHaveCount(0);
    expect(await vivo()).toBe(false);
    await microfono(page).click();
    await expect(page.getByRole('timer')).toHaveText('0:01', { timeout: 6000 });
    await page.getByRole('button', { name: 'Borrar la nota de voz' }).click();
    expect(await vivo()).toBe(false);
    await page.waitForTimeout(500);
    expect(await enviados(page)).toEqual([]);
    expect(await archivos(page)).toEqual([]);
  });

  test('sin permiso para el micrófono dice cómo darlo', async ({ page }) => {
    await page.addInitScript(() => (navigator.mediaDevices.getUserMedia = () => Promise.reject(new DOMException('', 'NotAllowedError'))));
    await entrar(page);
    await microfono(page).click();
    await expect(page.locator('app-grabar-voz').getByRole('alert')).toContainText('activa «Micrófono»');
    await page.getByRole('button', { name: 'Cerrar', exact: true }).click();
    await expect(page.getByRole('textbox', { name: 'Mensaje', exact: true })).toBeVisible();
  });
});

test.describe('Archivos en el celular', () => {
  test('«+» ofrece la cámara; la vista ocupa toda la pantalla y «atrás» la cierra sin salir del chat', async ({ page }) => {
    await entrar(page);
    await page.getByRole('button', { name: 'Agregar', exact: true }).tap();
    // La primera es la ✕ de la hoja, sin texto.
    expect((await page.getByRole('menuitem').allInnerTexts()).map((t) => t.trim()).filter(Boolean)).toEqual(['Fotos y videos', 'Cámara', 'Documento', 'Plantilla', 'Respuestas rápidas']);
    const [ventana] = await Promise.all([page.waitForEvent('filechooser'), page.getByRole('menuitem', { name: 'Cámara' }).tap()]);
    expect(await ventana.element().getAttribute('capture')).toBe('environment');
    await ventana.setFiles([foto()]);
    await expect(vista(page)).toBeVisible();
    await expect.poll(() => vista(page).boundingBox()).toMatchObject({ x: 0, y: 0, width: 390, height: 844 });
    await page.goBack();
    await expect(vista(page)).toHaveCount(0);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    expect(await archivos(page)).toEqual([]);
  });

  test('en horizontal y con el teclado abierto, un texto largo no saca el botón de enviar', async ({ page }) => {
    // El teclado tapa la página sin achicarla: solo cambia lo que queda a la vista.
    await page.addInitScript(() => {
      const w = window as unknown as { alto?: number };
      const de = Object.getOwnPropertyDescriptor(VisualViewport.prototype, 'height')!;
      Object.defineProperty(VisualViewport.prototype, 'height', { get() { return w.alto ?? de.get!.call(this); } });
    });
    await page.setViewportSize({ width: 844, height: 390 });
    await entrar(page);
    await elegir(page, 'Fotos y videos', [foto()]);
    await vista(page).getByRole('textbox').fill('Una línea bastante larga para el pie de la foto.\n'.repeat(12));
    for (const alto of [390, 170]) {
      await page.evaluate((a) => { (window as unknown as { alto: number }).alto = a; visualViewport!.dispatchEvent(new Event('resize')); }, alto);
      const [boton, cuadro] = [vista(page).getByRole('button', { name: 'Enviar' }), vista(page).getByRole('textbox')];
      await expect.poll(async () => { const b = (await boton.boundingBox())!; return b.y + b.height; }).toBeLessThanOrEqual(alto);
      const [b, c] = [(await boton.boundingBox())!, (await cuadro.boundingBox())!];
      expect(b.x).toBeGreaterThanOrEqual(c.x + c.width);
      expect(c.y).toBeGreaterThanOrEqual(0);
      expect(c.height).toBeLessThanOrEqual(70);
    }
    await enviar(page);
    await expect.poll(() => enviados(page)).toHaveLength(1);
  });

  test('en una pantalla de 360 no se sale nada: vista, grabación y burbujas', async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 });
    await entrar(page);
    const cabe = async () => expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
    await elegir(page, 'Documento', [pdf('Temario completo del taller de oratoria y liderazgo para el equipo 2027.pdf')]);
    await expect(vista(page)).toBeVisible();
    await cabe();
    await enviar(page);
    await expect.poll(() => enviados(page)).toHaveLength(1);
    await cabe();
    await microfono(page).tap();
    await expect(page.getByRole('timer')).toHaveText('0:01', { timeout: 6000 });
    const boton = (await page.getByRole('button', { name: 'Enviar la nota de voz' }).boundingBox())!;
    expect(boton.x + boton.width).toBeLessThanOrEqual(360);
    // Con el dedo hacen falta 44 px.
    expect(Math.min(boton.width, boton.height)).toBeGreaterThanOrEqual(44);
    // «Atrás» pregunta; otra vez «atrás», y se conserva.
    const pregunta = page.getByRole('dialog', { name: '¿Borrar la nota de voz?' });
    await page.goBack();
    await expect(pregunta).toBeVisible();
    await cabe();
    await page.goBack();
    await expect(pregunta).toHaveCount(0);
    await expect(page.getByRole('timer')).toHaveText(/0:0[1-3]/);
    await page.goBack();
    await pregunta.getByRole('button', { name: 'Borrar', exact: true }).tap();
    await expect(page.getByRole('timer')).toHaveCount(0);
    await page.waitForTimeout(400);
    await expect(titulo(page)).toHaveText('Marco Quispe');
    expect(await enviados(page)).toHaveLength(1);
  });
});
