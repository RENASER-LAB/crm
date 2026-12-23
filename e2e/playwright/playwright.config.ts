import { defineConfig } from '@playwright/test';

// E2E repetibles de la consola del CRM (pestaña «Bandeja» de Conversaciones) con el bot de un trabajo
// del harness.
// Sin E2E_BASE_URL no arranca: nunca apunta por defecto a un entorno compartido.
const baseURL = process.env.E2E_BASE_URL;
if (!baseURL) {
  throw new Error('Define E2E_BASE_URL con la URL de la consola del CRM');
}

export default defineConfig({
  testDir: 'tests',
  // Esa trae su propio servidor simulado y su configuración: `playwright.pantalla.config.ts`.
  testIgnore: 'conversaciones-pantalla.spec.ts',
  // Una sola ejecución por clon: los tests comparten la base del trabajo.
  workers: 1,
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  // El JUnit vive fuera de test-results/, que Playwright vacía al arrancar.
  reporter: [['list'], ['junit', { outputFile: '.harness/reports/e2e-junit.xml' }]],
  use: {
    baseURL,
    // El Google Chrome instalado, sin descargar navegadores. Headless por defecto. Con
    // E2E_NAVEGADOR=chromium, el Chromium que trae Playwright (si ya está descargado).
    ...(process.env.E2E_NAVEGADOR === 'chromium' ? {} : { channel: 'chrome' }),
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
});
