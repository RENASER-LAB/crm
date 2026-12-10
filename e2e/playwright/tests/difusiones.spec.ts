import { randomInt, randomUUID } from 'node:crypto';
import { crc32 } from 'node:zlib';
import { expect, request, test, type Page } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Difusión con plantilla (spec 046) vista desde la consola real, con los componentes reales de crm-ui.
// Pila de pila-grupos.py: CRM en perfil dev con renaser.difusiones.habilitado=true, bot con canal falso y Meta de mentira
// (trae `recordatorio_evento` aprobada); no sale nada a WhatsApp.
//   1. Menú «Difusiones» → «Importar lista» con un .xlsx generado aquí (3 sí, 1 no, 1 inválido) → informe → «Guardar lista».
//   2. «Nueva difusión»: número, plantilla aprobada, la cifra del público (3), la burbuja y la línea «Si no tiene nombre: …»
//      con «de nuevo» y con «El número de la persona» → confirmar en el diálogo → resultado con sus cuatro cifras.
//   3. Con `invitacion_evento` sin evento elegido no deja enviar: pide el evento.
// Se corre con E2E_SPECS=tests/difusiones.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

const escapar = (t: string) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

/** Un .xlsx mínimo (una hoja, textos compartidos) armado a mano: un zip sin comprimir, sin dependencias. */
function xlsx(filas: string[][]): Buffer {
  const textos: string[] = [];
  const indice = (t: string) => {
    const i = textos.indexOf(t);
    return i >= 0 ? i : textos.push(t) - 1;
  };
  const letra = (c: number) => String.fromCharCode(65 + c);
  const hoja = filas
    .map((f, r) => `<row r="${r + 1}">${f.map((t, c) => `<c r="${letra(c)}${r + 1}" t="s"><v>${indice(t)}</v></c>`).join('')}</row>`)
    .join('');
  const partes: Record<string, string> = {
    '[Content_Types].xml':
      '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">' +
      '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>' +
      '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>' +
      '<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>' +
      '<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/></Types>',
    '_rels/.rels':
      '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
      '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>',
    'xl/workbook.xml':
      '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" ' +
      'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Lista" sheetId="1" r:id="rId1"/></sheets></workbook>',
    'xl/_rels/workbook.xml.rels':
      '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
      '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>' +
      '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/></Relationships>',
    'xl/worksheets/sheet1.xml':
      `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>${hoja}</sheetData></worksheet>`,
    'xl/sharedStrings.xml':
      `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${textos.length}" uniqueCount="${textos.length}">` +
      textos.map((t) => `<si><t>${escapar(t)}</t></si>`).join('') + '</sst>',
  };
  const locales: Buffer[] = [];
  const centrales: Buffer[] = [];
  let desplazamiento = 0;
  for (const [nombre, texto] of Object.entries(partes)) {
    const n = Buffer.from(nombre);
    const d = Buffer.from(texto);
    const crc = crc32(d);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(d.length, 18);
    local.writeUInt32LE(d.length, 22);
    local.writeUInt16LE(n.length, 26);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt32LE(crc, 16);
    central.writeUInt32LE(d.length, 20);
    central.writeUInt32LE(d.length, 24);
    central.writeUInt16LE(n.length, 28);
    central.writeUInt32LE(desplazamiento, 42);
    locales.push(local, n, d);
    centrales.push(central, n);
    desplazamiento += local.length + n.length + d.length;
  }
  const directorio = Buffer.concat(centrales);
  const fin = Buffer.alloc(22);
  fin.writeUInt32LE(0x06054b50, 0);
  fin.writeUInt16LE(Object.keys(partes).length, 8);
  fin.writeUInt16LE(Object.keys(partes).length, 10);
  fin.writeUInt32LE(directorio.length, 12);
  fin.writeUInt32LE(desplazamiento, 16);
  return Buffer.concat([...locales, directorio, fin]);
}

/**
 * Elige la plantilla en «Nueva difusión». El bot recién arrancado a veces no contesta a tiempo la cuenta del número y la consola
 * avisa «El bot no contesta»: se vuelve a elegir el número (lo que haría la persona) hasta que la plantilla aparezca.
 */
async function elegirPlantilla(page: Page, valor: string): Promise<void> {
  const opcion = page.locator(`#dif-plantilla option[value="${valor}"]`);
  for (let intento = 0; intento < 6; intento++) {
    try {
      await expect(opcion).toHaveCount(1, { timeout: 10_000 });
      break;
    } catch (e) {
      if (intento === 5) throw e;
      await page.locator('#dif-numero').selectOption({ index: 0 });
    }
  }
  await page.locator('#dif-plantilla').selectOption(valor);
}

const celular = () => `9${randomInt(10_000_000, 99_999_999)}`;

test.use({ actionTimeout: 20_000 });

test('difusión con plantilla: importar lista, armar, confirmar y ver el resultado; invitacion_evento pide el evento', async ({ page }) => {
  test.setTimeout(600_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  const sufijo = randomInt(0, 1_000_000);
  const nombreMarca = `Marca 046 ${sufijo}`;
  const nombreLista = `Asistentes 046 ${sufijo}`;
  try {
    // El bot recién arrancado puede tardar en contestar la lista de números: se espera a que haya al menos uno.
    await expect
      .poll(async () => {
        const r = await crm.get('/api/admin/numeros-whatsapp');
        return r.status() === 200 ? ((await r.json()) as unknown[]).length : -1;
      }, { timeout: 90_000, intervals: [2_000], message: 'el CRM no ve los números del bot' })
      .toBeGreaterThan(0);
    const marca = await crm.post('/api/admin/marcas', { headers: { 'Idempotency-Key': randomUUID() }, data: { nombre: nombreMarca, voz: 'Cercana y clara.' } });
    expect(marca.status(), await marca.text()).toBe(201);
    // La plantilla que invita a un evento: el Meta de mentira la aprueba a los pocos segundos.
    await crm.post('/api/admin/plantillas', {
      data: {
        nombre: 'invitacion_evento', categoria: 'MARKETING', idioma: 'es',
        cuerpo: 'Hola {{1}}, te invitamos a {{2}}, el {{3}}. ¿Te reservamos un lugar?',
        ejemplos: ['Ana', 'Masterclass', 'sáb 20/12'], botones: ['Sí, inscribirme', 'Ahora no'],
      },
    });
    await expect
      .poll(async () => ((await (await crm.get('/api/admin/plantillas')).json()) as { nombre: string; estado: string }[])
        .some((p) => p.nombre === 'invitacion_evento' && p.estado === 'APROBADA'), { timeout: 60_000, intervals: [2_000] })
      .toBe(true);

    await entrarEnLaConsola(page);

    await test.step('el menú lleva a «Difusiones» y de ahí a «Importar lista»', async () => {
      await page.getByRole('link', { name: 'Difusiones', exact: true }).first().click();
      await expect(page).toHaveURL(/\/difusiones$/);
      await expect(page.getByRole('heading', { name: 'Difusiones' })).toBeVisible();
      await captura(page, 'difusiones-01-lista-vacia');
      await page.getByRole('link', { name: 'Importar lista' }).click();
      await expect(page).toHaveURL(/\/difusiones\/importar$/);
    });

    await test.step('un .xlsx con 3 sí, 1 no y 1 inválido: el informe y «Guardar lista»', async () => {
      await page.getByLabel('Marca').selectOption({ label: nombreMarca });
      await page.getByLabel('Nombre de la lista').fill(nombreLista);
      const archivo = xlsx([
        ['telefono', 'nombre', 'acepto'],
        [celular(), 'Ana', 'sí'],
        [celular(), 'Luis', 'sí'],
        [celular(), 'Rosa', 'no'],
        ['123', 'Mario', 'sí'],
        [celular(), 'Pedro', 'sí'],
      ]);
      await page.getByLabel('Archivo (.xlsx o .csv)').setInputFiles({
        name: 'asistentes.xlsx', mimeType: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', buffer: archivo,
      });
      await page.getByRole('button', { name: 'Revisar archivo' }).click();
      await expect(page.locator('#informe-aceptaron')).toHaveText('3');
      const informe = page.locator('#informe');
      await expect(informe).toContainText('Todavía no se guardó nada');
      await expect(informe.locator('[data-fila="4"]')).toContainText('No aceptó');
      await expect(informe.locator('[data-fila="5"]')).toContainText('inválido');
      await captura(page, 'difusiones-02-informe');
      await page.getByRole('button', { name: 'Guardar lista' }).click();
      await expect(page.locator('#lista-guardada')).toContainText('Lista guardada');
      await captura(page, 'difusiones-03-lista-guardada');
    });

    await test.step('«Nueva difusión»: público, burbuja y «Si no tiene nombre» con «de nuevo» y con el número', async () => {
      await page.getByRole('link', { name: 'Volver a difusiones' }).last().click();
      await page.getByRole('link', { name: 'Nueva difusión' }).click();
      await expect(page).toHaveURL(/\/difusiones\/nueva$/);
      await page.locator('#dif-marca').selectOption({ label: nombreMarca });
      await expect(page.locator('#dif-numero option')).not.toHaveCount(0);
      await elegirPlantilla(page, 'recordatorio_evento|es');
      await page.locator('#dif-var-2-texto').fill('la Masterclass');
      await page.locator('#dif-var-3-texto').fill('2 horas');
      await page.locator('#dif-var-4-texto').fill('el Hotel Ficticio');
      await expect(page.locator('#dif-respaldo')).toHaveValue('de nuevo');
      await page.getByRole('checkbox', { name: new RegExp(nombreLista) }).check();

      await expect(page.locator('#dif-publico')).toHaveText('3', { timeout: 20_000 });
      await expect(page.locator('#dif-burbuja')).toContainText('Masterclass');
      await expect(page.locator('#dif-sin-nombre')).toContainText('Si no tiene nombre:');
      await expect(page.locator('#dif-sin-nombre')).toContainText('de nuevo');
      await captura(page, 'difusiones-04-de-nuevo');

      await page.getByRole('button', { name: 'El número de la persona' }).click();
      await expect(page.locator('#dif-respaldo')).toHaveValue('El número de la persona');
      await expect(page.locator('#dif-sin-nombre')).toContainText('987 654 321');
      await expect(page.locator('#dif-publico')).toHaveText('3', { timeout: 20_000 });
      await captura(page, 'difusiones-05-numero-de-la-persona');
    });

    await test.step('confirmar en el diálogo y ver el resultado con sus cifras', async () => {
      await page.getByRole('button', { name: 'Enviar a 3 personas' }).click();
      const dialogo = page.getByRole('dialog');
      await expect(dialogo).toContainText('3 personas');
      await expect(dialogo).toContainText('recordatorio_evento');
      await captura(page, 'difusiones-06-dialogo');
      await dialogo.getByRole('button', { name: 'Enviar', exact: true }).click();
      await expect(page).toHaveURL(/\/difusiones\/[0-9a-f-]{36}$/, { timeout: 30_000 });
      const cifras = page.locator('#difusion-cifras');
      await expect(cifras).toBeVisible();
      for (const etiqueta of ['Enviados', 'No enviados', 'En espera', 'Respondieron']) await expect(cifras).toContainText(etiqueta);
      await expect(page.getByText('para 3 personas')).toBeVisible();
      await expect(page.locator('#difusion-estado')).toContainText(/En curso|Terminada/);
      await captura(page, 'difusiones-07-resultado');
    });

    await test.step('invitacion_evento sin evento elegido no deja enviar: pide el evento', async () => {
      await page.goto('/difusiones/nueva');
      await page.locator('#dif-marca').selectOption({ label: nombreMarca });
      await elegirPlantilla(page, 'invitacion_evento|es');
      await page.locator('#dif-var-2-texto').fill('la Masterclass');
      await page.locator('#dif-var-3-texto').fill('sáb 20/12');
      await page.getByRole('checkbox', { name: new RegExp(nombreLista) }).check();
      await expect(page.locator('#dif-evento-requerido')).toContainText('elige cuál');
      await expect(page.locator('#dif-enviar')).toBeDisabled();
      await captura(page, 'difusiones-08-pide-el-evento');
    });
  } finally {
    await crm.dispose();
  }
});
