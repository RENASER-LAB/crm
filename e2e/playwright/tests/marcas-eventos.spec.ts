import { randomInt, randomUUID } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Marcas en eventos, campañas y atribución (specs/029, fase 2), vistas desde la consola. El CRM corre en perfil dev con el
// portafolio de Meta falso (no llama a Meta).
//   1. «Marcas» es la entrada del menú (ya no hay «Eventos» aparte): se crea una marca y se le asignan dos Instagram de
//      marcas distintas.
//   2. Se entra a la marca y se crean DENTRO de ella un evento gratuito y uno de pago (el selector «Marca» ya viene con ella).
//   3. En la campaña de cada evento se crea una landing «para la cuenta X» de cada marca (dos cuentas).
//   4. Las personas se registran por cada variante (registro público) y el reporte de la marca separa lo que trajo cada cuenta,
//      incluida la de otra marca.
//   5. Las rutas de siempre de los eventos (/eventos y /eventos/:id) siguen funcionando.
// Necesita la pila de pila-grupos.py; se corre con
//   E2E_SPECS=tests/marcas-eventos.spec.ts e2e/playwright/correr-grupos.sh <carpeta>. Las capturas van a E2E_CAPTURAS.

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';
const ID_ESCUELA = '0192a000-0000-7000-8000-000000000002';

test('marcas: crear eventos dentro de una marca, anunciarlos desde dos cuentas y ver el reporte por marca', async ({ page }) => {
  test.setTimeout(240_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const sufijo = randomInt(0, 1_000_000);
    const marca = `Marca eventos ${sufijo}`;
    await entrarEnLaConsola(page);

    // 1. El menú trae «Marcas» y no «Eventos»; se crea la marca y se asignan dos Instagram de marcas distintas.
    const menu = page.locator('nav').first();
    await expect(menu.getByRole('link', { name: 'Marcas', exact: true })).toBeVisible();
    await expect(menu.getByRole('link', { name: 'Eventos', exact: true })).toHaveCount(0);
    await page.goto('/marcas');
    await page.getByLabel('Nombre de la marca').fill(marca);
    await page.getByRole('button', { name: 'Crear marca' }).click();
    const tarjeta = page.locator(`[data-marca="${marca}"]`);
    await expect(tarjeta).toBeVisible();

    await page.goto('/cuentas-meta');
    await page.getByRole('button', { name: 'Sincronizar ahora' }).click();
    await expect(page.locator('[data-resultado]')).toBeVisible();
    const propia = page.locator('tr[data-tipo="instagram"][data-cuenta="paraisorenaser"], tr[data-tipo="instagram"][data-cuenta="Paraíso Renaser"]').first();
    await expect(propia).toBeVisible();
    await propia.getByRole('combobox').selectOption({ label: marca });
    const ajena = page.locator('tr[data-tipo="instagram"][data-cuenta="escuelarenaser"], tr[data-tipo="instagram"][data-cuenta="Escuela Renaser"]').first();
    await ajena.getByRole('combobox').selectOption({ label: 'Escuela Renaser' });
    await expect
      .poll(async () => {
        const v = (await (await crm.get('/api/admin/cuentas-meta')).json()) as { cuentas: { tipo: string; usuario?: string; marcaNombre: string | null }[] };
        return v.cuentas.filter((c) => c.tipo === 'instagram' && ['paraisorenaser', 'escuelarenaser'].includes(c.usuario ?? '')).map((c) => c.marcaNombre).sort();
      })
      .toEqual(['Escuela Renaser', marca].sort());

    // 2. Entrar a la marca y crear dentro un evento gratuito y uno de pago.
    await page.goto('/marcas');
    await page.locator(`[data-marca="${marca}"]`).getByRole('link', { name: /Abrir/ }).click();
    await expect(page).toHaveURL(/\/marcas\/[0-9a-f-]+$/);
    await expect(page.getByRole('heading', { level: 1 })).toContainText(marca);
    const urlMarca = page.url();
    const marcaId = urlMarca.split('/').pop()!;
    await expect(page.getByText('Esta marca todavía no tiene eventos.')).toBeVisible();

    const fecha = new Date(Date.now() + 12 * 86_400_000).toISOString().slice(0, 10);
    const eventos: { nombre: string; campanaId: string; slug: string }[] = [];
    for (const [nombre, dePago] of [
      [`Taller gratuito ${sufijo}`, false],
      [`Retiro de pago ${sufijo}`, true],
    ] as const) {
      await page.goto(urlMarca);
      await page.locator('#nuevo-evento-en-marca').click();
      await expect(page).toHaveURL(/\/eventos\/nuevo\?marca=/);
      // La marca ya viene elegida: la de la que se entró.
      await expect(page.locator('#evento-marca')).toHaveValue(marcaId);
      await page.getByPlaceholder('Ej.: Alquimia para crear riqueza').fill(nombre);
      await page.getByPlaceholder('Ej.: Ana Torres').fill('Ana Torres');
      const formulario = page.locator('app-campana-form');
      await formulario.locator('input[type=date]').first().fill(fecha);
      await formulario.getByPlaceholder('Ej.: Arequipa').fill('Lima');
      await formulario.getByPlaceholder('Ej.: Hotel Libertador').fill('Hotel Ficticio');
      if (dePago) {
        await formulario.locator('li', { hasText: 'Entrada' }).getByRole('button', { name: 'Cambiar' }).click();
        await formulario.getByLabel('De pago').check();
        await formulario.getByPlaceholder('Ej.: 150').fill('150');
        await formulario.getByLabel('Enlace externo (Hotmart u otro)').check();
        await formulario.getByPlaceholder('https://pay.hotmart.com/…').fill('https://pay.hotmart.com/abc');
      }
      await page.locator('button.crear').click();
      await expect(page).toHaveURL(/\/eventos\/[0-9a-f-]+\/campanas/);
      const campanaId = new URL(page.url()).searchParams.get('campana')!;
      expect(campanaId).toBeTruthy();
      const lista = (await (await crm.get(`/api/admin/eventos?marcaId=${marcaId}`)).json()) as { id: string; slug: string; nombre: string; marcaId: string }[];
      const creado = lista.find((e) => e.nombre === nombre)!;
      expect(creado.marcaId).toBe(marcaId);
      // Publicado, para que la gente pueda registrarse.
      expect((await crm.put(`/api/admin/eventos/${creado.id}`, { data: { nombre, publicado: true } })).status()).toBe(200);
      eventos.push({ nombre, campanaId, slug: creado.slug });
    }

    // La lista de la marca trae sus dos eventos; el evento de otra marca no aparece.
    await page.goto(urlMarca);
    for (const e of eventos) {
      await expect(page.locator(`[data-evento="${e.nombre}"]`)).toBeVisible();
    }
    await page.screenshot({ path: `${CAPTURAS}/marca-eventos.png`, fullPage: true });

    // 3. En cada campaña, una landing «para la cuenta X» de cada marca.
    const cuentas = (await (await crm.get('/api/admin/cuentas-meta')).json()) as { cuentas: { tipo: string; id: string; usuario?: string }[] };
    const idDe = (usuario: string) => cuentas.cuentas.find((c) => c.tipo === 'instagram' && c.usuario === usuario)!.id;
    const codigos: Record<string, { propia: string; ajena: string }> = {};
    for (const e of eventos) {
      await page.goto(`/eventos/${(await (await crm.get(`/api/admin/campanas/${e.campanaId}`)).json() as { eventoId: string }).eventoId}/campanas?campana=${e.campanaId}`);
      const selector = page.locator('#otra-cuenta');
      await expect(selector).toBeVisible();
      for (const [clave, usuario] of [['propia', 'paraisorenaser'], ['ajena', 'escuelarenaser']] as const) {
        await selector.selectOption(idDe(usuario));
        await page.getByRole('button', { name: '+ Otra landing' }).click();
        await expect(page.locator('.cuentas-anuncian')).toContainText(usuario);
      }
      const campana = (await (await crm.get(`/api/admin/campanas/${e.campanaId}`)).json()) as { variantes: { codigo: string; cuenta?: { usuario: string; marca: string } }[] };
      const propia = campana.variantes.find((v) => v.cuenta?.usuario === 'paraisorenaser')!;
      const ajena = campana.variantes.find((v) => v.cuenta?.usuario === 'escuelarenaser')!;
      expect(ajena.cuenta?.marca).toBe('Escuela Renaser');
      expect(propia.cuenta?.marca).toBe(marca);
      codigos[e.nombre] = { propia: propia.codigo, ajena: ajena.codigo };
    }
    await page.screenshot({ path: `${CAPTURAS}/campana-dos-cuentas.png`, fullPage: true });

    // 4. Un registro por cada variante y el reporte por marca.
    let n = 0;
    for (const e of eventos) {
      for (const clave of ['propia', 'ajena', 'ajena'] as const) {
        n += 1;
        const r = await crm.post('/api/intake', {
          headers: { 'X-Request-Id': randomUUID() },
          data: {
            eventoSlug: e.slug,
            nombre: 'Ana Quispe',
            telefono: `+5197${String(sufijo).padStart(6, '0')}${n}`,
            consentimiento: { aceptado: true, textoVersion: 'v1', textoAceptado: 'Acepto recibir mensajes por WhatsApp sobre este evento.', canalOrigen: 'LANDING' },
            origen: { utm_source: 'meta', campana: codigos[e.nombre][clave], campana_version: 1 },
          },
        });
        expect(r.status(), await r.text()).toBe(201);
      }
    }
    await page.goto(urlMarca);
    await expect(page.locator('#total-registros')).toContainText('6');
    await expect(page.locator('[data-cuenta="paraisorenaser"]')).toContainText('2');
    const ajenaFila = page.locator('[data-cuenta="escuelarenaser"]');
    await expect(ajenaFila).toContainText('Escuela Renaser');
    await expect(ajenaFila).toContainText('otra marca');
    await expect(ajenaFila).toContainText('4');
    await expect(page.locator('[data-marca-trajo="Escuela Renaser"]')).toContainText('4');
    await page.screenshot({ path: `${CAPTURAS}/marca-reporte.png`, fullPage: true });
    const reporte = (await (await crm.get(`/api/admin/marcas/${marcaId}/atribucion`)).json()) as { totalRegistros: number };
    expect(reporte.totalRegistros).toBe(6);
    const deEscuela = (await (await crm.get(`/api/admin/marcas/${ID_ESCUELA}/atribucion`)).json()) as { totalRegistros: number };
    expect(deEscuela.totalRegistros).toBe(0);

    // 5. Las rutas de siempre de los eventos siguen: la lista, la ficha y el tablero.
    await page.goto('/eventos');
    await expect(page.getByRole('link', { name: eventos[0].nombre })).toBeVisible();
    await expect(menu.getByRole('link', { name: 'Marcas', exact: true })).toHaveClass(/activo/);
    const ficha = (await (await crm.get(`/api/admin/eventos?marcaId=${marcaId}`)).json()) as { id: string }[];
    await page.goto(`/eventos/${ficha[0].id}`);
    await expect(page).toHaveURL(new RegExp(`/eventos/${ficha[0].id}$`));
    await expect(page.locator('main')).toContainText('Peligro');
  } finally {
    await crm.dispose();
  }
});
