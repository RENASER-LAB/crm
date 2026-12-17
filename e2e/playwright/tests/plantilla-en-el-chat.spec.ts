import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test, type Page } from '@playwright/test';
import { buscarEnLaBandeja, entrarEnLaConsola } from './consola';

// La plantilla que se mandó, leída en el chat (spec 049), desde la consola real.
// Pila de pila-grupos.py: CRM en perfil dev con difusiones encendidas, bot con canal falso y Meta de mentira; no sale nada a WhatsApp.
//   1. Se manda por difusión `recordatorio_evento` de un evento gratuito y una plantilla con botones de un evento de pago.
//   2. En «Conversaciones → Bandeja» cada chat muestra el texto completo con los datos de la persona, el nombre de la plantilla y
//      sus botones, sin ninguna marca {{n}}.
// Se corre con E2E_PLANTILLAS=recordatorio_evento:4,recordatorio_pago:3 (el bot de ensayo las da por aprobadas) y
// E2E_SPECS=tests/plantilla-en-el-chat.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Capturas en E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) throw new Error(`Define ${nombre}`);
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

async function captura(page: Page, nombre: string): Promise<void> {
  await page.screenshot({ path: `${CAPTURAS}/${nombre}.png`, fullPage: true });
}

const sufijo = randomInt(0, 1_000_000);
const CON_BOTONES = 'recordatorio_pago';

const CASOS = [
  {
    evento: 'gratuito', persona: 'Rosa', plantilla: 'recordatorio_evento', botones: [] as string[],
    variables: { '1': '{nombre}', '2': 'la masterclass gratuita', '3': '2 horas', '4': 'Zoom' },
    contiene: ['Rosa', 'la masterclass gratuita', '2 horas', 'Zoom'],
  },
  {
    evento: 'de pago', persona: 'Luis', plantilla: CON_BOTONES, botones: ['Ya pagué', 'Tengo una duda'],
    variables: { '1': '{nombre}', '2': 'el taller', '3': 'S/ 30.00' },
    contiene: ['Hola Luis, te recordamos que el taller cuesta S/ 30.00.'],
  },
];

test('el chat muestra la plantilla que se mandó: evento gratuito y de pago', async ({ page }) => {
  test.setTimeout(600_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    await expect
      .poll(async () => {
        const r = await crm.get('/api/admin/numeros-whatsapp');
        return r.status() === 200 ? ((await r.json()) as unknown[]).length : -1;
      }, { timeout: 90_000, intervals: [2_000], message: 'el CRM no ve los números del bot' })
      .toBeGreaterThan(0);
    const marca = await crm.post('/api/admin/marcas', { headers: { 'Idempotency-Key': randomUUID() }, data: { nombre: `Marca 049 ${sufijo}`, voz: 'Cercana y clara.' } });
    expect(marca.status(), await marca.text()).toBe(201);
    const marcaId = ((await marca.json()) as { id: string }).id;
    const nueva = await crm.post('/api/admin/plantillas', {
      data: {
        nombre: CON_BOTONES, categoria: 'UTILIDAD', idioma: 'es', cuerpo: 'Hola {{1}}, te recordamos que {{2}} cuesta {{3}}.\n\nTe esperamos.',
        ejemplos: ['Ana', 'el taller', 'S/ 30.00'], botones: CASOS[1].botones,
      },
    });
    expect(nueva.ok(), await nueva.text()).toBe(true);
    for (const caso of CASOS) {
      await expect
        .poll(async () => ((await (await crm.get('/api/admin/plantillas')).json()) as { nombre: string; estado: string }[])
          .some((p) => p.nombre === caso.plantilla && p.estado === 'APROBADA'), { timeout: 60_000, intervals: [2_000] })
        .toBe(true);
    }
    await entrarEnLaConsola(page);

    for (const [i, caso] of CASOS.entries()) {
      await test.step(`evento ${caso.evento}: se manda y se lee completa en el chat`, async () => {
        const celular = `9${randomInt(10_000_000, 99_999_999)}`;
        const lista = await crm.post(`/api/admin/difusiones/listas?marcaId=${marcaId}&nombre=Lista%20${i}&simular=false`, {
          multipart: { archivo: { name: 'lista.csv', mimeType: 'text/csv', buffer: Buffer.from(`telefono,nombre,acepto\n${celular},${caso.persona},si\n`) } },
        });
        expect(lista.status(), await lista.text()).toBe(200);
        const { listaId } = (await lista.json()) as { listaId: string };
        const creada = await crm.post('/api/admin/difusiones', {
          headers: { 'Idempotency-Key': randomUUID() },
          data: {
            marcaId, plantilla: caso.plantilla, idioma: 'es', variables: caso.variables, respaldoNombre: 'de nuevo',
            fuentes: { listas: [listaId], inscritosAnteriores: false },
          },
        });
        expect(creada.status(), await creada.text()).toBe(201);
        const { id } = (await creada.json()) as { id: string };
        await expect
          .poll(async () => {
            const d = (await (await crm.get(`/api/admin/difusiones/${id}`)).json()) as { enviados: number; motivos: unknown };
            return d.enviados === 1 ? 'enviado' : JSON.stringify(d);
          }, { timeout: 150_000, intervals: [3_000] })
          .toBe('enviado');

        const filas = await buscarEnLaBandeja(page, `51${celular}`);
        await expect(filas).toHaveCount(1, { timeout: 30_000 });
        await filas.first().click();
        const burbuja = page.locator('.cv-mensajes .cv-burbuja').first();
        for (const t of caso.contiene) await expect(burbuja.locator('.cv-texto')).toContainText(t);
        await expect(burbuja.locator('.cv-texto')).not.toContainText('{{');
        await expect(burbuja.locator('.plantilla')).toContainText('Plantilla: Recordatorio');
        if (caso.botones.length) await expect(burbuja.getByRole('list', { name: 'Botones del mensaje' }).getByRole('listitem')).toHaveText(caso.botones);
        await captura(page, `plantilla-0${i + 1}-${caso.evento.replace(' ', '-')}`);
      });
    }
  } finally {
    await crm.dispose();
  }
});
