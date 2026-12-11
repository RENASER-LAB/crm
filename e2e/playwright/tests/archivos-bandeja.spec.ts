import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type APIRequestContext, type Page } from '@playwright/test';
import { CUENTA_EXTERNA, SECRETO_META, buscarEnLaBandeja, entrarEnLaConsola } from './consola';

// Archivos de los clientes en la bandeja (spec 048, FR-005 y FR-006) vistos desde la consola real.
// Pila de pila-grupos.py: CRM en perfil dev, bot con canal falso. Con channel_mode=fake el bot sirve los archivos de ensayo
// `ensayo-imagen`, `ensayo-sticker` (un PNG de 1×1) y `ensayo-documento` (un PDF mínimo); cualquier otro media_id es «no disponible».
//   1. La persona manda por el webhook firmado de Meta una imagen con leyenda, un sticker, un documento y una imagen que ya no existe.
//   2. En «Conversaciones → Bandeja» la imagen carga de verdad desde /api/bandeja/…/medio (naturalWidth > 0), la leyenda queda debajo y
//      al tocar la miniatura se abre grande en un diálogo.
//   3. El sticker se ve como imagen; el documento es un enlace con su nombre que el CRM sirve como PDF.
//   4. La imagen que Meta ya no tiene dice «Ya no está disponible» y el resto del hilo se ve funcionando.
// Video y audio no se prueban aquí: el bot de ensayo no tiene bytes reproducibles y el navegador los rechazaría (lo cubren las pruebas
// unitarias de la consola y las del bot).
// Se corre con E2E_SPECS=tests/archivos-bandeja.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

/** Un número peruano nuevo en cada corrida. */
const numeroNuevo = (): string => `519${String(randomInt(0, 100_000_000)).padStart(8, '0')}`;

/** La persona manda un mensaje al bot por el webhook firmado de Meta (con su archivo, si lo trae). */
async function mandar(bot: APIRequestContext, numero: string, mensaje: Record<string, unknown>): Promise<void> {
  const cuerpo = JSON.stringify({
    object: 'whatsapp_business_account',
    entry: [{ changes: [{ field: 'messages', value: {
      metadata: { phone_number_id: CUENTA_EXTERNA },
      contacts: [{ profile: { name: 'Persona 048' }, wa_id: numero }],
      messages: [{ id: `wamid.e2e-048-${randomUUID()}`, from: numero, timestamp: String(Math.floor(Date.now() / 1000)), ...mensaje }],
    } }] }],
  });
  const firma = createHmac('sha256', SECRETO_META).update(cuerpo, 'utf8').digest('hex');
  const r = await bot.post('/webhooks/whatsapp', {
    data: cuerpo,
    headers: { 'Content-Type': 'application/json', 'X-Hub-Signature-256': `sha256=${firma}` },
  });
  expect(r.status(), await r.text()).toBe(200);
}

const SE_VE = (img: Element) => (img as HTMLImageElement).complete && (img as HTMLImageElement).naturalWidth > 0;

test('archivos en la bandeja: imagen, sticker, documento y un archivo que ya no está', async ({ page }) => {
  test.setTimeout(300_000);
  const bot = await request.newContext({ baseURL: variable('E2E_API_URL') });
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const numero = numeroNuevo();
  try {
    await expect
      .poll(async () => {
        const r = await crm.get('/api/admin/numeros-whatsapp');
        return r.status() === 200 ? ((await r.json()) as unknown[]).length : -1;
      }, { timeout: 90_000, intervals: [2_000], message: 'el CRM no ve los números del bot' })
      .toBeGreaterThan(0);

    await mandar(bot, numero, { type: 'image', image: { id: 'ensayo-imagen', mime_type: 'image/png', caption: 'Mi voucher de pago' } });
    await mandar(bot, numero, { type: 'sticker', sticker: { id: 'ensayo-sticker', mime_type: 'image/webp' } });
    await mandar(bot, numero, { type: 'document', document: { id: 'ensayo-documento', mime_type: 'application/pdf', filename: 'temario.pdf' } });
    await mandar(bot, numero, { type: 'image', image: { id: 'borrado-por-meta', mime_type: 'image/jpeg', caption: 'Foto que ya no existe' } });

    await entrarEnLaConsola(page);
    const filas = await buscarEnLaBandeja(page, numero);
    await expect(filas).toHaveCount(1, { timeout: 30_000 });
    await filas.first().click();
    const burbuja = (texto: string | RegExp) => page.locator('.cv-mensajes .cv-burbuja').filter({ hasText: texto });

    await test.step('la imagen se ve de verdad, con su leyenda debajo, y se abre grande al tocarla', async () => {
      const b = burbuja('Mi voucher de pago');
      const img = b.locator('img.miniatura');
      await expect(img).toHaveAttribute('src', /^\/api\/bandeja\/conversaciones\/[0-9a-f-]{36}\/mensajes\/[0-9a-f-]{36}\/medio$/);
      await expect(img).toHaveAttribute('loading', 'lazy');
      await expect(img).toHaveAttribute('alt', 'Mi voucher de pago');
      await expect.poll(() => img.evaluate(SE_VE)).toBe(true);
      await expect(b.locator('.cv-texto')).toContainText('Mi voucher de pago');
      await captura(page, 'archivos-01-imagen');

      await b.getByRole('button', { name: 'Ver la imagen grande' }).click();
      const dialogo = page.getByRole('dialog');
      await expect(dialogo).toBeVisible();
      await expect.poll(() => dialogo.locator('img.grande').evaluate(SE_VE)).toBe(true);
      await captura(page, 'archivos-02-imagen-grande');
      await dialogo.getByRole('button', { name: 'Cerrar' }).click();
      await expect(dialogo).toHaveCount(0);
    });

    await test.step('el sticker se ve como imagen y el documento es un enlace con su nombre que el CRM sirve', async () => {
      const sticker = burbuja('Sticker').locator('img.sticker');
      await expect.poll(() => sticker.evaluate(SE_VE)).toBe(true);

      const enlace = burbuja('temario.pdf').locator('a.documento');
      await expect(enlace).toContainText('temario.pdf');
      await expect(enlace).toHaveAttribute('download', 'temario.pdf');
      const href = (await enlace.getAttribute('href'))!;
      const pdf = await page.request.get(href);
      expect(pdf.status()).toBe(200);
      expect(pdf.headers()['content-type']).toContain('application/pdf');
      await captura(page, 'archivos-03-sticker-y-documento');
    });

    await test.step('lo que Meta ya no tiene dice «Ya no está disponible» y el resto del hilo se ve', async () => {
      const b = burbuja('Foto que ya no existe');
      await expect(b.getByText('Ya no está disponible')).toBeVisible();
      await expect(b.locator('img')).toHaveCount(0);
      await expect(b.locator('.cv-texto')).toContainText('Foto que ya no existe');
      await captura(page, 'archivos-04-ya-no-esta-disponible');
    });
  } finally {
    await bot.dispose();
    await crm.dispose();
  }
});
