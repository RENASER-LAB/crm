# E2E de la consola con Playwright

Pruebas repetibles de la consola del CRM —«Conversaciones», pestaña «Bandeja», que atiende al bot por
`/api/bandeja` (spec 011)— con el bot de un trabajo del harness (API y worker propios, clon de
`renaser_conversation`). La bandeja aparte se retiró en la spec 011 y sus casos de postulantes se
portaron aquí. Corren headless en el Google Chrome instalado, o en el Chromium de Playwright con
`E2E_NAVEGADOR=chromium`. Los flujos Maestro de `conversation-service/e2e/` siguen siendo el ensayo con
simulador.

```bash
cd e2e/playwright
npm ci
E2E_BASE_URL=http://127.0.0.1:<puerto-consola> E2E_API_URL=http://127.0.0.1:<puerto-api> \
  E2E_USUARIO=<operador> E2E_CLAVE=<clave> npm test
```

| Variable | Qué es |
|---|---|
| `E2E_BASE_URL` | La consola (`ng serve` con el proxy a un CRM con `RENASER_CONVERSACION_BANDEJA_HABILITADA=true` contra ese bot). Obligatoria: no hay valor por defecto. |
| `E2E_API_URL` | API del bot (`http://127.0.0.1:${PORT_API}`). Las pruebas hacen de EX y de Meta contra ella. |
| `E2E_USUARIO`, `E2E_CLAVE` | Operador del bot para leer por la API. El del snapshot sintético: `operador-e2e` / `solo-desarrollo-e2e`, todos los scopes. Fixture pública; nunca credenciales reales. |
| `E2E_CLAVE_PANEL` | Clave del panel para entrar a la consola. En local el CRM no la comprueba (por defecto, `clave-local`). |
| `E2E_CUENTA_EXTERNA`, `E2E_SECRETO_META` | Cuenta del canal y firma de Meta del bot, si no son las del snapshot (`111`, `solo-desarrollo-firma`). |

Ensayado el 14/10/2026 contra la pila local de la paridad de la spec 011: 7/7.

`postulantes.spec.ts` (spec 007) necesita la API y el worker con `CONVERSATION_EX_MODE=fake`: crea
su propia conversación de postulante con una espera firmada (`/v1/ex/esperas`, secreto
`solo-desarrollo-ex-entrada`) y un mensaje entrante firmado (`/webhooks/whatsapp`), con un número
distinto en cada corrida, y comprueba que la consola no la muestra en «Todas» pero sí en «Postulantes»
al buscar ese teléfono, y que las métricas no la cuentan.

`postulantes-recorrido.spec.ts` (spec 007) pide lo mismo (EX simulado, canal falso de Meta y la
cuenta `renaser-demo` como único número en NUEVO) y recorre el resto: anuncio, bienvenida,
novedades, aviso y baja; llamadas sin firma válida; anuncio caducado; botón de un vinculado; tope
diario, revocación y proceso terminado; y la bandeja con «Postulantes» al paginar y con quien
espera a una persona. Cada prueba usa sus propios números y postulaciones y no limpia lo que crea:
las conversaciones de postulantes quedan en el clon, ocultas de la bandeja por defecto salvo la que
la última prueba deja esperando a una persona (`PENDIENTE_HUMANO`), que sí aparece sin filtro.

`postulantes-eventos.spec.ts` (spec 014) pide lo mismo y además el CRM (`E2E_CRM_URL`, gestión de eventos
encendida): publica un evento propio de la corrida (despublica antes los de corridas anteriores de este archivo,
que empiezan por «A Charla postulantes e2e») y espera a que el bot lo lea del feed (hasta ~3 min). Recorre la lista
«Ver opciones», «📅 Eventos de RENASER» igual que «📅 Próximos eventos», «📝 Inscribirme» con la inscripción completa
por texto mientras EX manda un aviso y una espera, la vuelta con «¿Cómo va mi postulación?», «🙋 Hablar con alguien»
en la Bandeja y la baja por la lista. Sus pruebas de vacante, etapas y resultados (horario, sueldo no publicado,
etapas, dos postulaciones con el mismo título, prueba vencida y un descarte) detectan la versión del contrato con EX
y comprueban la activa: con `CONVERSATION_EX_VERSION=2` (el preview del harness), los hechos del EX simulado (los
contextos salen de `conversation-service/src/renaser_conversacion/infraestructura/ex_fake_contextos.json`, o de
`CONVERSATION_EX_FAKE_CONTEXTO`); con la 1, que esa información no está disponible (AC-38). No se omite ninguna.
`postulantes-recorrido.spec.ts` hace lo mismo con «¿Cómo va mi proceso?»: novedades con v1 y la etapa y lo que le
toca con v2.

El informe JUnit queda en `.harness/reports/e2e-junit.xml`, fuera de `test-results/` (Playwright lo
vacía al arrancar). Una sola ejecución por clon (`workers: 1`).

## Conversaciones sin CRM ni bot

`tests/conversaciones-pantalla.spec.ts`, `tests/archivos-pantalla.spec.ts` (mandar fotos, documentos y notas de voz, con un micrófono falso de
Chrome) y `tests/stickers-pantalla.spec.ts` (mandar, guardar y crear stickers) prueban la pantalla de los chats en computadora (1440 × 900) y en celular (390 × 844, con toque).
No necesita el CRM, el bot, bases de datos ni las variables de arriba: `simulado/servidor.mjs` sirve la consola ya compilada y contesta
como el CRM, con personas y mensajes inventados. Nada sale a internet.

```bash
cd crm-ui && npx ng build          # la consola que se va a probar
cd ../e2e/playwright
npm run test:pantalla              # todas, en los dos tamaños
npm run test:pantalla -- --project=celular
```

El servidor se levanta y se apaga solo, en el puerto 4419 (`E2E_PUERTO_PANTALLA` lo cambia). `E2E_DIST` apunta a otra consola compilada.
Cada prueba vuelve a los datos del principio, así que se puede repetir las veces que haga falta. La red lenta y los cortes los hace
Playwright con rutas. El informe queda en `.harness/reports/e2e-pantalla-junit.xml`. `npm test` no incluye estas pruebas. Tarda unos cuatro minutos.

## Etapas y Pixel de Meta en landings externas (spec 025)

`tests/medicion-landings.spec.ts` recorre los seis casos de «Verificación» contra el CRM del trabajo en perfil `dev`
(`E2E_CRM_URL`) y la consola (`E2E_BASE_URL`): subir un HTML con Pixel y configurar sus etapas; servir la página final
desde otro origen local que simula Systeme.io (visitar, bajar, tocar WhatsApp e inscribirse, con un `fbq` falso); cambiar
una etapa sin tocar la página; Meta simulado con «Actualizar ahora» y los errores 190 y 10; la vista previa sin registrar
nada; y una landing del generador publicada con su Pixel real y otra en modo de prueba (con la misma petición que manda el
panel del generador). Meta es la Graph API simulada del propio CRM (`/dev/meta-graph`, solo con
`renaser.meta-anuncios.simulada=true`, que pone el perfil `dev`). El Pixel (`connect.facebook.net`), WhatsApp y la
dirección del CRM escrita en la página final se atienden con rutas de Playwright: nada sale a internet. Antes de
empezar compila `crm-ui/public/landing/registro.js` (`crm-ui/tools/construir-guion.mjs`, necesita `npm ci` en
`crm-ui`), que el perfil `dev` lee si el jar se construyó sin la consola. Repetible sobre el mismo clon: cada corrida
crea sus eventos, sus Pixel y su prefijo, y al terminar despublica sus eventos (y los que dejó una corrida anterior de
este archivo) para que no salgan en la lista de próximos eventos del bot que usan las demás pruebas. Las capturas quedan
en `E2E_CAPTURAS`.

## Grupos de WhatsApp por zona (spec 013)

`tests/grupos.spec.ts` recorre de punta a punta, **sin gastar nada** (motor y canal falsos): el equipo crea los
grupos en Ajustes (Arequipa, Cusco, Fuera del Perú y, después, Tacna), cada campaña elige el suyo, y la persona escribe
por el webhook firmado de Meta y recibe el enlace de **su ciudad** (ciudad conocida sin preguntar, campaña de otra
ciudad con dos botones, mudanza, Tacna sin grupo, Chile). No usa las variables de arriba: levanta su propia pila
(CRM en perfil `dev` contra 15435, bot contra 15434 en un esquema efímero y `ng serve`, en puertos libres) con
`pila-grupos.py` y la apaga al terminar.

```bash
flock <candado-de-bases-y-puertos> env E2E_NAVEGADOR=chromium e2e/playwright/correr-grupos.sh <carpeta-de-salida>
```

Necesita el JAR (`./mvnw -DskipTests package`), `.keys/dev-ed25519.json`, `npm ci` en `crm-ui` y aquí, y las bases de
ensayo encendidas. Las capturas quedan en `<carpeta-de-salida>/capturas`. Tarda unos 5 minutos: el bot lee el feed del
CRM cada 60 s y la prueba espera dos veces.
