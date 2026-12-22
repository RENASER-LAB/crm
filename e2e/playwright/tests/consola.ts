import { expect, type Locator, type Page } from '@playwright/test';

// La consola del CRM (specs 011 y 052): «Conversaciones» abre en los chats de un WhatsApp, que atienden al bot por el proxy
// /api/bandeja del CRM. El chat del bot anterior y «Exportar a Excel» están en el menú «Más opciones».

/** Clave del panel. En local el CRM no la comprueba (la pide Caddy en el servidor); cualquiera sirve. */
const CLAVE_PANEL = process.env.E2E_CLAVE_PANEL ?? 'clave-local';

/** Cuenta del canal y firma de Meta del entorno (las del snapshot sintético por defecto). */
export const CUENTA_EXTERNA = process.env.E2E_CUENTA_EXTERNA ?? '111';
export const SECRETO_META = process.env.E2E_SECRETO_META ?? 'solo-desarrollo-firma';

export async function entrarEnLaConsola(page: Page): Promise<void> {
  await page.goto('/login');
  await page.getByLabel('Clave del panel').fill(CLAVE_PANEL);
  await page.getByRole('button', { name: 'Entrar' }).click();
  await expect(page).toHaveURL(/\/inicio/);
}

/**
 * Busca un teléfono. Al buscar se busca en todos los chats, también los de postulantes y los archivados; con
 * `postulantes`, solo en los de ellos. Devuelve las filas de la lista.
 */
export async function buscarEnLaBandeja(page: Page, numero: string, postulantes = false): Promise<Locator> {
  const vista = postulantes ? 'postulantes' : 'todas';
  await page.goto(`/conversaciones?pestana=bandeja&vista=${vista}&q=${numero}`);
  return page.locator('.cv-filas .cv-fila');
}

/** El texto que queda cuando nada coincide con lo buscado. */
export const sinResultados = (numero: string): string => `No encontramos ningún chat con «${numero}».`;

/** 51923987982 → «+51 923 987 982», como lo escribe la lista. */
export const legible = (n: string): string => `+${n.slice(0, 2)} ${n.slice(2, 5)} ${n.slice(5, 8)} ${n.slice(8)}`;

/** Los chats de todos los números («Todos juntos»), sin buscar nada: ahí no salen los automáticos de postulantes. */
export async function filasDeTodos(page: Page): Promise<Locator> {
  const respuesta = page.waitForResponse((r) => r.url().includes('/api/bandeja/conversaciones?'));
  await page.goto('/conversaciones?numero=todos');
  expect((await respuesta).status()).toBe(200);
  await expect(page.getByText('Cargando los chats…')).toHaveCount(0);
  return page.locator('.cv-filas .cv-fila');
}

/** En «Todos juntos», deja solo los chats de una red o de una de sus cuentas: «WhatsApp», «Instagram» o «Instagram @cuenta». */
export async function verSolo(page: Page, origen: string): Promise<void> {
  await quitarFiltro(page);
  await page.getByRole('button', { name: 'Más filtros' }).click();
  await page.getByRole('menuitem', { name: origen, exact: true }).click();
}

/** Vuelve a todos los chats, si se estaba viendo solo una parte. */
export async function quitarFiltro(page: Page): Promise<void> {
  const volver = page.getByRole('button', { name: /^Volver a todos los chats/ });
  if (await volver.isVisible()) await volver.click();
}

/** La ficha del contacto (de dónde vino, el pase, el puntaje), que se abre tocando el nombre del chat. */
export async function abrirFicha(page: Page): Promise<void> {
  const quien = page.locator('app-cabecera-chat .quien');
  await expect(quien).toBeVisible();
  if ((await quien.getAttribute('aria-expanded')) !== 'true') await quien.click();
  await expect(page.locator('app-ficha-chat')).toBeVisible();
}

/** «Exportar a Excel» está en el menú de los chats. */
export async function abrirExportar(page: Page): Promise<void> {
  await page.getByRole('button', { name: 'Más opciones' }).click();
  await page.getByRole('menuitem', { name: 'Exportar a Excel' }).click();
}
