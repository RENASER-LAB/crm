# P2 — Informe de QA

Revisión adversarial de lo que construyó P2: recorrido completo contra la base real, intentos
deliberados de romperlo, contraste endpoint por endpoint contra `contracts/openapi-crm.yaml` y
documentación navegable con Scalar.

**Entorno de la verificación.** Postgres de `docker-compose` (contenedor `renaser-crm-db`, puerto
host **5434**, esquema `crm`), app levantada con
`SERVER_PORT=8081 ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`, y pruebas automatizadas
con perfil `test` (H2 en modo PostgreSQL aplicando el mismo `V1__schema.sql` por Flyway).

**Punto de partida:** `./mvnw clean verify` en verde con 75 pruebas.
**Punto de llegada:** `./mvnw clean verify` en verde con **90 pruebas** (40 unitarias + 50 de
integración). 15 pruebas nuevas, todas nacidas de un fallo real.

---

## 1. Resumen

| | |
|---|---|
| Hallazgos **arreglados** (código de P2, bajo riesgo, con prueba que los cubre) | **4** |
| Hallazgos **solo reportados** (de otra persona, del contrato, o decisión de producto) | **9** |
| Diferencias contrato vs. código | **7** |
| Criterios de "Terminado cuando" de `docs/P2-dominio-y-verdad.md` | **5 de 6 comprobados; el 6º no depende de P2** |

Sobre los seis criterios de aceptación:

| # | Criterio | |
|---|---|---|
| 1 | Controllers en `main` que desbloquean a P3 | ✅ los 10 endpoints responden con datos reales |
| 2 | Registro sin consentimiento imposible por diseño | ✅ `422` y **cero filas** en la base |
| 3 | `BAJA` sobrevive a un registro nuevo | ✅ y a los otros tres caminos |
| 4 | Segundo escaneo ⇒ `YA_ESCANEADO` con hora | ✅ incluso con 8 escáneres simultáneos |
| 5 | Todo envío pasa por el gate y todo rechazo queda auditado | ⚠️ **el gate está bien y auditado, pero hoy no lo llama nadie** (R1). No es comprobable hasta que P1 exista |
| 6 | El token abierto en un decodificador no muestra nada de la persona | ✅ verificado byte a byte |

Lo que **funciona y aguantó todo lo que le tiré**: idempotencia del registro, normalización de
teléfonos, supresión por teléfono, terminalidad de `BAJA`, firma y verificación Ed25519,
privacidad del token, doble escaneo (incluido **en paralelo**), reemisión de QR, recarga en
caliente del vault, arranque con el vault roto o ausente, y estabilidad de la clave pública entre
reinicios.

Lo que estaba roto y **ya no lo está**: los tres endpoints de check-in devolvían `400`/`500` en
casos que el contrato obliga a resolver con `200`, y **cualquier** error de validación devolvía la
traza Java completa al cliente.

---

## 2. Hallazgos ARREGLADOS

### A1 · GRAVE — `/api/checkin/scan` devolvía `400` con el token vacío (contrato: siempre `200`)

**Qué pasaba.** `ScanRequest.token` llevaba `@NotBlank`. Un token vacío, `null`, en blanco o
ausente provocaba `MethodArgumentNotValidException` → `400`.

**Por qué importa.** `contracts/openapi-crm.yaml` congela *"Siempre 200; el resultado va en el
cuerpo"*, y la bitácora de P2 se lo prometió a P3 por escrito: *"Un código HTTP distinto de 200
significa 'no hablé con el servidor', no 'ticket inválido'"*. Con `400`, una entrada corrupta en la
cola offline del escáner se reintenta **para siempre** en vez de descartarse como inválida.

**Cómo reproducirlo (antes):**
```bash
curl -s -w " HTTP=%{http_code}\n" -X POST http://localhost:8081/api/checkin/scan \
  -H 'Content-Type: application/json' -d '{"token":"","dispositivoId":"qa"}'
# antes: HTTP=400 + traza
# ahora: {"token":"","resultado":"INVALIDO"} HTTP=200
```

**Arreglo.** Quitadas las anotaciones de validación de `ScanRequest` y el `@Valid` del parámetro en
`CheckinController.escanear`. `Ed25519TicketSigner.verify(null)` ya devolvía vacío, así que la ruta
natural es `INVALIDO`.
**Prueba:** `ContratoYRobustezIT.elEscaneoResponde200AunqueElTokenVengaVacioOAusente` y
`unTokenAbsurdoNoTumbaElEndpoint` (token de 100 KB, `.`, `a.b.c`, `' or 1=1 --`, base64 inválido).

---

### A2 · GRAVE — una entrada corrupta tumbaba **el lote entero** de la cola offline

**Qué pasaba.** `escanearLote` recibía `List<@Valid ScanRequest>`. Un solo token vacío dentro del
lote disparaba `HandlerMethodValidationException` → `400` para **todo** el lote.

**Por qué importa.** Es el peor caso posible el día del evento: el escáner vuelve de la puerta con
200 escaneos encolados, uno está corrupto, y **no sincroniza ninguno**. Y como responde `400`,
el escáner lo interpreta como "no hay servidor" y reintenta en bucle.

**Cómo reproducirlo (antes):**
```bash
curl -s -w " HTTP=%{http_code}\n" -X POST http://localhost:8081/api/checkin/scan/lote \
  -H 'Content-Type: application/json' \
  -d '[{"token":"aaa.bbb","dispositivoId":"d"},{"token":"","dispositivoId":"d"},{"token":"x.y","dispositivoId":"d"}]'
# antes: HTTP=400, cero escaneos sincronizados
# ahora: HTTP=200 con 3 resultados, en orden
```

**Arreglo.** Sin validación por elemento; cada token se resuelve por separado y su resultado va en
su posición.
**Prueba:** `ContratoYRobustezIT.unaEntradaCorruptaNoTumbaElLoteEntero` y
`elLoteDeCincuentaDevuelveCincuentaResultadosEnOrden` (50 tokens mezclados: válidos, repetidos,
vencidos y basura → 50 resultados en el mismo orden, cada uno con su token).

**Verificado además contra la base real**, 50 tokens mezclados:
`Counter({'INVALIDO': 30, 'YA_ESCANEADO': 10, 'VENCIDO': 10})`, orden preservado en las 50
posiciones.

---

### A3 · GRAVE — `/api/checkin/manual` con un `asistenteId` inexistente devolvía `500`

**Qué pasaba.** `CheckinService.manual` llamaba directo a `ticketService.emitirSiFalta(...)`, que
inserta en `ticket_checkin` con clave ajena a `asistente`. Con un id que no existe, la violación de
clave ajena subía sin traducir: `500` + `DataIntegrityViolationException` con traza.

**Por qué importa.** Es el endpoint que usa el **staff en la puerta**. Un id mal pegado o un
asistente borrado, y la persona de la puerta ve un error de servidor en vez de "esa persona no
existe". También: el caso hermano (día inexistente) sí devolvía `404`, así que la inconsistencia
era evidente.

**Cómo reproducirlo (antes):**
```bash
curl -s -w " HTTP=%{http_code}\n" -X POST http://localhost:8081/api/checkin/manual \
  -H 'Content-Type: application/json' \
  -d '{"asistenteId":"00000000-0000-0000-0000-000000000000","diaEventoId":"<DIA_REAL>","motivo":"prueba de fuego","staffUsuario":"ana"}'
# antes: HTTP=500 + org.springframework.dao.DataIntegrityViolationException...
# ahora: {"detail":"No existe el asistente 00000000-...","status":404,"title":"Not Found"} HTTP=404
```

**Arreglo.** Comprobación de existencia antes de emitir, lanzando `RecursoNoEncontradoException`
(la misma que ya usaba el día). Añadido además un manejador de `DataIntegrityViolationException`
que traduce a `409` limpio cualquier choque futuro con la base.
**Prueba:** `ContratoYRobustezIT.elCheckinManualDeUnAsistenteInexistenteEs404`.

---

### A4 · GRAVE — todos los errores devolvían la **traza Java completa** al cliente

**Qué pasaba.** `application.yaml` ya tenía `server.error.include-stacktrace: never`, pero
**DevTools** (en el `pom.xml`, activo al arrancar con `mvnw spring-boot:run`, que es exactamente
como se levanta la demo) fuerza `include-stacktrace=always` con sus valores por defecto. Además,
`MethodArgumentNotValidException`, `HttpMessageNotReadableException`,
`HandlerMethodValidationException` y `MethodArgumentTypeMismatchException` no tenían manejador, así
que caían en el `/error` por defecto con `trace`, `errors[]` y nombres de clase internos
(`com.renaser.crm.renaser_crm.api.dto.IntakeRequest$Consentimiento`,
`com.renaser.crm.renaser_crm.shared.dto.Estado`, rutas de Tomcat y de Spring).

**Por qué importa.** Es un criterio explícito de aceptación de P2 y una fuga de información sobre
la estructura interna del backend hacia cualquiera que tenga la URL (y no hay autenticación).

**Cómo reproducirlo (antes):**
```bash
curl -s -X POST http://localhost:8081/api/intake -H 'Content-Type: application/json' \
  -d '{"eventoSlug":"demo","nombre":"X"}'
# antes: {"status":400,...,"trace":"org.springframework.web.bind.MethodArgumentNotValidException: ...
#          at org.apache.catalina... (≈4 KB de pila)","errors":[{...
#          "NotNull.com.renaser.crm.renaser_crm.api.dto.IntakeRequest$Consentimiento"...}]}
# ahora: {"detail":"Datos inválidos — telefono: no debe estar vacío; consentimiento: no debe ser nulo",
#         "instance":"/api/intake","status":400,"title":"Bad Request"}
```

**Arreglo.** Dos capas:
1. `spring.devtools.add-properties: false` en `application.yaml`, para que mande lo que dice el
   archivo y no los valores por defecto de DevTools.
2. Cuatro manejadores nuevos en `api/ManejadorDeErrores` (cuerpo inválido, JSON ilegible,
   parámetros inválidos, tipo de parámetro incorrecto) más el de integridad de datos. La traza va
   al log del servidor; al cliente solo campo y motivo. Para enums se devuelven **los valores del
   contrato** (ayudan a P3) pero nunca el paquete Java donde viven.

**Prueba:** `ContratoYRobustezIT.losErroresDeValidacionNoFiltranTrazaNiClasesInternas` (cuatro
rutas distintas, comprueba que no aparecen `org.springframework`, `com.renaser`, `java.lang`,
`\n\tat ` ni `Exception:`) y `elEstadoInvalidoResponde400ConLosValoresDelContrato`.

**Barrido posterior de 19 peticiones hostiles** (UUIDs mal escritos, slug inexistente, `q` con
inyección SQL, `q` de 5000 caracteres, `page=-5&size=99999`, nombre de 100 000 caracteres, cuerpos
`null`, listas que no son listas, JSON roto) contra la app corriendo:

```
>>> 5xx o fugas: ninguna
```

---

## 3. Hallazgos SOLO REPORTADOS

### R1 · MEDIO — nada llama todavía a `PolicyGate`: el punto único de salida está sin estrenar

`grep` sobre todo el árbol: **cero** llamadas a `PolicyGate.evaluar(...)` fuera del propio puerto,
y **cero** usos de `WhatsAppGateway` en código de P2. Una sola implementación
(`policy/PolicyGateImpl`), sin `AllowAllPolicyGate` en el árbol. La parte buena: hoy **no existe un
segundo camino de salida**, porque no existe ningún camino. La parte mala: el gate no está
ejercitado por ninguna ruta de producción, solo por sus pruebas.

En la base real, tras toda la sesión de QA, `auditoria` no tiene **ni una** fila `ENVIO_AUTORIZADO`
/ `ENVIO_RECHAZADO` / `ENVIO_DIFERIDO`:

```
   actor   |        accion        | count
-----------+----------------------+-------
 checkin   | CHECKIN              |     5
 checkin   | CHECKIN_MANUAL       |     3
 checkin   | CHECKIN_RECHAZADO    |    82
 checkin   | TRANSICION           |     5
 intake    | ASISTENTE_REGISTRADO |    13
 intake    | ASISTENTE_REINGRESO  |    23
 intake    | INTAKE_RECHAZADO     |     8
 ticketing | TICKET_EMITIDO       |     6
 ticketing | TICKET_INVALIDADO    |     1
```

**A quién afecta:** P1. Hasta que `scheduling/` y `agentclient/` llamen al gate antes de cada
envío, el tope diario, la supresión y el consentimiento **no protegen nada en caliente**. La
auditoría de cada rechazo con su motivo sí está verificada, pero contra H2 con el mismo
`V1__schema.sql` (`PolicyGateIT`, 6 pruebas), no contra Postgres, porque no hay forma de invocar el
gate por HTTP. **No añadí un endpoint para ello a propósito**: sería justo el segundo camino de
salida que el plan prohíbe.

### R2 · MEDIO — `check-in manual` y `reenviar-qr` emiten ticket a alguien en `BAJA`

`BAJA` sigue siendo terminal: el estado **no cambia** por ninguna de las dos vías (verificado).
Pero ambas llaman a `TicketService`, que emite una fila en `ticket_checkin` y publica
`TicketEmitido`. Cuando P1 escuche ese evento programará el envío del QR **a alguien que pidió que
no le escribieran**. Hoy lo frena el `PolicyGate` (paso 2, supresión) si P1 lo llama; si no lo
llama, no lo frena nadie.

**A quién afecta:** P1 + P2. Arreglo natural: no emitir ticket si el asistente está en `BAJA`.
No lo toqué porque cambia el comportamiento del check-in manual (hoy el staff *puede* dejar entrar
a alguien en `BAJA` que se presentó en la puerta, y eso puede ser lo que se quiere) y esa decisión
no es mía.

**Reproducir:** `ContratoYRobustezIT.deBajaNoSaleNadiePorNingunCamino` deja documentado que el
estado no cambia; la emisión del ticket se ve en `select * from crm.ticket_checkin`.

### R3 · MEDIO — quien está en `BAJA` escanea y la puerta dice `VALIDO`

`CheckinService.registrarEntrada` inserta la fila de `escaneo` **antes** de intentar la transición
de estado. Si la transición se rechaza (`BAJA` es terminal), el escaneo ya quedó grabado y la
respuesta es `VALIDO`. El estado se queda en `BAJA` — correcto —, pero esa persona **cuenta en
`metricas.escaneados`** y en `porDia[].escaneados` sin estar en ningún otro contador.

**A quién afecta:** P3 (la consola muestra `BAJA` junto a un escaneo) y quien lea las métricas.
Defendible como producto (el ticket era válido y la persona entró); reportado para que se decida.

### R4 · MEDIO — sin autenticación: cualquiera con la URL hace check-in manual

Ya está en la deuda consciente de la bitácora, pero conviene subrayar el alcance ahora que se sabe
que todo responde: `POST /api/checkin/manual` marca `ASISTIO` a cualquiera sin más credencial que
saber el `asistenteId`, y `GET /api/asistentes` lista a todo el mundo. Para el 16 vale; el riesgo
es que la demo se haga sobre una red compartida.

### R5 · BAJO — el sembrador de `dev` fabrica un consentimiento nuevo en cada arranque

Dos reinicios medidos contra la base real:

| | asistente | evento | dia_evento | inscripcion_dia | consentimiento |
|---|---|---|---|---|---|
| antes | 10 | 1 | 1 | 10 | 24 |
| reinicio 1 | 10 | 1 | 1 | 10 | **27** |
| reinicio 2 | 10 | 1 | 1 | 10 | **30** |

**No duplica asistentes** (el criterio que se pedía) porque el intake es idempotente. Pero la rama
de reingreso de `IntakeService` guarda una fila de `consentimiento` en cada POST, y el sembrador
hace tres POST por arranque. El resultado es que la tabla de consentimientos dice que Ana, Bruno y
Carla volvieron a aceptar la política tres veces hoy, cuando lo que pasó es que se reinició la app.
Solo afecta al perfil `dev`, pero el consentimiento es justo el dato que no conviene inventar.

### R6 · BAJO — `EnviosLookup` se traga cualquier error y devuelve lista vacía

Si P1 renombra una columna de `envio_programado`, el detalle del asistente mostrará "sin envíos"
en vez de fallar. Un `log.debug` no lo va a ver nadie el día del evento.
**A quién afecta:** P3 (muestra datos incompletos sin avisar) y quien depure la integración.

### R7 · BAJO — `nombre` sin longitud máxima

`{"nombre": "N"×100000}` → `201`, y la fila **se guarda entera** (`nombre` es `text` en V1):

```
            nombre            | largo  | telefono_normalizado |   estado
------------------------------+--------+----------------------+------------
 NNNNNNNNNNNNNNNNNNNNNNNNNNNN | 100000 | +51999000114         | REGISTRADO
```

Un `GET /api/asistentes` después de eso devuelve 1,5 MB. No es un fallo hoy (la landing no manda
eso), pero es la vía más barata de reventar la consola de P3 el día de la demo si la dirección de
la API se filtra. Un `@Size(max = 120)` en `nombre` lo cierra; no lo puse porque el contrato no
declara longitud máxima y eso es un cambio de contrato.

### R8 · BAJO — `confirmados` en las métricas incluye a quien nunca confirmó

Criterio documentado en la bitácora (`CONFIRMADO + ASISTIO + RESPONDIO`). Efecto observado en la
base real: con 5 asistentes en `ASISTIO` que llegaron directo desde `REGISTRADO` por check-in,
`metricas.confirmados = 5` aunque **nadie** pulsó el botón *CONFIRMO*. Si alguien lee ese número en
la demo como "conversión de confirmaciones", va a decir algo que no es.

### R9 · INFORMATIVO — el CDN de Scalar es un riesgo el día de la demo

`/docs` carga Scalar desde `cdn.jsdelivr.net` con la **versión fijada** `1.68.0` (nada de
`@latest`). Si ese día no hay internet, la página cae sola a una copia local en
`src/main/resources/static/vendor/scalar-api-reference-1.68.0.js` (**3,6 MB**, ya descargada y
verificada). Dos avisos: (1) son 3,6 MB de JavaScript dentro del repo, borrables si molestan —
`/openapi.yaml` sigue sirviendo el contrato sin la interfaz; (2) el respaldo está probado
apuntando el CDN a una URL inexistente y comprobando que la página sigue renderizando con el aviso
naranja arriba.

---

## 4. Contrato vs. implementación

Comparación endpoint por endpoint contra `contracts/openapi-crm.yaml` con la app corriendo. **Los
enums coinciden exactamente**, que es lo que le rompería la compilación a P3:

| Enum | Contrato | Código | |
|---|---|---|---|
| `Estado` | 7 valores | `shared/dto/Estado` — 7, mismo orden | ✅ |
| `ErrorCode.code` | `SIN_CONSENTIMIENTO, SUPRIMIDO, REGISTRO_CERRADO` | `shared/dto/CodigoError` | ✅ |
| `ScanResult.resultado` | `VALIDO, YA_ESCANEADO, VENCIDO, INVALIDO` | `shared/dto/ResultadoScan` | ✅ |
| `canalOrigen` | `LANDING, CTWA, IMPORTACION` | `shared/dto/CanalOrigen` | ✅ |
| `escaneos[].modo` | `QR, MANUAL` | `shared/dto/ModoCheckin` | ✅ |
| `clave-publica.alg` | `Ed25519` | devuelve `"Ed25519"` | ✅ |

Nombres de campo, tipos y códigos de estado de la vía feliz: **coinciden en los 10 endpoints**.
Las diferencias son estas:

| # | Endpoint | Dice el contrato | Hace el código | A quién le rompe |
|---|---|---|---|---|
| **D1** | `POST /api/checkin/scan` y `/scan/lote` | `ScanRequest` con `required: [token, dispositivoId, escaneadoEn]` | acepta las tres ausentes y responde `200 INVALIDO` | **Contradicción interna del contrato** (nº 10, no está en la lista de 9 de la bitácora): `required` choca con *"Siempre 200"*. Se resolvió a favor de "siempre 200", que es lo que necesita P3. **Hay que arreglar el contrato**, no el código |
| **D2** | `GET /api/eventos` | `responses: { '200': { description: Lista de eventos } }` — **sin schema** | devuelve `[{id, slug, nombre, sede, lat, lng, dias:[{id, fecha, inicio, fin}]}]` | **P3**: su cliente generado recibe `any`/`void` para este endpoint, y `dias[].id` es justo el UUID que necesita para `reenviar-qr` y para leer métricas por día. Falta el schema en el contrato |
| **D3** | todos los `nullable: true` | `ultimoContacto`, `nombre`, `diaEventoId`, `primerEscaneo` declarados nullable | `spring.jackson.default-property-inclusion: non_null` **omite la clave** en vez de mandar `null` | **P3**: si el cliente generado espera la clave presente, `undefined` no es `null`. En TypeScript generado son campos opcionales, así que en la práctica funciona; conviene saberlo |
| **D4** | `POST /api/intake` | `200 / 201 / 400 / 422` | también `404` si el `eventoSlug` no existe | **P3 y la landing**: un slug mal escrito devuelve un código no declarado |
| **D5** | `GET /api/asistentes/{id}`, `GET /api/eventos/{id}/metricas` | solo `200` | también `404` (correcto) y `400` con UUID mal escrito | **P3**: códigos no declarados |
| **D6** | `POST /api/checkin/manual` | solo `200` | también `400` (motivo < 5, sin staff) y `404` | **P3**: el escáner tiene que manejar dos códigos que el contrato no menciona. El `minLength: 5` del contrato sí está implementado |
| **D7** | `POST /api/asistentes/{id}/reenviar-qr` | solo `202`, y el `requestBody` **no** está marcado `required: true` | exige cuerpo (`400` sin él) y devuelve `404` si el asistente no está inscrito a ese día | **P3**: mismo caso |

**Nota sobre C8 de la bitácora** (`dias` como fechas en `AsistenteResumen` y como UUIDs en
`IntakeResponse.diasInscritos`): confirmado en la respuesta real, es deliberado, y con D2 encima
P3 se queda sin fuente tipada para traducir fecha → id. Es el punto de fricción más probable el
día de la unión.

Lo que **sí** está: `/openapi.yaml` sirve el archivo **byte a byte idéntico** a
`contracts/openapi-crm.yaml` (`diff -q` limpio). No se genera nada desde el código, así que
cualquier diferencia futura se ve en vez de taparse.

---

## 5. Pruebas hechas y resultado

### 5.1 Recorrido feliz completo

Contra Postgres real, comprobando el estado y la `auditoria` en la base tras cada paso:

```
POST /api/intake              → 201 {asistenteId, REGISTRADO, diasInscritos:[…]}
GET  /api/asistentes          → aparece, teléfono "+51 9** *** 777"
POST .../reenviar-qr          → 202, fila en ticket_checkin con token firmado
GET  /api/checkin/clave-publica → {"alg":"Ed25519","publicKey":"MCowBQYDK2Vw…"}
POST /api/checkin/scan        → 200 VALIDO   | base: estado=ASISTIO, 1 fila en escaneo
POST /api/checkin/scan (2ª)   → 200 YA_ESCANEADO con primerEscaneo correcto
```
Auditoría tras el recorrido:
```
  actor  |        accion        |   motivo
---------+----------------------+------------
 intake  | ASISTENTE_REGISTRADO |
 intake  | ASISTENTE_REINGRESO  |
 checkin | TRANSICION           | CHECKIN_QR
```
El tramo que necesita eventos de P1 (`AsistenteConfirmo` → `CONFIRMADO` + ticket;
`FlowRespondido(feedback_evento)` → `RESPONDIO`) no tiene entrada HTTP, así que va automatizado en
`ContratoYRobustezIT.elRecorridoCompletoSeReflejaEnLasMetricas`, que comprueba las **métricas
después de cada paso**: `(1,0,0,0,0)` → `(1,1,0,0,0)` → `(1,1,1,0,0)` → `(1,1,1,0,1)`.

Y contra la base real, las métricas cuadran con el `select`:
```
metricas: registrados 10, confirmados 5, escaneados 5, noShow 0, respondieron 0
base:     ASISTIO 5 · REGISTRADO 5 · escaneados distintos 5 · inscritos 10
```

### 5.2 Intentos de romperlo

| Prueba | Resultado |
|---|---|
| Mismo registro dos veces | `201` → `200`, **una sola fila** en `asistente` ✅ |
| Registro sin consentimiento | `422 SIN_CONSENTIMIENTO`, **0 asistentes y 0 consentimientos huérfanos** en la base, y el rechazo auditado con `clave = teléfono` ✅ |
| Teléfono en `supresion_global` (4 formas distintas) | `422 SUPRIMIDO` las 4 veces, 0 filas creadas ✅ |
| Registro después del cierre | `422 REGISTRO_CERRADO` ✅ |
| **6 formas del mismo teléfono** (`999111333`, `0999111333`, `51999111333`, `+51 999 111 333`, `+51-999-111-333`, `(051) 999111333`) | `201` + cinco `200` con el **mismo `asistenteId`**; `select count(*) → 1` ✅ |
| `BAJA` terminal por los 4 caminos (registro nuevo, `AsistenteConfirmo`, check-in manual, escaneo del QR) | sigue en `BAJA` en los cuatro ✅ |
| Doble escaneo | `VALIDO` → `YA_ESCANEADO` con `primerEscaneo` correcto ✅ |
| **8 escaneos simultáneos** del mismo QR | `1 VALIDO, 7 YA_ESCANEADO`, **1 fila** en `escaneo`. Lo decide la UNIQUE, no un `select` previo ✅ |
| QR vencido | `VENCIDO` ✅ |
| QR firmado con otra clave Ed25519 | `INVALIDO` ✅ |
| Payload alterado a mano (cambiado el `a`) y recodificado sin re-firmar | `INVALIDO`, y el asistente suplantado sigue en `REGISTRADO` ✅ |
| Ticket desconocido con firma válida del servidor | `INVALIDO` ✅ |
| Token basura, sin punto, base64 inválido, vacío, dos puntos, JSON no válido, **1 MB**, con byte nulo, con `' or 1=1 --` | `200 INVALIDO` los nueve, cero excepciones ✅ *(el vacío era el fallo A1)* |
| `reenviar-qr` tres veces seguidas | tres tokens distintos; los dos primeros `INVALIDO`, el último `VALIDO` y luego `YA_ESCANEADO`; en la base, dos tickets con `invalidado_en` y uno vigente ✅ |
| `/scan/lote` con 50 tokens mezclados | 50 resultados, **mismo orden**, token de cada posición devuelto ✅ |
| `/checkin/manual` sin motivo · motivo de 3 caracteres · sin staff · staff en blanco | rechazado los cuatro (`400` limpio) ✅ |
| `/checkin/manual` válido | `200 VALIDO`, auditado con `motivo` y `staff`, `modo=MANUAL` en `escaneo` ✅ |
| `/checkin/manual` repetido | `200 YA_ESCANEADO` ✅ |

### 5.3 Privacidad

- **Token:** decodificado en base64, el payload real es
  `{"v":1,"t":"e9e4e70f-…","a":"540c1ebc-…","d":"43ca1744-…","e":1789578000}`. Búsqueda binaria de
  `QA`, `Uno`, `999111222` y `qa1@` sobre payload **y** firma: **ausentes los cuatro**.
  Automatizado en `TicketYCheckinIT.elTokenNoLlevaNombreNiTelefono`.
- **Teléfono:** enmascarado en lista y detalle (`+51 9** *** 777`, formato exacto del OpenAPI). No
  encontré ningún endpoint ni mensaje de error que devuelva el número completo — incluido el filtro
  `?q=999888777`, que **acepta** el número para buscar pero **no lo devuelve**.
  Automatizado en `ContratoYRobustezIT.elTelefonoCompletoNoSaleNuncaPorLaApi`.
- **Errores:** ver A4. Barrido de 19 peticiones hostiles sin una sola fuga.
- **Punto único de salida:** ver R1.
- **Auditoría de rechazos:** verificada en la base para intake (`INTAKE_RECHAZADO` con `motivo` =
  código y `clave` = teléfono), check-in (82 filas `CHECKIN_RECHAZADO` con motivo
  `FIRMA_INVALIDA` / `VENCIDO` / `TICKET_INVALIDADO` / `YA_ESCANEADO`) y transiciones
  (`TRANSICION_RECHAZADA` con `ESTADO_TERMINAL_BAJA`). Para el gate, ver R1.

### 5.4 Robustez

| Escenario | Resultado |
|---|---|
| Arranque con `vault/eventos/demo.md` **ausente** | Arranca. `WARN … Sembrado omitido: no se pudo leer la nota de 'demo' (No existe la nota del evento: …/vault/eventos/demo.md)`. API responde, el intake sigue funcionando con el `cierre_registro_min` de la fila del evento ✅ |
| Arranque con la nota **malformada** (frontmatter sin cerrar, fecha inválida, hora inválida) | Arranca. `WARN … Frontmatter sin cerrar en ./vault/eventos/demo.md`. API responde ✅ |
| Arranque con la **carpeta `vault/` entera ausente** | Arranca con el mismo aviso claro ✅ |
| **Editar el vault con la app corriendo** | `cierre_registro_min: 1 → 100000` ⇒ el siguiente intake da `422 REGISTRO_CERRADO`; restaurado a `1` ⇒ vuelve a `201`. **Sin reiniciar**. La caché por `lastModified` cumple ✅ |
| **Dos reinicios seguidos** | Sin duplicados en `asistente`, `evento`, `dia_evento` ni `inscripcion_dia`. Ver R5 para `consentimiento` ⚠️ |
| **Clave pública entre reinicios** | `MCowBQYDK2VwAyEAih1duPxzJVpppmqbmidhtUi3Aeu7ETsgqWERyno1lZc=` idéntica antes y después de los dos reinicios. P3 puede copiarla ✅ |
| Job de `NO_SHOW` | Marca al `CONFIRMADO` que no escaneó de un día ya cerrado; **no** toca a quien escaneó; **no** toca a quien está en `BAJA`; es idempotente en la segunda pasada. `MetricasYNoShowIT`, 5 pruebas ✅ |

---

## 6. Documentación — Scalar

- `GET /openapi.yaml` sirve **el contrato congelado** leído de `contracts/openapi-crm.yaml` en cada
  petición (`application/yaml`, 7756 bytes, `diff -q` idéntico al archivo). No se genera desde el
  código a propósito: así una desviación se ve, no se esconde. Ruta configurable con
  `CONTRACTS_PATH`; si falta el archivo responde `404` diciendo dónde lo buscó.
- `GET /docs` monta Scalar `@scalar/api-reference@1.68.0` (**versión fijada**, sin `@latest`).
- **Comprobado en un navegador de verdad, no asumido:**
  - la página carga y renderiza;
  - lista **los 10 endpoints** del contrato (`post /api/intake`, `get /api/eventos`,
    `get /api/eventos/{id}/metricas`, `get /api/asistentes`, `get /api/asistentes/{id}`,
    `post /api/asistentes/{id}/reenviar-qr`, `get /api/checkin/clave-publica`,
    `post /api/checkin/scan`, `post /api/checkin/scan/lote`, `post /api/checkin/manual`);
  - el botón **Test Request** funciona contra la app corriendo: `GET /api/checkin/clave-publica` →
    `200 OK`, 8 ms, 92 B, con la clave pública real;
  - el **respaldo sin internet** funciona: apuntando el CDN a una URL inexistente, la página cae a
    `/vendor/scalar-api-reference-1.68.0.js` y sigue renderizando, con un aviso visible.
- El servidor que usa el botón de probar es `window.location.origin`, así que funciona en 8080 y en
  8081 sin tocar nada.
- Enlace añadido al `README.md` de la raíz.

---

## 7. Estado de `./mvnw clean verify`

```
[INFO] --- surefire:3.5.6:test (default-test) @ renaser-crm ---
[INFO] Tests run: 16, Failures: 0, Errors: 0, Skipped: 0 -- in EstadoTest
[INFO] Tests run:  1, Failures: 0, Errors: 0, Skipped: 0 -- in RenaserCrmApplicationTests
[INFO] Tests run: 20, Failures: 0, Errors: 0, Skipped: 0 -- in TelefonoNormalizadorTest
[INFO] Tests run:  3, Failures: 0, Errors: 0, Skipped: 0 -- in VaultEventConfigSourceTest
[INFO] Tests run: 40, Failures: 0, Errors: 0, Skipped: 0

[INFO] --- failsafe:3.5.6:integration-test (default) @ renaser-crm ---
[INFO] Tests run:  9, Failures: 0, Errors: 0, Skipped: 0 -- in TicketYCheckinIT
[INFO] Tests run:  1, Failures: 0, Errors: 0, Skipped: 0 -- in PolicyGateSinCanalIT
[INFO] Tests run:  5, Failures: 0, Errors: 0, Skipped: 0 -- in MetricasYNoShowIT
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- in ContratoYRobustezIT
[INFO] Tests run:  6, Failures: 0, Errors: 0, Skipped: 0 -- in EventosDeP1IT
[INFO] Tests run:  6, Failures: 0, Errors: 0, Skipped: 0 -- in PolicyGateIT
[INFO] Tests run:  5, Failures: 0, Errors: 0, Skipped: 0 -- in ConsolaIT
[INFO] Tests run:  5, Failures: 0, Errors: 0, Skipped: 0 -- in IntakeIT
[INFO] Tests run: 50, Failures: 0, Errors: 0, Skipped: 0

[INFO] --- failsafe:3.5.6:verify (default) @ renaser-crm ---
[INFO] BUILD SUCCESS
[INFO] Total time:  27.895 s
```

**90 pruebas, 0 fallos.** (75 al empezar; 15 nuevas.)

---

## 8. Qué quedó sin probar y por qué

| Sin probar | Motivo |
|---|---|
| El `PolicyGate` en caliente, contra Postgres | **Depende de P1**: nadie lo llama todavía (R1). Verificado contra H2 con el mismo `V1__schema.sql` en `PolicyGateIT` (6 pruebas) y `PolicyGateSinCanalIT` |
| Pasos 4, 5 y 6 del gate con un `ChannelPolicy` real | **Depende de P1**: el bean no existe. Probados con un doble en `PolicyGateIT` |
| `EstadoEntregaActualizado` → `ultimoContacto` | **Depende de P1**: `ContactoLookup` lee `envio_programado` y `mensaje`, tablas vacías hoy. `ultimoContacto` sale ausente en todas las respuestas reales |
| `AsistenteDetalle.envios[]` con datos | **Depende de P1**: `envio_programado` está vacía; el endpoint devuelve `[]`, que es lo previsto |
| El PNG del QR | **Nadie lo genera** (pregunta P1-1 abierta en la bitácora). P2 firma el token; verificar que el QR se lee con un escáner físico no es posible todavía |
| Que el cliente de P3 compile desde `openapi-crm.yaml` | **Depende de P3**: no hay código Angular en `crm-ui/`. Las diferencias que se lo romperían están en §4 |
| Las `acciones[]` del agente | **Depende de P4**: llegan como eventos de P1. La validación contra el estado actual sí está probada (`EventosDeP1IT`, `ContratoYRobustezIT`) |
| Los 4 `[FAKE WA]` del CP1 | **Depende de P1**: `whatsapp/` y `scheduling/` están vacíos (solo README) |
| `/scan` con el cuerpo JSON ilegible (fecha malformada) | Sigue devolviendo `400`, no `200`. Es un fallo de serialización del cliente, no un veredicto sobre el ticket; lo dejo así y lo anoto por si P3 prefiere otra cosa |
| Carga sostenida / muchos asistentes | Fuera del alcance. Las métricas hacen `count(*)` en cada llamada (deuda ya anotada por P2) |

---

## 9. Qué significa esto para la demo del 16

*(Sección para leer en voz alta. Sin tecnicismos.)*

### Lo que funciona de punta a punta, hoy

**Flujo 1 — Alguien se registra en la web.**
Deja su nombre y su teléfono, marca la casilla de permiso, y queda guardado. Si le da dos veces al
botón, no se duplica. Si escribe su número de seis maneras distintas (`999888777`, `0999888777`,
`+51 999 888 777`…), el sistema entiende que es la misma persona. Si no marca la casilla de
permiso, **no se guarda absolutamente nada**: ni la persona, ni el permiso. Lo comprobamos mirando
la base de datos, no solo la respuesta de la pantalla.

**Flujo 2 — Alguien pide que no le escriban más.**
Queda bloqueado por su **número de teléfono**, no por su ficha. Eso significa que si intenta
registrarse otra vez —incluso escribiendo el número de otra forma, incluso en otro evento— el
sistema lo rechaza. Probamos las cuatro puertas de entrada posibles: ninguna lo saca de esa lista.

**Flujo 3 — La puerta del evento.**
Cada persona tiene un pase digital único para su día. Probamos, en este orden: entrar con el pase
(funciona), intentar entrar dos veces con el mismo (la segunda vez dice "esta persona ya entró, a
las 11:30"), **dos porteros escaneando el mismo pase exactamente a la vez** (solo uno deja pasar,
los otros siete intentos dicen "ya entró"), un pase caducado (lo rechaza), un pase falsificado con
otra firma (lo rechaza), y un pase manipulado a mano para colar a otra persona (lo rechaza). Si
alguien perdió su pase y se le manda uno nuevo, el viejo deja de servir al instante.

**Flujo 4 — Cuando falla el internet en la puerta.**
El escáner guarda los escaneos y los manda todos juntos cuando vuelve la señal. Probamos mandar 50
de golpe, mezclando pases buenos, repetidos, caducados y basura: los 50 vuelven con su respuesta
correcta y en el mismo orden.

**Flujo 5 — Alguien olvidó el celular.**
El personal puede darle entrada a mano, pero tiene que escribir **quién** lo autoriza y **por qué**.
Sin eso, el sistema no lo acepta. Y queda anotado quién fue y cuándo.

### Lo que arreglamos hoy

Cuatro cosas que se habrían visto feo delante del cliente:

1. Si el escáner mandaba un escaneo vacío o corrupto, el sistema respondía "error de servidor" en
   vez de "pase inválido". El escáner lo habría reintentado sin parar.
2. Peor: si en la tanda de 50 escaneos había **uno solo** corrupto, **se perdían los 50**. Ahora
   cada uno se resuelve por separado.
3. Si el personal de la puerta tecleaba mal un identificador, salía un error de servidor. Ahora
   dice claramente "esa persona no existe".
4. Cualquier error mostraba al usuario varias pantallas de texto técnico interno del programa.
   Ahora muestra una frase en castellano.

### Lo que NO está listo, y el riesgo real

**El sistema todavía no manda ni un solo mensaje de WhatsApp.** Esa parte es de otro compañero y su
carpeta está vacía. P2 tiene listo el "filtro de salida" —la pieza que decide si a una persona se
le puede escribir o no, y que corta si no dio permiso, si pidió la baja, o si ya recibió demasiados
mensajes hoy— **pero nadie la está usando todavía**, porque no hay nada que mande mensajes. Es el
único punto donde no podemos enseñar el ciclo completo.

**Riesgo concreto para el día 16:** si la parte de WhatsApp se conecta a última hora sin pasar por
ese filtro, el sistema podría escribirle a alguien que pidió la baja. La pieza que lo impide existe
y está probada; solo hay que enchufarla.

**Segundo riesgo, menor:** el sistema no pide contraseña. Cualquiera que esté en la misma red y
conozca la dirección puede ver la lista de asistentes o marcar entradas a mano. Para una demo
controlada es aceptable; conviene no anunciar la dirección en voz alta.

**Tercer riesgo, evitable:** la página de documentación de la API se apoya en un servicio de
internet. Ya dejamos una copia guardada dentro del propio sistema, así que funciona sin conexión.

**Un número que conviene no malinterpretar:** el panel dice "confirmados", pero ahí cuenta a todo
el que llegó al evento, haya pulsado o no el botón de confirmar. Hoy, con 5 personas que entraron
directamente por la puerta, el panel dice "5 confirmados" aunque ninguna pulsó nada. No es un
error, es cómo está definido; solo hay que no leerlo como "conversión de confirmaciones".

---

## 10. Archivos tocados en esta revisión

**Arreglos en código de P2:**
- `src/main/java/com/renaser/crm/renaser_crm/api/ManejadorDeErrores.java` — 5 manejadores nuevos
- `src/main/java/com/renaser/crm/renaser_crm/api/dto/ScanRequest.java` — sin validación (A1)
- `src/main/java/com/renaser/crm/renaser_crm/api/CheckinController.java` — sin `@Valid` en scan y lote (A1, A2)
- `src/main/java/com/renaser/crm/renaser_crm/ticketing/CheckinService.java` — asistente inexistente ⇒ 404 (A3)
- `src/main/resources/application.yaml` — `spring.devtools.add-properties: false` (A4)

**Documentación:**
- `src/main/java/com/renaser/crm/renaser_crm/api/DocumentacionController.java` — `/openapi.yaml` + `/docs`
- `src/main/resources/static/docs.html` — Scalar 1.68.0 con respaldo local
- `src/main/resources/static/vendor/scalar-api-reference-1.68.0.js` — copia offline (3,6 MB)
- `README.md` — una línea con el enlace a `/docs`

**Pruebas nuevas:**
- `src/test/java/com/renaser/crm/renaser_crm/ContratoYRobustezIT.java` — 13 pruebas
- `src/test/java/com/renaser/crm/renaser_crm/MetricasYNoShowIT.java` — 2 pruebas añadidas

**No se tocó** `contracts/`, `V1__schema.sql`, `whatsapp/`, `scheduling/`, `agentclient/`,
`agent-service/`, `crm-ui/` ni el contenido del `vault/`. `vault/eventos/demo.md` se editó
temporalmente para probar la recarga en caliente y quedó **idéntico a `HEAD`** (verificado con
`diff`). Sin `commit` ni `push`.

### Datos de prueba que quedaron en la base de `dev`

La base `renaser` tiene ahora **9 asistentes de QA** además de los 5 sembrados, incluido el del
nombre de 100 000 caracteres de R7. Son inofensivos pero salen en la consola. Para dejar la base
como estaba antes de la demo:

```bash
docker exec -i renaser-crm-db psql -U admin -d renaser -c "
  delete from crm.escaneo        where asistente_id in (select id from crm.asistente where telefono_normalizado not in ('+51999888777','+51999888778','+51999888779','+51999888700','+51999888711'));
  delete from crm.ticket_checkin where asistente_id in (select id from crm.asistente where telefono_normalizado not in ('+51999888777','+51999888778','+51999888779','+51999888700','+51999888711'));
  delete from crm.inscripcion_dia where asistente_id in (select id from crm.asistente where telefono_normalizado not in ('+51999888777','+51999888778','+51999888779','+51999888700','+51999888711'));
  delete from crm.consentimiento  where asistente_id in (select id from crm.asistente where telefono_normalizado not in ('+51999888777','+51999888778','+51999888779','+51999888700','+51999888711'));
  delete from crm.asistente       where telefono_normalizado not in ('+51999888777','+51999888778','+51999888779','+51999888700','+51999888711');
  delete from crm.supresion_global where motivo = 'QA';"
```

No lo ejecuté yo: borrar filas es irreversible y la decisión de con qué base se hace la demo no es
mía. También vale con `docker compose down -v && docker compose up -d` y dejar que el sembrador
rehaga el evento.
