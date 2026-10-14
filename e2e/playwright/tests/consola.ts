import { expect, type Locator, type Page } from '@playwright/test';

// La consola del CRM (spec 011): «Conversaciones» → pestaña «Bandeja», que atiende al bot por el proxy
// /api/bandeja del CRM. Reemplaza a la bandeja aparte (conversation-ui, puerto 8443), retirada.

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
 * Busca un teléfono en la Bandeja: en «Todas» (sin postulantes, como la bandeja por defecto) o en
 * «Postulantes». Devuelve las filas de la lista.
 */
export async function buscarEnLaBandeja(page: Page, numero: string, postulantes = false): Promise<Locator> {
  const vista = postulantes ? 'postulantes' : 'todas';
  await page.goto(`/conversaciones?pestana=bandeja&vista=${vista}&q=${numero}`);
  return page.locator('.cv-filas .cv-fila');
}

/** El texto que deja la Bandeja cuando el teléfono buscado no está en esa vista. */
export const SIN_RESULTADOS = 'Ninguna conversación con ese teléfono.';
