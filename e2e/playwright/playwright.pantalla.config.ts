import { existsSync } from 'node:fs';
import path from 'node:path';
import { defineConfig } from '@playwright/test';

// La pantalla de Conversaciones, sin CRM ni bot: `simulado/servidor.mjs` sirve la consola compilada y contesta con datos inventados.
// Se corre con `npm run test:pantalla`. Ver «Conversaciones sin CRM ni bot» en el README.
const dist = path.resolve(process.env.E2E_DIST ?? path.join(__dirname, '../../crm-ui/dist/crm-ui/browser'));
if (!existsSync(path.join(dist, 'index.html'))) {
  throw new Error(`No está la consola compilada en ${dist}. Corre antes «npx ng build» en crm-ui.`);
}
const puerto = Number(process.env.E2E_PUERTO_PANTALLA ?? 4419);
const baseURL = `http://127.0.0.1:${puerto}`;

export default defineConfig({
  testDir: 'tests',
  testMatch: ['conversaciones-pantalla.spec.ts', 'archivos-pantalla.spec.ts', 'stickers-pantalla.spec.ts'],
  // Todas las pruebas usan los mismos datos, que cada una deja como al principio.
  workers: 1,
  fullyParallel: false,
  forbidOnly: true,
  retries: 0,
  outputDir: 'test-results/pantalla',
  reporter: [['list'], ['junit', { outputFile: '.harness/reports/e2e-pantalla-junit.xml' }]],
  use: {
    baseURL,
    locale: 'es-PE',
    timezoneId: 'America/Lima',
    serviceWorkers: 'block',
    ...(process.env.E2E_NAVEGADOR === 'chromium' ? {} : { channel: 'chrome' }),
    // Un micrófono de mentira que pita, sin preguntar por el permiso.
    launchOptions: { args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'] },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'computadora', grep: /en la computadora/, use: { viewport: { width: 1440, height: 900 } } },
    { name: 'celular', grep: /en el celular/, use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 2 } },
  ],
  webServer: {
    command: `node simulado/servidor.mjs "${dist}" ${puerto}`,
    url: `${baseURL}/__enviados`,
    // Uno que ya estuviera abierto podría servir otra versión de la consola.
    reuseExistingServer: false,
  },
});
