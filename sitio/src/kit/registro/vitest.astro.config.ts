// Pruebas que renderizan Registro.astro con el contenedor de Astro y lo montan en happy-dom.
// No carga astro.config.mjs (ese exige un EVENTO): estos componentes reciben todo por locals.
// Uso (desde sitio/): npx vitest run --config src/kit/registro/vitest.astro.config.ts
import { getViteConfig } from 'astro/config';
import { fileURLToPath } from 'node:url';

export default getViteConfig(
  { test: { include: ['src/kit/registro/**/*.astro-test.ts'], environment: 'happy-dom', testTransformMode: { ssr: ['**/*'] } } } as any,
  { configFile: false, root: fileURLToPath(new URL('../../../', import.meta.url)) },
);
