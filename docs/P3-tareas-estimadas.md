# Persona 3 — Tareas con finalidad y estimación

> Desglose ejecutable de `P3-consola-y-escaner.md`. Las rutas y campos salen de `contracts/openapi-crm.yaml`; donde un doc viejo (01/02/05/10) diga otra cosa, gana el contrato.
> Estimaciones en minutos de trabajo enfocado. ✅ hecho · 🔄 en curso · ⬜ pendiente · ⏳ depende de otro.

## Hora 0 — 14 sep · ~75 min

| # | Tarea | Finalidad | Min | Estado |
|---|---|---|---|---|
| H0.1 | Angular 22 en `crm-ui/` + `@angular/pwa` + deps (`html5-qrcode`, `@noble/ed25519`, `idb`) | Base del proyecto; el service worker es lo que permite reabrir la app sin red en la puerta | 20 | ✅ |
| H0.2 | Cliente `core/api/` generado con `ng-openapi-gen` + script `npm run api:gen` | Cumplir la regla "no se escribe a mano"; regenerar cuando P2 cambie el contrato | 10 | ✅ |
| H0.3 | `proxy.conf.json` (`/api` → `:8080`), `npm run start:lan` (HTTPS, cámara en celular), `npm run mock` (Prism) | Trabajar sin CORS y sin esperar los controllers de P2 | 10 | ✅ |
| H0.4 | Shell: `HttpClient`, rutas lazy (`/asistentes`, `/asistentes/:id`, `/metricas`, `/escaner` fullscreen), layout, idioma es | Estructura de features con un dueño único por carpeta | 20 | ✅ |
| H0.5 | Verificación: `ng build` verde y `ng serve` + mock listando asistentes | CP0: el proceso arranca y habla con el contrato | 10 | ✅ |
| H0.6 | Commit en `Andy` y primer PR a `main` | Regla del equipo: merge 2 veces al día | 5 | 🔄 commiteado, falta PR |

## Día 1 — 14 sep · meta CP1 18:00 · ~300 min

Orden para llegar al CP1: D1.1 → D1.2 → D1.4 → D1.8. El resto se hace después del CP1, en la noche.

| # | Tarea | Finalidad | Min | Estado |
|---|---|---|---|---|
| D1.1 | Lista de asistentes con `resource()`: búsqueda con debounce, filtro por los 7 estados, paginación, badge de color por estado | `GET /api/asistentes`; es lo que se ve en el CP1 | 45 | ✅ |
| D1.2 | Detalle: cabecera con estado y días, tabla de envíos (plantilla, `sendAt`, estado) y de escaneos (día, hora, modo `QR`/`MANUAL`) | `GET /api/asistentes/{id}`; base para reenviar QR y check-in manual del Día 2 | 45 | ✅ |
| D1.3 | Ajustes locales: `dispositivoId` (UUID persistido), `staffUsuario` y estado de la cola, en `/ajustes` | El contrato los exige y no hay login; los pide el escaneo y el check-in manual | 20 | ✅ |
| D1.4 | Selector de evento en la barra: `GET /api/eventos` | `eventoId` es el filtro de la lista y la ruta de métricas | 15 | ✅ funciona contra el backend real |
| D1.5 | Panel de métricas: 5 tiles grandes (registrados, confirmados, dentro, no-show, respondieron) + tabla por día, auto-refresh 15 s, tipografía de proyector | `GET /api/eventos/{id}/metricas`; se proyecta en la demo | 60 | ✅ |
| D1.6 | Escáner Día 1: cámara trasera con `html5-qrcode`, lectura del QR, pantalla completa sin scroll, auto-reset y toque para seguir; muestra el token crudo | Validar permisos de cámara y HTTPS en un celular real hoy, no el 15 | 60 | ✅ |
| D1.7 | Prueba en celular por LAN con `npm run start:lan`. Los QR de prueba salen de `npm run qr:prueba` | Descubrir hoy los problemas de cámara/HTTPS | 20 | 🔄 probado en webcam de escritorio; falta el celular |
| D1.8 | CP1: apuntar al backend real de P2 en perfil `dev` y ver en la lista al asistente creado por `POST /api/intake` | Punto de control obligatorio de las 18:00 | 15 | ✅ |
| D1.9 | Commit/merge a `main` (2.º del día) | Regla del equipo | 10 | ⬜ |

## Día 2 — 15 sep · meta CP3 19:00 · ~370 min

| # | Tarea | Finalidad | Min | Estado |
|---|---|---|---|---|
| D2.1 | `TicketVerifier`: split por `.`, base64url → bytes, Ed25519 con Web Crypto y fallback `@noble/ed25519`, comprobar `e > now` | La puerta valida sin internet (`ticket-format.md`) | 60 | ✅ |
| D2.2 | `PublicKeyStore`: `GET /api/checkin/clave-publica` al arrancar con red, cache en IndexedDB, aviso visible si no hay clave | Sin clave cacheada no hay validación offline | 25 | ✅ |
| D2.3 | Fixture cruzado con P2: un token firmado por Java verificado por la UI | Es el error de integración más probable del proyecto | 20 | ✅ token real de Java verificado; la clave llega en SPKI |
| D2.4 | Cola offline `ScanQueue` en IndexedDB: persistir **antes** de enviar, `POST /api/checkin/scan` uno a uno, `POST /api/checkin/scan/lote` al evento `online`, correlación por `token` con respaldo por orden | Cerrar la app a mitad de la cola no pierde ingresos | 75 | ✅ |
| D2.5 | Lista local de tokens escaneados (por `t` del payload) con hora → amarillo local en el segundo escaneo | CP3: segundo escaneo del mismo QR → amarillo con hora, sin red | 20 | ✅ |
| D2.6 | Pantalla de resultado: verde + NOMBRE + "PASA" / amarillo + "YA ENTRÓ a las HH:MM" / rojo + "NO VÁLIDO"; fondo completo, vibración, auto-reset en 2–3 s, **cero diálogos** | Legible a 2 metros con poca luz | 45 | ✅ hecho junto con D1.6 |
| D2.7 | El servidor manda: si local dijo `VALIDO` y el servidor `YA_ESCANEADO`, mostrar la corrección y actualizar la lista local | Passback entre dispositivos | 20 | ✅ |
| D2.8 | Consola: botón **reenviar QR** con selección de día, `POST /reenviar-qr` → `202` + aviso | Operación del staff | 25 | ✅ |
| D2.9 | Consola: **check-in manual** con motivo obligatorio (mín. 5 caracteres) + `staffUsuario`; botón deshabilitado sin motivo | Criterio de terminado n.º 5 | 30 | ✅ |
| D2.10 | Prueba modo avión completa: cargar con red → avión → escanear → cerrar app → reabrir → volver red → ver sync del lote | CP3 | 30 | ✅ verificada contra el backend real |
| D2.11 | Commits/merges 2× + PR revisado por otra área | Regla del equipo | 20 | ⬜ |

## Día 3 — 16 sep · ensayo

| # | Tarea | Finalidad | Min |
|---|---|---|---|
| D3.1 | Ensayo completo ×2 con `demo-minutos`, sin tocar código; solo se corrige lo que falle en el ensayo | CP4 | 90 |

## Decisiones tomadas en el escáner

- **El amarillo lleva texto oscuro.** Un ámbar apagado con texto blanco se
  confunde con el rojo a dos metros con poca luz. Cambiar también el color del
  texto da una segunda señal además del fondo.
- **En el estado amarillo manda "YA ENTRÓ a las HH:MM"**, no el nombre. Lo
  urgente es que esa persona ya pasó; el nombre solo confirma de quién se trata.
- **La cámara se apaga al salir de la pantalla** y se pide `wakeLock` mientras
  se escanea: en la puerta la pantalla no puede dormirse entre persona y persona.
- **El lector se pausa al primer acierto.** Un QR a la vista dispara la lectura
  muchas veces por segundo; sin pausa se procesaría el mismo token decenas de veces.
- **La clave pública se acepta en las dos formas**, 32 bytes crudos o SPKI DER de
  44, detectadas por longitud. El contrato dice solo "base64" y Java entrega SPKI
  mientras `@noble` espera crudos. Aceptar ambas es la diferencia entre que el
  escáner funcione el día del evento o no.
- **Un ticket vencido se envía igual si hay red.** El veredicto local es rojo,
  pero un celular con la hora corrida no puede dejar a alguien fuera por su
  cuenta: el servidor tiene la última palabra. Una firma inválida sí es
  definitiva en local, porque no depende del reloj.
- **Sin nombre en el verde offline.** El token no lleva PII por diseño, así que
  sin red la pantalla dice PASA sin nombre. El nombre llega cuando responde el
  servidor y queda guardado para el siguiente escaneo de ese mismo ticket.

## Herramienta de apoyo

`npm run qr:prueba` imprime en el terminal códigos QR firmados con Ed25519
—válido, vencido y con la firma alterada— más la clave pública en los dos
formatos. Sirve para probar el escáner antes de que P2 entregue los suyos, y
para el ensayo del 16. Con `-- --guardar` reutiliza la misma clave entre
corridas. La clave privada no se commitea.

## Rendimiento del lector

La librería no decodifica sobre el vídeo a resolución nativa: recorta la región
y la dibuja en un lienzo **del tamaño de la caja de escaneo en píxeles CSS**.
Esa caja es, literalmente, la resolución de decodificación. Ajustes aplicados:

- `disableFlip: true`. Cada fotograma fallido se reintentaba con la imagen
  espejada, el doble de trabajo. Un QR en pantalla frente a la cámara nunca
  llega espejado.
- `fps` de 10 a 24 y caja del 80 % al 90 % del lado menor, con mínimo 300 px.
- `formatsToSupport` solo QR y detector nativo donde exista (en Android sí, en
  Chrome para Linux no).

**Tamaño del token (pedido a P2).** El payload lleva `a` (asistenteId) y `d`
(diaEventoId) que el servidor no necesita: resuelve todo por `t`, y
`ticket_checkin` ya guarda ambos. El escáner tampoco los usa. Quitarlos:

| Payload | Caracteres | Módulos |
|---|---|---|
| Actual (`v,t,a,d,e`) | 289 | 57×57 |
| Sin `a` ni `d` | 174 | 45×45 |
| Binario | 115 | 37×37 |

Menos módulos es lectura más rápida y a más distancia. No es urgente para el 16
si el celular de la puerta lee bien, porque ahí hay autoenfoque y detector
nativo; es la mejora obvia después.

## Pedidos a P2 (hoy)

1. Controllers sembrados mergeados en `main` (hasta entonces: `npm run mock`).
2. Schema de respuesta de `GET /api/eventos` en el contrato.
3. `token` como `required` en `ScanResult` para correlacionar el lote.
6. **`dias` del asistente con `{ diaEventoId, fecha }`, y `eventoId` en el
   detalle.** Hoy `GET /api/asistentes/{id}` devuelve fechas sueltas, pero
   `reenviar-qr` y `checkin/manual` piden `diaEventoId`. La UI lo resuelve
   cruzando contra `porDia` de las métricas del evento activo, que es un rodeo:
   obliga a tener un evento elegido y a pedir métricas para operar sobre una
   persona. Con este cambio se borra `core/eventos/dias-store.ts` entero.
7. **`format: uuid` en `Metricas.porDia[].diaEventoId`.** Es el único
   `diaEventoId` del contrato sin formato, así que el mock genera la cadena
   `"string"` ahí y luego rechaza esa misma cadena al enviarla a
   `checkin/manual`. Bloquea probar esas dos acciones contra el mock.
4. Formato exacto de `publicKey`: raw 32 bytes o SPKI DER; base64 estándar; y si el base64url del token lleva padding.
5. Un token firmado de ejemplo + su clave pública para el test cruzado (D2.3).

## El escáner de la puerta corre la compilación de PRODUCCIÓN

`ng serve` es compilación de desarrollo y ahí el service worker queda
desactivado (`enabled: !isDevMode()`). Sin él, cerrar la app sin red no vuelve a
cargar, que es justo lo que promete la puerta. El dispositivo de la puerta debe
correr `npm run build && npm run servir:prod`, nunca `ng serve`.

El registro pasó a `registerImmediately`: esperar a que la app se estabilice, o
hasta 30 s, dejaba una ventana en la que abrirla y perder señal significaba no
poder reabrirla.

## Verificación de los dos criterios offline (15 sep)

Contra el backend real de P2, con tokens firmados por Java:

| Comprobación | Resultado |
|---|---|
| Valida sin red | `VALIDO` en 3 ms, sin llamada al servidor |
| Verde sin nombre sin red | Correcto: el token no lleva PII |
| Ingreso encolado en IndexedDB | 1 pendiente, persistido en disco |
| El servidor no sabía nada aún | 0 escaneos |
| Tras reabrir la app | Cola vaciada sola, 0 pendientes |
| Hora registrada en el servidor | 14:15:00 — la del escaneo, no la del envío (14:15:37) |

## Pruebas automatizadas (15 sep)

`npm test` · 40 pruebas en 4 archivos, sobre la lógica que no necesita ni
cámara ni navegador:

| Archivo | Qué fija |
|---|---|
| `ticket.spec.ts` | base64url con y sin relleno, caracteres `-` y `_`, firma de 64 bytes, payload sin reserializar, vencimiento en segundos contra milisegundos |
| `verificador-ticket.spec.ts` | clave SPKI de 44 y cruda de 32, firma real de Java aceptada, firma alterada rechazada, sin clave no valida, respaldo sin Ed25519 nativo |
| `cola-escaneos.spec.ts` | contra IndexedDB real: reabrir la app conserva la cola, correlación por token y por orden, lo no confirmado se conserva, la hora es la del escaneo |
| `fechas.spec.ts` | una fecha sin hora no corre de día por zona horaria |

Los vectores de `ticket` y `verificador` se generaron con las primitivas
Ed25519 de Node, las mismas que usa Java. No comprueban que el código se
entienda consigo mismo, sino que entiende lo que firma la otra implementación.

**Comprobadas por mutación.** Al quitar la conversión de segundos a
milisegundos y la traducción de base64url, fallaron 8 pruebas. Una suite que no
puede fallar no sirve de nada.

El criterio 4, cerrar la aplicación a mitad de la cola, ya no depende de que
alguien se acuerde de probarlo a mano en un celular.

## Deuda conocida en `crm-ui`

Encontrada al revisar, sin corregir todavía:

- **La cola no limita reintentos.** `EscaneoPendiente.intentos` se escribe en
  cero y no se lee nunca. Un escaneo que el servidor rechace de forma
  permanente se reenvía en cada sincronización, para siempre.
- **Sincroniza en un único lote.** Tras una caída larga en una puerta
  concurrida, cientos de ingresos salen en una sola petición; si falla, no se
  sincroniza ninguno.
- **La lista de ya escaneados no se purga.** Crece evento tras evento en el
  dispositivo.
- **Sin autenticación.** `staffUsuario` es texto libre. Aceptable para la
  demo, agujero en producción.

## Terminado cuando

1. `npm run api:gen` deja `core/api/` sin cambios y compila · 2. El lector valida con modo avión · 3. Los tres estados se distinguen a dos metros · 4. Cerrar la app a mitad de la cola no pierde ingresos · 5. Check-in manual sin motivo es imposible desde la UI.
