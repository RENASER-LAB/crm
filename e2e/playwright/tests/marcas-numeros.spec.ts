import { randomInt } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Marcas, números y asistente por número (spec 038, C1 a C3), vistos desde la consola. El CRM corre en perfil dev con el
// bot de canal falso (pila-grupos.py): hay un solo número, el principal «Renaser».
//   1. /marcas: crear una marca; en su detalle subir el logo, escribir la voz y guardarla, y agregar una pregunta al cerebro.
//   2. Ajustes → «Números de WhatsApp»: al número principal asignarle la marca, el propósito «Ventas» (pide su guía) y el
//      nombre del asistente; la tarjeta lo muestra y la API del CRM lo devuelve.
//   3. El número vuelve a como estaba (Eventos, sin marca, sin asistente) y la marca se archiva: la prueba no deja huellas.
// Se corre con E2E_SPECS=tests/marcas-numeros.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
/** Un PNG de 1×1 píxel: lo mínimo que el CRM acepta como logo. */
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==', 'base64');

interface NumeroApi {
  id: string;
  nombre: string | null;
  proposito: string;
  guia: string | null;
  asistenteNombre: string | null;
  revision: number;
}

test('marcas y números: logo, voz, cerebro de la marca, y propósito, marca y asistente del número', async ({ page }) => {
  test.setTimeout(180_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const sufijo = randomInt(0, 1_000_000);
  const nombreMarca = `Marca 038 ${sufijo}`;
  const voz = 'Cercana y directa, sin tecnicismos.';
  const pregunta = `¿Qué ofrece la marca ${sufijo}?`;
  let numeroId: string | null = null;
  try {
    await expect
      .poll(async () => (await crm.get('/api/admin/numeros-whatsapp')).status(), { timeout: 90_000, message: 'el CRM no alcanza al bot' })
      .toBe(200);
    await entrarEnLaConsola(page);

    await test.step('C1: crear la marca, subir su logo, escribir su voz y agregar una pregunta a su cerebro', async () => {
      await page.goto('/marcas');
      await page.getByLabel('Nombre de la marca').fill(nombreMarca);
      await page.getByRole('button', { name: 'Crear marca' }).click();
      const tarjeta = page.locator(`[data-marca="${nombreMarca}"]`);
      await expect(tarjeta).toBeVisible();
      await tarjeta.getByRole('link', { name: `Abrir ${nombreMarca}` }).click();

      await page.getByLabel('Archivo del logo').setInputFiles({ name: 'logo.png', mimeType: 'image/png', buffer: PNG });
      await expect(page.locator('#quitar-logo')).toBeVisible();
      await page.getByLabel(/^Voz de la marca/).fill(voz);
      await page.locator('#guardar-voz').click();
      await expect(page.locator('#guardar-voz')).toBeDisabled();

      await page.locator('#agregar-pregunta').click();
      await page.getByLabel('Pregunta', { exact: true }).fill(pregunta);
      await page.getByLabel('Cuándo responde').fill('qué ofrecen, servicios');
      await page.getByLabel('Respuesta', { exact: true }).fill('Acompañamos a quienes quieren crecer con calma.');
      await page.getByRole('form', { name: 'Nueva pregunta' }).getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(page.getByRole('list', { name: 'Preguntas del cerebro' })).toContainText(pregunta);
      await page.screenshot({ path: `${CAPTURAS}/marca-038-detalle.png`, fullPage: true });

      const marcas = (await (await crm.get('/api/admin/marcas')).json()) as { nombre: string; voz: string | null; tieneLogo: boolean }[];
      const marca = marcas.find((m) => m.nombre === nombreMarca);
      expect(marca?.voz).toBe(voz);
      expect(marca?.tieneLogo).toBe(true);
    });

    await test.step('C2 y C3: al número principal, su marca, el propósito Ventas con guía y el nombre del asistente', async () => {
      const lista = (await (await crm.get('/api/admin/numeros-whatsapp')).json()) as (NumeroApi & { principal: boolean })[];
      const principal = lista.find((n) => n.principal) ?? lista[0];
      numeroId = principal.id;
      await page.goto('/ajustes');
      const tarjeta = page.getByRole('list', { name: 'Números de WhatsApp' }).getByRole('listitem').first();
      await tarjeta.getByRole('button', { name: 'Editar' }).click();
      await tarjeta.getByLabel('Para qué se usa').selectOption('VENTAS');
      await tarjeta.getByRole('combobox', { name: 'Marca', exact: true }).selectOption({ label: nombreMarca });
      await tarjeta.getByLabel(/^Guía del bot/).fill('Soy {asistente}: acompañamos a quienes quieren crecer con calma.');
      await tarjeta.getByLabel(/^Nombre/).last().fill('Mía');
      await page.screenshot({ path: `${CAPTURAS}/numero-038-editar.png`, fullPage: true });
      await tarjeta.getByRole('button', { name: 'Guardar', exact: true }).click();
      await expect(page.getByText('Cambios guardados.')).toBeVisible();
      await expect(tarjeta).toContainText('Ventas');
      await expect(tarjeta).toContainText('Asistente: Mía');

      const despues = (await (await crm.get('/api/admin/numeros-whatsapp')).json()) as NumeroApi[];
      const ficha = despues.find((n) => n.id === principal.id)!;
      expect(ficha.proposito).toBe('VENTAS');
      expect(ficha.asistenteNombre).toBe('Mía');
      await page.screenshot({ path: `${CAPTURAS}/numero-038-guardado.png`, fullPage: true });
    });
  } finally {
    // Deja el número como estaba y archiva la marca: la prueba no deja huellas.
    if (numeroId) {
      const lista = (await (await crm.get('/api/admin/numeros-whatsapp')).json()) as NumeroApi[];
      const ficha = lista.find((n) => n.id === numeroId);
      if (ficha) {
        await crm.patch(`/api/admin/numeros-whatsapp/${numeroId}`, {
          headers: { 'If-Match': String(ficha.revision) },
          data: { proposito: 'EVENTOS', asistenteNombre: null },
        });
      }
      await crm.put(`/api/admin/cuentas-meta/whatsapp/${numeroId}/marca`, { data: { marcaId: null } });
    }
    const marcas = (await (await crm.get('/api/admin/marcas')).json()) as { id: string; nombre: string }[];
    const marca = marcas.find((m) => m.nombre === nombreMarca);
    if (marca) {
      await crm.post(`/api/admin/marcas/${marca.id}/archivar`);
    }
    await crm.dispose();
  }
});
