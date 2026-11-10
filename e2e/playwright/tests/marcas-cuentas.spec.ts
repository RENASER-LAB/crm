import { randomInt } from 'node:crypto';
import { expect, request, test } from '@playwright/test';
import { entrarEnLaConsola } from './consola';

// Marcas y cuentas de Meta (specs/029, fase 1), vistas desde la consola. El CRM corre en perfil dev: el portafolio de Meta es
// el falso (páginas, Instagram y cuentas de anuncios propias y compartidas; a la app «le falta» ads_read para ver el aviso).
// No llama a Meta.
//   1. Crear una marca.
//   2. «Sincronizar ahora» carga las cuentas «Sin asignar» y avisa que falta el permiso ads_read.
//   3. Asignar una cuenta a la marca desde su selector.
//   4. Archivar una marca vacía; una marca con cuentas no se elimina (no hay botón y la API no tiene DELETE).

function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

const CAPTURAS = process.env.E2E_CAPTURAS ?? 'capturas';

test('marcas: crear, sincronizar las cuentas, asignar una, ver el aviso de permisos y archivar', async ({ page }) => {
  test.setTimeout(120_000);
  const crm = await request.newContext({ baseURL: variable('E2E_CRM_URL') });
  try {
    const sufijo = randomInt(0, 1_000_000);
    const conCuentas = `Marca con cuentas ${sufijo}`;
    const vacia = `Marca vacía ${sufijo}`;
    await entrarEnLaConsola(page);

    // 1. Crear dos marcas.
    await page.goto('/marcas');
    for (const nombre of [conCuentas, vacia]) {
      await page.getByLabel('Nombre de la marca').fill(nombre);
      await page.getByRole('button', { name: 'Crear marca' }).click();
      await expect(page.locator(`[data-marca="${nombre}"]`)).toBeVisible();
    }

    // 2. Sincronizar: las cuentas llegan y la pantalla dice qué permiso falta.
    await page.goto('/cuentas-meta');
    await page.getByRole('button', { name: 'Sincronizar ahora' }).click();
    await expect(page.locator('[data-permisos]')).toContainText('ads_read');
    await expect(page.locator('[data-permisos]')).toContainText('a mano desde Redes');
    await expect(page.locator('[data-resultado]')).toBeVisible();
    const pagina = page.locator('tr[data-tipo="facebook"][data-cuenta="Escuela Renaser"]');
    await expect(pagina).toBeVisible();
    // Las compartidas dicen de quién son.
    await expect(page.locator('tr[data-tipo="facebook"][data-cuenta="Kelin Merma"]')).toContainText('Sí, de Kelin Merma');

    // 3. Asignar la página de Escuela a la marca.
    await pagina.getByRole('combobox').selectOption({ label: conCuentas });
    await expect(pagina.getByRole('combobox')).toHaveValue(/.+/);
    await page.screenshot({ path: `${CAPTURAS}/cuentas-meta.png`, fullPage: true });
    const vista = await crm.get('/api/admin/cuentas-meta');
    expect(vista.status()).toBe(200);
    const cuerpo = (await vista.json()) as { cuentas: { tipo: string; nombre: string; marcaNombre: string | null }[] };
    expect(cuerpo.cuentas.find((c) => c.tipo === 'facebook' && c.nombre === 'Escuela Renaser')?.marcaNombre).toBe(conCuentas);
    expect(JSON.stringify(cuerpo)).not.toMatch(/token/i);

    // 4. La marca vacía se archiva; la que tiene cuentas no se puede eliminar.
    await page.goto('/marcas');
    const tarjetaVacia = page.locator(`[data-marca="${vacia}"]`);
    await tarjetaVacia.getByRole('button', { name: 'Archivar' }).click();
    await expect(tarjetaVacia).toContainText('Archivada');
    await expect(tarjetaVacia.getByRole('button', { name: 'Restaurar' })).toBeVisible();

    const tarjeta = page.locator(`[data-marca="${conCuentas}"]`);
    await expect(tarjeta).toContainText('1 cuenta de Meta');
    await expect(tarjeta.getByRole('button', { name: /eliminar|borrar/i })).toHaveCount(0);
    const marcas = (await (await crm.get('/api/admin/marcas')).json()) as { id: string; nombre: string }[];
    const id = marcas.find((m) => m.nombre === conCuentas)!.id;
    expect((await crm.delete(`/api/admin/marcas/${id}`)).status()).toBe(405);
    const otra = (await (await crm.get(`/api/admin/marcas/${id}`)).json()) as { cuentas: number };
    expect(otra.cuentas).toBe(1);
    await page.screenshot({ path: `${CAPTURAS}/marcas.png`, fullPage: true });
  } finally {
    await crm.dispose();
  }
});
