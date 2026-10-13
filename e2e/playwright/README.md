# E2E de la bandeja con Playwright

Pruebas repetibles de `conversation-ui` contra el preview de un trabajo del harness (API, worker y
bandeja propios, clon de `renaser_conversation`). Corren headless en el Google Chrome instalado.
Los flujos Maestro de `conversation-service/e2e/` siguen siendo el ensayo con simulador.

```bash
cd e2e/playwright
npm ci
E2E_BASE_URL=http://localhost:<puerto-web> E2E_USUARIO=<operador> E2E_CLAVE=<clave> npm test
```

| Variable | Qué es |
|---|---|
| `E2E_BASE_URL` | URL de la bandeja del trabajo (`${URL_WEB}`). Obligatoria: no hay valor por defecto. |
| `E2E_USUARIO`, `E2E_CLAVE` | Operador ficticio del snapshot sintético: `operador-e2e` / `solo-desarrollo-e2e`, ámbito `renaser-demo`, todos los scopes. Fixture pública que solo existe en ese snapshot; nunca credenciales reales. |

El informe JUnit queda en `.harness/reports/e2e-junit.xml`, fuera de `test-results/` (Playwright lo
vacía al arrancar). Una sola ejecución por clon (`workers: 1`).
