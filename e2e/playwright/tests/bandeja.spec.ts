import { expect, test } from '@playwright/test';

// Operador ficticio del snapshot sintético (ver ../README.md). Sin variables no se adivina nada.
function variable(nombre: string): string {
  const valor = process.env[nombre];
  if (!valor) {
    throw new Error(`Define ${nombre}`);
  }
  return valor;
}

test('un operador entra y ve la bandeja de conversaciones', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Ingresar a atención' })).toBeVisible();
  await page.getByLabel('Usuario').fill(variable('E2E_USUARIO'));
  await page.getByLabel('Contraseña').fill(variable('E2E_CLAVE'));
  await page.getByRole('button', { name: /^Ingresar/ }).click();
  await expect(page.getByRole('heading', { name: 'Conversaciones' })).toBeVisible();
});

test('con credenciales incorrectas no se abre la bandeja', async ({ page }) => {
  await page.goto('/');
  // Un usuario inexistente por corrida: el login limita cinco intentos por usuario e IP y no se
  // debe bloquear al operador de prueba.
  await page.getByLabel('Usuario').fill(`inexistente-${Date.now()}`);
  await page.getByLabel('Contraseña').fill('no-es-la-clave');
  await page.getByRole('button', { name: /^Ingresar/ }).click();
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Conversaciones' })).toHaveCount(0);
});
