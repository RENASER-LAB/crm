import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type Locator, type Page } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// «Al confirmarse» (spec 019) en la consola: la bienvenida de una campaña de pago y la de respaldo de un evento
// gratuito. Se arma video + texto (subiendo un mp4 mínimo generado aquí), se ve en la vista previa, se guarda,
// se recarga y persiste; un .gif como imagen se rechaza con su mensaje antes de subir.
// Con la pila de pila-grupos.py (CRM dev contra 15435 y ng serve). El bot no interviene: es la consola contra el CRM.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const VIDEO = 'bienvenida-e2e.mp4';

/** Un mp4 mínimo (caja ftyp): al CRM le basta el tipo y el tamaño. */
const MP4 = Buffer.concat([Buffer.from([0, 0, 0, 24]), Buffer.from('ftypisom'), Buffer.alloc(12)]);

async function armar(page: Page, editor: Locator, captura: string, texto: string): Promise<void> {
  await expect(editor.getByText('Todavía no hay mensajes')).toBeVisible();

  // Mensaje 1: video con su pie
  await editor.getByRole('button', { name: '+ Agregar mensaje' }).click();
  const uno = editor.locator('.paso[data-paso="1"]');
  await uno.getByLabel('Tipo').selectOption('VIDEO');
  await uno.locator('input[type=file]').setInputFiles({ name: VIDEO, mimeType: 'video/mp4', buffer: MP4 });
  await expect(uno.getByText(`Subido: ${VIDEO}`)).toBeVisible();
  await uno.getByLabel('Pie del archivo (opcional)').fill('Mira cómo es el taller');

  // Mensaje 2: texto con plantilla de respaldo
  await editor.getByRole('button', { name: '+ Agregar mensaje' }).click();
  const dos = editor.locator('.paso[data-paso="2"]');
  await dos.getByLabel('Texto', { exact: true }).fill(texto);
  await dos.getByLabel('Plantilla de respaldo (opcional)').fill('bienvenida_taller');
  await editor.getByLabel('Después de la entrada').check();

  // Vista previa: video (con su nombre) → texto, y la entrada primero
  const previa = editor.getByRole('complementary', { name: 'Vista previa de la bienvenida' });
  await expect(previa.locator('.burbuja')).toHaveCount(3);
  await expect(previa.locator('.burbuja').nth(0)).toContainText('Tu entrada');
  await expect(previa.locator('.burbuja').nth(1)).toContainText(VIDEO);
  await expect(previa.locator('.burbuja').nth(1)).toContainText('Mira cómo es el taller');
  await expect(previa.locator('.burbuja').nth(2)).toContainText(texto);
  await expect(previa.locator('.burbuja').nth(2)).toContainText('bienvenida_taller');

  await editor.getByRole('button', { name: 'Guardar bienvenida' }).click();
  await expect(editor.getByText('Bienvenida guardada.')).toBeVisible();
  await editor.screenshot({ path: `${CAPTURAS}/${captura}-armada.png` });
}

async function verPersistida(editor: Locator, captura: string, texto: string): Promise<void> {
  const previa = editor.getByRole('complementary', { name: 'Vista previa de la bienvenida' });
  await expect(previa.locator('.burbuja')).toHaveCount(3);
  await expect(previa.locator('.burbuja').nth(0)).toContainText('Tu entrada');
  await expect(previa.locator('.burbuja').nth(1)).toContainText(VIDEO);
  await expect(previa.locator('.burbuja').nth(2)).toContainText(texto);
  await expect(editor.getByLabel('Después de la entrada')).toBeChecked();
  await expect(editor.locator('.paso[data-paso="2"]').getByLabel('Plantilla de respaldo (opcional)')).toHaveValue('bienvenida_taller');
  await editor.screenshot({ path: `${CAPTURAS}/${captura}-recargada.png` });
}

async function rechazaGif(editor: Locator): Promise<void> {
  await editor.getByRole('button', { name: '+ Agregar mensaje' }).click();
  const nuevo = editor.locator('.paso[data-paso="3"]');
  await nuevo.getByLabel('Tipo').selectOption('IMAGEN');
  await nuevo.locator('input[type=file]').setInputFiles({ name: 'saludo.gif', mimeType: 'image/gif', buffer: Buffer.from('GIF89a') });
  await expect(nuevo.getByRole('alert')).toContainText('JPG o PNG de hasta 5 MB');
  await expect(nuevo.getByText('Todavía sin archivo.')).toBeVisible();
  await expect(editor.getByRole('button', { name: 'Guardar bienvenida' })).toBeDisabled();
  await nuevo.getByRole('button', { name: /Quitar el mensaje 3/ }).click();
}

test('la bienvenida de una campaña de pago y la de un evento gratuito se arman, se ven y persisten', async ({ page }) => {
  test.setTimeout(240_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const fecha = new Date(Date.now() + 5 * 86_400_000).toISOString().slice(0, 10);
  const crear = async (nombre: string, campana: Record<string, unknown>): Promise<string> => {
    const alta = await crm.post('/api/admin/altas', {
      headers: { 'Idempotency-Key': randomUUID() },
      data: {
        evento: { nombre, quienDirige: 'Ana Torres' },
        campana: { dias: [{ fecha, inicio: '18:00', fin: '21:00' }], ciudad: 'Arequipa', sede: 'Hotel Ficticio', ...campana },
        prepararConIA: false,
      },
    });
    expect(alta.status(), await alta.text()).toBe(201);
    return ((await alta.json()) as { eventoId: string }).eventoId;
  };
  try {
    const pago = await crear(`Taller de pago bienvenida ${randomInt(0, 1_000_000)}`, { acceso: 'PAGO', precio: 30, moneda: 'PEN', modoCobro: 'CRM' });
    const gratis = await crear(`Taller gratis bienvenida ${randomInt(0, 1_000_000)}`, {});
    await entrarEnLaConsola(page);

    // Campaña de pago
    await page.goto(`/eventos/${pago}/campanas`);
    const abrir = async () => {
      const seccion = page.locator('section[data-campana]').first();
      await seccion.getByText('Al confirmarse (bienvenida)').click();
      return seccion.locator('app-bienvenida-editor');
    };
    let editor = await abrir();
    await armar(page, editor, 'bienvenida-campana-pago', 'Te esperamos con tu entrada');
    await rechazaGif(editor);
    await page.reload();
    editor = await abrir();
    await verPersistida(editor, 'bienvenida-campana-pago', 'Te esperamos con tu entrada');

    // Evento gratuito: la de respaldo del evento
    await page.goto(`/eventos/${gratis}`);
    const seccionEvento = page.locator('section', { has: page.getByRole('heading', { name: 'Al confirmarse' }) });
    const editorEvento = seccionEvento.locator('app-bienvenida-editor');
    await armar(page, editorEvento, 'bienvenida-evento-gratis', 'Gracias por inscribirte, es gratis');
    await rechazaGif(editorEvento);
    await page.reload();
    await verPersistida(
      page.locator('section', { has: page.getByRole('heading', { name: 'Al confirmarse' }) }).locator('app-bienvenida-editor'),
      'bienvenida-evento-gratis',
      'Gracias por inscribirte, es gratis',
    );

    // En el CRM quedó cada una con su dueño y en dos pasos
    const deEvento = (await (await crm.get(`/api/admin/bienvenidas/evento/${gratis}`)).json()) as { orden: string; pasos: { posicion: number; tipo: string }[] };
    expect(deEvento.orden).toBe('DESPUES_DE_LA_ENTRADA');
    expect(deEvento.pasos.map((p) => `${p.posicion}:${p.tipo}`)).toEqual(['1:VIDEO', '2:TEXTO']);
    expect((await crm.get(`/api/admin/bienvenidas/evento/${pago}`)).status()).toBe(404);
  } finally {
    await crm.dispose();
  }
});
