# P2 — Bitácora

Dominio, consentimiento, filtro de salida, tickets e integración. Qué quedó hecho, qué decidí y por
qué, qué falta y qué necesito de los demás.

Verificado con `./mvnw clean verify` (75 pruebas, verde) y con la app corriendo contra el Postgres
de `docker-compose` (puerto host **5434**).

---

## 1. Estado de las tareas

### Hora 0

| # | Tarea | Estado |
|---|---|---|
| 1 | `V1__schema.sql` completo (9 tablas de P2 + 8 de P1 + `shedlock`) | Hecho |
| 2 | `shared/ports/` — las 6 interfaces de §2.4 con sus tipos de apoyo | Hecho |
| 3 | `shared/events/` — los 10 records de `contracts/events.md` | Hecho |
| 4 | `shared/dto/` — `Estado` (7 valores) y DTOs compartidos | Hecho |
| 5 | `application.yaml` + `application-dev.yaml` (+ `application-test.yaml`) | Hecho |

### Día 1

| # | Tarea | Estado |
|---|---|---|
| 6 | Controllers de `api/` cubriendo todo el OpenAPI | Hecho (ver nota A) |
| 7 | Entidades JPA + repositorios sobre V1, sin Lombok | Hecho |
| 8 | `POST /api/intake` real: E.164, idempotencia, una transacción, `422` | Hecho |
| 9 | Máquina de estados + `BAJA` terminal + auditoría de toda transición | Hecho |
| 10 | `PolicyGate` real, 6 pasos, punto único de salida | Hecho |
| 11 | `TicketSigner` Ed25519 + `GET /api/checkin/clave-publica` + claves persistidas | Hecho |
| 12 | Publica `AsistenteConfirmado`, `AsistenteEstadoCambiado`, `TicketEmitido` | Hecho |

### Día 2

| # | Tarea | Estado |
|---|---|---|
| 13 | Listeners de los 5 eventos de P1, validando contra el estado actual | Hecho |
| 14 | `POST /api/checkin/scan` con la UNIQUE decidiendo el duplicado | Hecho |
| 15 | `/scan/lote` y `/manual` | Hecho |
| 16 | `POST /api/asistentes/{id}/reenviar-qr` (`202`, invalida el anterior) | Hecho |
| 17 | `EventConfigSource` real leyendo el vault, con caché por `lastModified` | Hecho |
| 18 | `GET /api/eventos/{id}/metricas` + job de `NO_SHOW` | Hecho |
| 19 | `GET /api/asistentes` con filtros y teléfono enmascarado, detalle, `GET /api/eventos` | Hecho |

### Sembrado y verificación

| # | Tarea | Estado |
|---|---|---|
| 20 | Sembrador de perfil `dev` idempotente (evento demo + 3 asistentes) | Hecho |
| 21 | Tests con H2 en modo PostgreSQL ejecutando el mismo `V1__schema.sql` | Hecho, 75 pruebas |
| 22 | `clean verify` verde, arranque real, `curl` de health e intake | Hecho (ver nota B) |

**Nota A — controllers sembrados.** El plan pedía controllers con datos fijos en la primera hora y
cablearlos después. Como todo se escribió en una sola sesión, fui directo a controllers reales +
`SembradorDev`: P3 recibe exactamente las mismas formas de request/response del OpenAPI, pero con
datos de verdad (3 asistentes sembrados desde `vault/eventos/demo.md`). No hay un segundo juego de
respuestas falsas que mantener sincronizado.

**Nota B — puerto 8080.** En esta máquina el 8080 lo ocupa el contenedor `postgresql-adminer-1` de
otro proyecto, así que la verificación se hizo con `SERVER_PORT=8081`. El valor por defecto de
`server.port` sigue siendo 8080, como espera P3.

---

## 2. Decisiones

**Auditoría como base del tope diario.** El paso 3 del gate necesita "cuántos mensajes se le
mandaron hoy a este teléfono". Esa cuenta vive en tablas de P1 (`envio_programado`,
`whatsapp_outbox`). Como el gate es el único punto de salida, cada autorización deja una fila en
`auditoria` con `clave = teléfono`, y contar esas filas equivale a contar mensajes. Por eso añadí la
columna `auditoria.clave` (más un índice `(accion, clave, ocurrido_en)`): meter el teléfono en
`motivo` habría ensuciado el campo que usa la operación para leer los rechazos.

**Auditar también las autorizaciones.** El requisito era auditar los rechazos; auditar además los
`AUTORIZADO` es lo que hace posible el tope y deja el rastro completo de la salida.

**Dos transacciones distintas para la auditoría.** `AuditoriaService.registrar*` se une a la
transacción en curso (la transición de estado y su fila de auditoría son atómicas);
`registrarSiempre*` abre una nueva (`REQUIRES_NEW`) para que el rechazo quede escrito aunque el
llamador haga rollback — que es justo lo que pasa en el `422` del intake.

**El insert del escaneo, aislado.** Una violación de unicidad marca la transacción para rollback, así
que `EscaneoRegistrar` hace el insert en `REQUIRES_NEW` y `CheckinService` (no transaccional) atrapa
el fallo, consulta el primer escaneo y responde `YA_ESCANEADO`. No hay comprobación previa: con dos
escáneres a la vez, un `select` antes del `insert` no decide nada.

**La hora del escáner manda si es creíble.** Para la cola offline, un token válido a las 11:30
sincronizado a las 13:00 no puede volverse `VENCIDO` por el retraso: se usa `escaneadoEn` salvo que
venga del futuro (más de 5 minutos por delante del reloj del servidor), en cuyo caso se usa "ahora".

**Paso 4 del gate (ventana de 24 h).** Aplicado al pie de la letra cortaría todos los envíos de
plantilla, que es exactamente el mecanismo de WhatsApp para escribir con la ventana cerrada. El paso
se evalúa siempre (se llama a `ChannelPolicy.ventanaAbierta`), pero solo corta si el envío es texto
libre. Los seis pasos siguen en orden y cualquiera puede cortar.

**Sin `ChannelPolicy` no se autoriza a ciegas.** En `dev` los pasos 4-6 se dejan pasar y la
autorización queda auditada con `SIN_CHANNEL_POLICY`; fuera de `dev` la decisión es `DIFERIDO`.
Comprobado por dos pruebas (`PolicyGateIT`, `PolicyGateSinCanalIT`).

**El normalizador vive en `shared/`, no en `intake/`.** Lo necesitan tres módulos (`intake`,
`consent` para las bajas por teléfono, `policy` porque el gate recibe teléfonos crudos de P1). Está
escrito a mano y con 20 casos de prueba; no se añadió libphonenumber.

**El vault manda sobre la fila del evento.** `cierre_registro_min` y `tope_mensajes_dia` se leen de
`vault/eventos/<slug>.md` en cada uso (caché invalidada por `lastModified`) y solo si la nota no se
puede leer se usa el valor de la tabla. Así el script `demo-minutos` de P1 puede cambiar los offsets
sin reiniciar nada.

**El sembrador pasa por el intake real.** Nada de `insert` directos: los 3 asistentes de ejemplo se
crean con `IntakeService`, así que también ejercitan el consentimiento, la idempotencia y los
eventos de dominio en cada arranque de `dev`.

**`fallbackExecution = true` en todos los listeners.** Los eventos de P1 pueden publicarse fuera de
una transacción; sin esta bandera `@TransactionalEventListener` los descarta en silencio.

**Sin fakes de P2.** El plan (§3) preveía `AllowAllPolicyGate`, `StubTicketSigner` y
`FakeEventConfigSource` solo para la hora 0, reemplazados por los reales el día 1. Como los reales
están, no se escribieron: un `AllowAllPolicyGate` en el árbol es exactamente el "segundo camino de
salida" que el plan prohíbe.

**Criterio de las métricas.** `confirmados` cuenta `CONFIRMADO + ASISTIO + RESPONDIO` (quien llegó a
confirmar y sigue en la línea buena); `NO_SHOW` se cuenta aparte para no inflar la conversión;
`escaneados` son asistentes distintos con al menos un escaneo en algún día del evento.

**Sin Lombok y con `Persistable`.** Clases explícitas (Java 25 y el annotation processor de Lombok se
llevan mal) y `EntidadBase implements Persistable<UUID>` para que un `save()` con UUID generado en
Java sea un `insert` y no un `select` + `insert`.

---

## 3. Cambios en `pom.xml` y trampas de Spring Boot 4

Dos cosas que costaron tiempo y conviene que sepan los cuatro:

1. **Flyway no corre con `flyway-core` suelto.** En Spring Boot 4 la autoconfiguración está en
   `spring-boot-starter-flyway`. Con solo `flyway-core` la app arranca, no dice nada y **no aplica
   ninguna migración**. Sustituido en el `pom.xml`.
2. **Jackson 3.** Boot 4.1 trae `tools.jackson.databind` (las anotaciones siguen en
   `com.fasterxml.jackson.annotation`) y sus excepciones son `RuntimeException`. Ojo al escribir
   código que use `ObjectMapper`.
3. **`maven-failsafe-plugin` añadido**: surefire solo ejecuta `*Test`. Sin failsafe, las pruebas
   `*IT` compilaban y **no se ejecutaban nunca**. Ahora `verify` corre las dos tandas.
4. `spring-modulith-starter-jpa` sigue fuera a propósito (eventos planos, sin tabla
   `event_publication`).

---

## 4. Contradicciones detectadas en los contratos

No las resolví tocando `contracts/`: quedan anotadas aquí con lo que hice mientras tanto.

| # | Contradicción | Qué hice |
|---|---|---|
| C1 | `TicketSigner.sign(asistenteId, diaEventoId, exp)` (§2.4) no recibe el `ticketId`, pero el payload de `contracts/ticket-format.md` lleva `"t": <ticketId>` | Mantuve la firma congelada (genera un `ticketId` nuevo) y añadí una **sobrecarga** `sign(ticketId, asistenteId, diaEventoId, exp)` para cuando la fila ya tiene id. Mismo formato de token |
| C2 | `PolicyGate` paso 4 necesita `conversacionId`, pero `SolicitudEnvio{telefono, plantilla?, texto?, origen}` solo trae el teléfono, y `conversacion` es tabla de P1 | `policy/ConversacionLookup`: lectura JDBC **de solo lectura** sobre `crm.conversacion`. Alternativa limpia: añadir `conversacionId?` a `SolicitudEnvio` o un `ventanaAbierta(telefono)` a `ChannelPolicy` |
| C3 | `EstadoEntregaActualizado(providerMessageId, estado)` lo escucha P2, pero el mapeo `providerMessageId → asistente` vive en tablas de P1 | `attendee/ContactoLookup`: lectura de solo lectura sobre `envio_programado` y `mensaje`+`conversacion` |
| C4 | `AsistenteDetalle.envios[]` del OpenAPI son filas de `envio_programado` (P1) y no hay puerto de consulta | `api/EnviosLookup`, solo lectura; devuelve lista vacía si P1 aún no programó nada |
| C5 | El paso 4 antes del 5 rechazaría **todo** envío de plantilla con la ventana cerrada | Ver "Paso 4 del gate" arriba |
| C6 | `FlowRespondido` con `flowId = feedback_evento` trae `calificacion/bien/mejorar` y §2.8 no tiene tabla donde guardarlos | `V3__p2_feedback.sql` (tabla `feedback`), siguiendo la convención de numeración |
| C7 | `EventConfig` de §2.4 no incluye `cierreRegistroMin`, `slug`, `nombre`, `sede`, `lat`, `lng`, que sí están en `contracts/vault-schema.md` y hacen falta en el intake | `EventConfig` es un **superconjunto**: nada de lo congelado cambió de nombre ni de tipo |
| C8 | `contracts/openapi-crm.yaml` mezcla `dias` como fechas (`AsistenteResumen`) y como UUIDs (`IntakeResponse.diasInscritos`) | Respetado tal cual. P3: son cosas distintas a propósito |
| C9 | El esqueleto de `ticketing/README.md` decía "PNG con ZXing", pero P2 no envía WhatsApp y `TicketEmitido` solo lleva ids; ZXing no está en el `pom.xml` | Ver pregunta P1-1 abajo. P2 firma el token; nadie renderiza el PNG todavía |

---

## 5. Lo que necesito de los demás

### De P1 (bloqueante para el ciclo completo)

1. **¿Quién convierte el token en PNG del QR?** `TicketEmitido` lleva `ticketId`; el token está en
   `crm.ticket_checkin.token`. Propongo que `scheduling/` lo lea (solo lectura, simétrico a lo que
   hago yo con sus tablas) y genere el PNG antes de `WhatsAppGateway.sendImage`. Si prefieren que lo
   exponga P2, hay que tocar el OpenAPI y eso necesita aprobación de ambos lados.
2. **Bean de `ChannelPolicy`** (aunque sea el `FakeChannelPolicy`). Sin él, fuera de `dev` **todo
   envío sale `DIFERIDO`**. Es el único paso del gate que no puedo cerrar yo.
3. **Publicar los 5 eventos**: `AsistenteConfirmo`, `AsistenteCancelo`, `AsistenteSolicitoBaja` (por
   **teléfono**, no por id), `FlowRespondido`, `EstadoEntregaActualizado`. Mis listeners ya están y
   validan contra el estado actual.
4. **Sus migraciones van en `V2__p1_*.sql`.** `V1` ya crea sus 8 tablas y `shedlock`, así que puede
   que no necesiten ninguna. **`V1` no se edita** (Flyway valida el checksum y rompe el arranque de
   todos).
5. Llamar a `PolicyGate.evaluar(...)` antes de **cada** envío, incluido el del agente. Es el único
   camino de salida; si aparece un segundo, el tope y la supresión dejan de valer.

### De P3

1. La clave pública está en `GET /api/checkin/clave-publica` y en `dev` es **estable entre
   reinicios** (se persiste en `.keys/dev-ed25519.json`, ignorado por git). Si borran ese archivo,
   cambia.
2. `/api/checkin/scan` y `/scan/lote` responden **siempre 200**: el resultado va en el cuerpo. Un
   código HTTP distinto de 200 significa "no hablé con el servidor", no "ticket inválido".
3. El teléfono llega siempre enmascarado (`+51 9** *** 777`). No hay endpoint que devuelva el número
   completo.
4. `POST /api/asistentes/{id}/reenviar-qr` responde `202` con cuerpo vacío.

### De P4

Nada bloqueante. Las `acciones[]` que proponga el agente llegan a P2 como eventos de P1 y se validan
contra el estado actual antes de aplicarse: una acción sobre alguien en `BAJA` se rechaza y se
audita.

---

## 6. Pendiente / deuda consciente

- **PNG del QR**: ver P1-1. Nadie lo genera todavía.
- **Sin autenticación en la API**: cualquiera con la URL puede listar asistentes o hacer check-in
  manual. Para la demo vale; para producción hace falta al menos una cabecera compartida para el
  escáner y la consola.
- **`ConversacionLookup`, `ContactoLookup` y `EnviosLookup`** cruzan a tablas de P1 en solo lectura
  (C2-C4). Si P1 prefiere puertos, se cambian en media hora.
- **El job de `NO_SHOW` mira 7 días hacia atrás** en cada pasada y no usa ShedLock: con una sola
  instancia sobra; con dos, conviene envolverlo (la tabla `shedlock` ya está creada).
- **Métricas sin caché**: cuentan con `count(*)` en cada llamada. Con los volúmenes de la demo es
  irrelevante.
- **`envio_programado.dia_evento_id` es `not null`** en V1 para que la UNIQUE
  `(asistente_id, dia_evento_id, plantilla)` sirva de algo: en Postgres una UNIQUE con NULL no
  impide duplicados. Si P1 necesita programar algo que no cuelga de un día, hay que hablarlo.
