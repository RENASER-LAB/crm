# E2E de la bandeja con Playwright

Pruebas repetibles de `conversation-ui` contra el preview de un trabajo del harness (API, worker y
bandeja propios, clon de `renaser_conversation`). Corren headless en el Google Chrome instalado.
Los flujos Maestro de `conversation-service/e2e/` siguen siendo el ensayo con simulador.

```bash
cd e2e/playwright
npm ci
E2E_BASE_URL=http://localhost:<puerto-web> E2E_API_URL=http://127.0.0.1:<puerto-api> \
  E2E_USUARIO=<operador> E2E_CLAVE=<clave> npm test
```

| Variable | Qué es |
|---|---|
| `E2E_BASE_URL` | URL de la bandeja del trabajo (`${URL_WEB}`). Obligatoria: no hay valor por defecto. |
| `E2E_API_URL` | API del trabajo (`http://127.0.0.1:${PORT_API}`). La usan `postulantes.spec.ts` y `postulantes-recorrido.spec.ts` para hacer de EX y de Meta. |
| `E2E_USUARIO`, `E2E_CLAVE` | Operador ficticio del snapshot sintético: `operador-e2e` / `solo-desarrollo-e2e`, ámbito `renaser-demo`, todos los scopes. Fixture pública que solo existe en ese snapshot; nunca credenciales reales. |

`postulantes.spec.ts` (spec 007) necesita la API y el worker con `CONVERSATION_EX_MODE=fake`: crea
su propia conversación de postulante con una espera firmada (`/v1/ex/esperas`, secreto
`solo-desarrollo-ex-entrada`) y un mensaje entrante firmado (`/webhooks/whatsapp`, secreto
`solo-desarrollo-firma`), con un número distinto en cada corrida, y comprueba que la bandeja no la
muestra por defecto pero sí con «Postulantes», y que las métricas no la cuentan.

`postulantes-recorrido.spec.ts` (spec 007) pide lo mismo (EX simulado, canal falso de Meta y la
cuenta `renaser-demo` como único número en NUEVO) y recorre el resto: anuncio, bienvenida,
novedades, aviso y baja; llamadas sin firma válida; anuncio caducado; botón de un vinculado; tope
diario, revocación y proceso terminado; y la bandeja con «Postulantes» al paginar y con quien
espera a una persona. Cada prueba usa sus propios números y postulaciones y no limpia lo que crea:
las conversaciones de postulantes quedan en el clon, ocultas de la bandeja por defecto salvo la que
la última prueba deja esperando a una persona (`PENDIENTE_HUMANO`), que sí aparece sin filtro.

El informe JUnit queda en `.harness/reports/e2e-junit.xml`, fuera de `test-results/` (Playwright lo
vacía al arrancar). Una sola ejecución por clon (`workers: 1`).
