import { defineConfig } from 'vitest/config';

// Las pruebas de lógica corren en Node; un archivo puede pedir DOM con `// @vitest-environment happy-dom`.
export default defineConfig({
  test: { include: ['src/**/*.test.ts', 'test/**/*.test.ts'], environment: 'node' },
});
