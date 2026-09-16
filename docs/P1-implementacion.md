# P1 — Canal, agenda y puente al agente · guía de implementación

Complementa `docs/P1-canal-y-agenda.md` (el *qué*) con el *cómo*: levantar, probar, pasar a
Meta, y qué falta de P2 y de P4.

---

## 1. Levantar P1

```bash
docker compose up -d postgres
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

`GET http://localhost:8080/actuator/health` → `{"status":"UP"}` (esto es CP0).

> **Aviso de entorno.** `pom.xml` declara Java 25 y esta máquina tiene JDK 21. Mientras no
> instales un JDK 25, añade `-Djava.version=21` a cada comando de Maven:
> `./mvnw -Djava.version=21 test`. Todo el código de P1 compila en 21 y en 25.

### Perfiles

| Perfil | Canal | Agente | Para qué |
|---|---|---|---|
| `dev` | fake | fake | Día a día. No sale ningún WhatsApp real. |
| `demo` | fake | fake | Demo-minutos (CP3). Workers acelerados. |
| `meta` | **real** | http | Canal real (CP2). Exige credenciales o no arranca. |

**Fake ⇄ real es configuración, nunca código**: `renaser.canal.proveedor` y
`renaser.agente.modo`.

---

## 2. Variables de entorno

Todas en `.env.example`. Las que bloquean a P1:

| Variable | Para qué | Quién la consigue |
|---|---|---|
| `META_APP_SECRET` | Verificar `X-Hub-Signature-256` | P1, en la consola de Meta |
| `WHATSAPP_TOKEN` | Autenticar Graph API | P1, system user **sin expiración** |
| `WHATSAPP_PHONE_NUMBER_ID` | Número emisor | P1, WhatsApp Manager |
| `WHATSAPP_BUSINESS_ACCOUNT_ID` | WABA | P1, WhatsApp Manager |
| `WEBHOOK_VERIFY_TOKEN` | Handshake `GET` | P1, se lo inventa |
| `META_GRAPH_VERSION` | Versión de Graph API | P1, un solo sitio |
| `AGENT_BASE_URL`, `AGENT_TIMEOUT_MS` | Agente | P4 provee la URL |
| `RENASER_ZONA_HORARIA` | Zona del sistema | decisión de equipo |

**Nunca** van a Git. `.env` está en `.gitignore`.

---

## 3. Probar el webhook

### Handshake (`GET`)

```bash
curl "http://localhost:8080/webhooks/whatsapp?hub.mode=subscribe&hub.verify_token=TU_TOKEN&hub.challenge=1234"
```

Devuelve `1234` si el token coincide; `403` y sin cuerpo si no. El token **no aparece en
ningún log**, ni cuando falla.

### Firma (`POST`)

La firma se calcula sobre los **bytes exactos** del cuerpo. Reserializar el JSON produce otros
bytes y la firma deja de coincidir — eso es lo que prueba
`MetaSignatureVerifierTest.reserializarRompeLaFirma`.

```bash
CUERPO='{"object":"whatsapp_business_account","entry":[]}'
FIRMA=$(printf '%s' "$CUERPO" | openssl dgst -sha256 -hmac "$META_APP_SECRET" | awk '{print $2}')

curl -X POST http://localhost:8080/webhooks/whatsapp \
  -H "Content-Type: application/json" \
  -H "X-Hub-Signature-256: sha256=$FIRMA" \
  -d "$CUERPO"
```

`200` con firma válida · `401` sin ella · `413` si pasa de `renaser.meta.max-payload-bytes`.

### Exponerlo a Meta

```bash
cloudflared tunnel --url http://localhost:8080
```

La URL pública que imprime, más `/webhooks/whatsapp`, es la que se registra en Meta.

---

## 4. Demo-minutos (CP3)

El ciclo completo en menos de diez minutos, con los **offsets del vault**, no con
comportamiento especial metido en producción.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
```

En otra terminal:

```bash
./scripts/demo-minutos.sh          # bash
pwsh ./scripts/demo-minutos.ps1    # Windows
```

Lo que hace, y por qué:

1. `POST /dev/demo/registro` — equivale al `POST /api/intake` de P2, que todavía no existe.
   Genera `vault/eventos/demo-minutos.md` copiando los offsets de `demo.md` con un inicio a
   6 minutos, registra el contexto y publica `AsistenteRegistrado`.
2. `POST /dev/demo/{id}/confirmar` — hace lo que hará P2 al recibir `AsistenteConfirmo`:
   publica `AsistenteConfirmado` y un `TicketEmitido` por día.
3. `GET /dev/demo/{id}/agenda` — muestra qué quedó programado, enviado, suprimido o cancelado.

Los mensajes aparecen en el log como `[FAKE WA] -> +51******321 | plantilla | [params]`.

> `/dev/demo/**` **sólo existe en los perfiles `dev` y `demo`**. No es `/api/**`: ese espacio
> es de P2 y lo consume la UI de P3.

---

## 5. Probar el AgentClient

Con `renaser.agente.modo=fake` toda consulta termina en `FUERA_DE_ALCANCE` + handoff, y
responde el fallback. Para apuntar al servicio real de P4:

```bash
AGENT_BASE_URL=http://localhost:8000 RENASER_AGENTE_MODO=http \
  ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

**Con el agente apagado el sistema responde igual**: `HttpAgentClient` traduce timeout,
conexión rechazada, 5xx, JSON inválido y respuestas que no cumplen el contrato a
`Optional.empty()`, que significa «usa el fallback». El presupuesto de 5 s es *total*: se
reparte entre conexión (1 s) y lectura (4 s) para que la suma no pueda pasarse.

---

## 6. Cómo leer los logs

Eventos estructurados, sin PII completa. El teléfono siempre va enmascarado (`+51******321`).

```
whatsapp.inbound.received      llegó y se guardó (antes del ACK)
whatsapp.inbound.duplicate     mismo provider_message_id: se ACKea, no se reprocesa
whatsapp.inbound.processed     ya produjo sus eventos de dominio
whatsapp.inbound.sin_asistente llegó, pero P2 no reconoce el número

whatsapp.outbound.authorized   el gate dijo que sí
whatsapp.outbound.sent         el proveedor lo aceptó (aceptado ≠ entregado)
whatsapp.outbound.suppressed   el gate dijo que no, con motivo
whatsapp.outbound.failed       error del proveedor

schedule.created               fila de agenda nueva
schedule.late_send             send_at ya había pasado: se manda ahora
schedule.suppressed            no sale por el estado de la persona
schedule.cancelled             cancelación en cascada

agent.invoke.started / .ok / .timeout / .handoff
agent.fallback.used            respondió el texto fijo
```

Métricas en `/actuator/metrics`: `whatsapp.inbound`, `whatsapp.outbound`, `scheduling.envio`,
`agente.invocacion`, `agente.invocacion.duracion`.

---

## 7. Decisiones que hay que conocer

### 7.1 Zona horaria

`vault/eventos/<slug>.md` declara `fecha`, `inicio` y `fin` **sin zona**. Mezclar el
`LocalDateTime` del servidor con UTC sin decidirlo es como se manda un recordatorio con cinco
horas de desfase. Se decide en un solo punto:

```yaml
renaser.scheduling.zona-horaria: America/Lima
```

**Pendiente de contrato:** si el producto deja de ser de una sola ciudad, la zona debería ser
un campo del evento en `contracts/vault-schema.md`, no una configuración global. Hoy no
bloquea; cuando haya dos sedes en husos distintos, sí.

### 7.2 La regla de supresión del recordatorio

`docs/P1-canal-y-agenda.md` dice: *si el estado es `CONFIRMADO` al despertar, el recordatorio
de −2 h → `SUPRIMIDO`*. Está implementada tal cual, pero conviene saber que **es
semánticamente rara**: lo natural sería recordar precisamente a quien confirmó. No se ha
«corregido» por intuición. Se expresa como «el recordatorio más lejano» (el primero de
`recordatorios_min`) y no como el número 120, para que también valga en la demo, donde los
offsets son 4 y 3 minutos.

Se apaga con `renaser.scheduling.supresion.recordatorio-lejano-si-confirmado: false`.

### 7.3 Encuesta y NO_SHOW — propuesta de P1

El contrato no dice qué pasa con `encuesta_post_evento` si la persona quedó `NO_SHOW`.
`AsistenteEstadoCambiado` sólo manda cancelar en `CANCELADO` y `BAJA`. Sin una regla, alguien
que no fue recibe una encuesta sobre un evento al que no asistió.

P1 propone suprimirla, **visible y desactivable**:

```yaml
renaser.scheduling.supresion.encuesta-si-no-show: true
```

No está en `contracts/`. Requiere el visto bueno de P2.

### 7.4 Retención del payload del inbox

`whatsapp_inbox.payload` guarda la entrada **ya normalizada**, no el webhook crudo completo:
lleva menos PII (nada de perfiles ni metadatos del emisor) y es exactamente lo que el
procesador necesita. Contiene el texto que escribió la persona y su teléfono.

**Para producción hay que acordar una retención** (propuesta: purgar las filas `PROCESADO` a
los 90 días). Hoy no se purga nada; el punto está preparado, la decisión es del equipo.

### 7.5 Un dato de P2 que falta no descarta el envío

Cuando `MessagingContextSource`, `EventConfigSource` o `TicketAssetSource` no devuelven lo que
hace falta, P1 **no da el envío por perdido**: lo difiere y lo reintenta hasta
`renaser.scheduling.max-intentos-datos` veces (por defecto 5) antes de marcarlo `FALLIDO`.

El motivo es concreto: desde el canal no se distingue «esa persona no existe» de «el servicio
de P2 está caído ahora mismo», y dar por perdido un `qr_acceso` por lo segundo es alguien que
se queda en la puerta. El reintento es **acotado**, nunca infinito, y el estado final siempre
queda visible con su motivo.

### 7.6 El estado `ACEPTADO` no es `DELIVERED`

Un HTTP 200 de Graph API significa que el proveedor aceptó el mensaje. `sent`, `delivered`,
`read` y `failed` llegan después por webhook y actualizan la fila de outbox. Confundirlos es
como se acaba diciendo que llegaron mensajes que nunca salieron del proveedor.

---

## 7.7 Estado tras la integración con `main` (15/09/2026)

P2, P3 y P4 entregaron mientras P1 se construía. Lo mergeado:

- `shared/` es de P2: sus eventos (con copias defensivas), su `Decision` con `MotivoDecision`,
  su `EventConfig` y su `DiaConfig`. P1 adoptó todo eso.
- De P1 se adoptaron `envio_programado` completa, `ChannelPolicy.ventanaAbiertaPorTelefono`,
  `SolicitudEnvio` con `OrigenEnvio`, y `sendTemplateConImagen`.
- `V1` **no se tocó**: los ajustes de P1 van en `V4__p1_canal_y_agenda.sql`.
- La zona horaria y la ruta del vault son las compartidas (`renaser.zona-horaria`,
  `renaser.vault.path`): P1 dejó de tener las suyas.
- El reloj es el bean de P2 (`RenaserConfig`), y la zona el bean `ZoneId`.

## 8. Desvíos del contrato, documentados

Ninguno cambia `contracts/*`. Los tres primeros necesitan que P2 los apruebe.

| # | Qué | Por qué | Impacto |
|---|---|---|---|
| 1 | `envio_programado` UNIQUE incluye `offset_min` | `recordatorio_evento` se reutiliza a −2 h y −1 h del mismo día: con la clave del contrato el segundo recordatorio nunca se programaría | Sólo P1. La clave del contrato sigue dentro |
| 2 | ~~`UNIQUE NULLS NOT DISTINCT`~~ — retirado | No existe en H2, donde corre la suite del equipo. Se resolvió con el centinela de la fila 8, que además quita la dependencia de PostgreSQL 15+ | — |
| 3 | `ChannelPolicy.ventanaAbiertaPorTelefono` | `PolicyGate.evaluar` recibe teléfono, no `conversacionId`, y la tabla `conversacion` es de P1 | Aditivo. Sin esto P2 no puede hacer el paso 4 de su gate |
| 4 | ~~`EventConfigSource.porDiaEvento`~~ — retirado | Los días con sus ids vienen de `MessagingContextSource`, que los tiene del dominio. El vault no declara ids y pedírselos obligaría a su lector a consultar la base | — |
| 5 | `WhatsAppGateway.sendTemplate` recibe `List<String>` | `contracts/templates.md` fija el **orden** de `{{1}}…{{n}}`; una lista lo hace imposible de romper | P2 `api/` también consume este puerto |
| 6 | `WhatsAppGateway.sendTemplateConImagen` | `qr_acceso` lleva cabecera IMAGE y Meta exige subir la media antes | Aditivo |
| 7 | `V4__p1_canal_y_agenda.sql` ALTERa las 8 tablas de P1 que creó `V1` | El molde de la hora 0 no podía prever lo que necesitan el worker y el canal | `V1` no se toca. Acordado con P2 el 15/09/2026 |
| 8 | `envio_programado.dia_evento_id` usa el UUID cero para «sin día» | `V1` lo declara NOT NULL y `confirmacion_registro` no pertenece a un día; con NULL la clave única no protege nada y `NULLS NOT DISTINCT` no existe en H2 | Sólo P1. Hacia fuera el centinela no se ve |

### CP1 — la inconsistencia del plan

`docs/13-plan-integracion.md` pide ver cuatro líneas `[FAKE WA]` a partir de un solo
`POST /api/intake`. Pero por contrato el **recordatorio depende de `AsistenteConfirmado`** y el
**QR de `TicketEmitido`**, que publica P2. La alternativa incorrecta sería autoconfirmar el
registro en producción para que la demo cuadre. Aquí no se toca producción: los eventos que
faltan los dispara el harness de `devsupport/demo`, y `CicloCompletoCP1IT` lo verifica
automáticamente en vez de mirar el log a ojo.

---

## 9. Qué necesita P1 de P2

**Ya no falta ninguno.** Los tres puertos que P1 propuso —declarados en `shared/ports/` y fuera
de `contracts/`— tienen implementación real desde el 16/09/2026:

| Puerto | Qué resuelve | Implementación real |
|---|---|---|
| `MessagingContextSource` | Teléfono y nombre para poder enviar; `telefono → asistente` para el inbound; el `contexto` del agente | `attendee/DominioMessagingContextSource` |
| `TicketAssetSource` | El PNG del QR por `ticketId` | `ticketing/QrTicketAssetSource` |
| `AgentActionSink` | Validar y ejecutar las `acciones[]` que propone el modelo | `attendee/AccionesAgenteNoCableadas` |

Y los del contrato tampoco: `PolicyGateImpl` y `VaultEventConfigSource` llegaron el 15/09/2026.

> **Los stand-in de `devsupport/` siguen existiendo, y a propósito.** Los dos primeros pasaron
> de `@ConditionalOnMissingBean` a `@Primary`, así que en `dev`/`demo`/`test` sigue mandando el
> de memoria: el harness de la demo fabrica contextos que no están en ninguna tabla, y varios IT
> de P1 mueven el estado de la inscripción a mano para ejercitar las reglas de supresión. Fuera
> de esos tres perfiles no se cargan y manda la implementación real. Es deuda reconocida: cuando
> esos IT dejen de necesitar el registro en memoria, vuelven a apagarse solos.

> **Hueco detectado en el vault:** `vault/eventos/<slug>.md` **no declara ids de día**, pero
> los eventos de dominio viajan con `diaEventoId`. El stand-in los deriva con
> `UUIDv3("dia:" + slug + ":" + fecha)`. P2 tiene que mapear esos días contra su tabla
> `dia_evento`: o el vault lleva el id, o P2 adopta esta misma derivación.

## 10. Qué necesita P1 de P4

`POST /agent/invoke` respondiendo el `AgentResult` de `contracts/openapi-agent.yaml`. Nada
más. Mientras no exista, `renaser.agente.modo=fake` y el fallback cubren el flujo completo, y
la demo de CP3 pasa igual.

---

## 11. Qué hay que hacer en Meta (manual)

P1 no tiene tu sesión de Meta. Esto lo haces tú; todo lo demás ya está construido.

### 11.1 App y número

1. **developers.facebook.com** → *Mis apps* → **Crear app** → tipo **Empresa**.
2. Añadir el producto **WhatsApp**.
3. *Configuración de la app → Básica*: copiar **App ID** y **Clave secreta de la app**
   → `META_APP_ID` y `META_APP_SECRET`.
4. *WhatsApp → Configuración de la API*: copiar **Identificador del número de teléfono** y
   **Identificador de la cuenta de WhatsApp Business**
   → `WHATSAPP_PHONE_NUMBER_ID` y `WHATSAPP_BUSINESS_ACCOUNT_ID`.

### 11.2 Token que no caduca

El token que muestra el portal **muere a las 24 h**. Hace falta uno de system user:

1. **business.facebook.com** → *Configuración del negocio* → **Usuarios → Usuarios del sistema**.
2. Crear uno con rol **Administrador**.
3. **Agregar activos** → la WABA → permiso de control total.
4. **Generar nuevo token** → app = la tuya → caducidad **Nunca** → permisos
   `whatsapp_business_messaging` y `whatsapp_business_management`.
5. Copiar → `WHATSAPP_TOKEN`. **Se muestra una sola vez.**

### 11.3 Números destinatarios de prueba

*WhatsApp → Configuración de la API → Administrar lista de números*. Hasta 5. **Cada persona
tiene que validar el código en su propio teléfono**: si no lo hace, no le llega nada y el error
aparece tarde.

### 11.4 Las cinco plantillas

*WhatsApp Manager → Plantillas de mensajes → Crear plantilla*. Nombres e idioma exactos de
`contracts/templates.md`, categoría **Utility**, y **la línea de baja en todas**:
`Responde BAJA para dejar de recibir estos mensajes.`

| Nombre | Variables (en orden) | Extra |
|---|---|---|
| `confirmacion_registro` | nombre · evento · fecha | Botones de respuesta rápida `CONFIRMO` y `NO_PODRE` |
| `recordatorio_evento` | nombre · evento · tiempoRestante · sede | — |
| `ubicacion_evento` | nombre · evento | — |
| `qr_acceso` | nombre · evento | Encabezado **IMAGEN** |
| `encuesta_post_evento` | nombre · evento | Botón que abre el Flow `feedback_evento` |

> Los botones de `confirmacion_registro` deben llevar **exactamente** los textos `CONFIRMO` y
> `NO_PODRE`: es lo que llega en `button.payload` y lo que P1 parsea.

> Tono utility, nada promocional. **Cerca de la mitad rebota a la primera**: mándalas lo
> primero y deja margen para corregir.

Cuando Meta las apruebe, registra el estado en la tabla `plantilla` (una plantilla que no está
ahí se considera `DESCONOCIDA` y el gate la rechaza — que es lo correcto).

### 11.5 Webhook

1. Levantar el túnel: `cloudflared tunnel --url http://localhost:8080`.
2. *App → WhatsApp → Configuración → Webhooks → Editar*.
3. **URL de devolución**: `https://<tu-tunel>/webhooks/whatsapp`.
4. **Token de verificación**: el mismo valor que pusiste en `WEBHOOK_VERIFY_TOKEN`.
5. **Verificar y guardar** — debe salir en verde. Si falla, el `GET` no está devolviendo el
   `hub.challenge`: revisa que el token coincida exactamente.
6. **Administrar → suscribirse al campo `messages`.**
   ⚠️ **Si te saltas este paso no llega absolutamente nada y Meta no da ningún error.** Es la
   trampa que más horas cuesta.

### 11.6 Los dos Flows

`meta/flows/README.md` tiene el paso a paso y el JSON listo para pegar.

### 11.7 Comprobación final

**Antes**, comprueba las credenciales sin levantar nada. Esta es la misma llamada que hace
`SincronizadorPlantillas`, así que si responde, el canal de salida está resuelto:

```bash
set -a; . ./.env; set +a
curl -s "https://graph.facebook.com/v23.0/$WHATSAPP_BUSINESS_ACCOUNT_ID/message_templates?fields=name,status&limit=5" \
  -H "Authorization: Bearer $WHATSAPP_TOKEN"
```

Una cuenta de prueba recién creada devuelve las plantillas de ejemplo de Meta
(`hello_world`, `jaspers_market_*`), no las nuestras. Es la respuesta correcta.

Y ahora sí, la aplicación:

```bash
set -a; . ./.env; set +a
./mvnw -Djava.version=21 spring-boot:run -Dspring-boot.run.profiles=dev,meta
```

**Las dos partes del comando importan, y no son cosmética:**

- `set -a; . ./.env; set +a` — **Spring no lee `.env`.** No hay dotenv en el `pom.xml`: las
  variables tienen que estar exportadas en el entorno o las credenciales llegan vacías y
  `CanalConfig` se niega a arrancar.
- `dev,meta`, y `dev` no es opcional: `Ed25519TicketSigner` sólo genera el par de claves solo
  en `dev` o `test`, y fuera de ahí exige `TICKET_PRIVATE_KEY`/`TICKET_PUBLIC_KEY`. `dev` trae
  además el harness de demo (`@Profile({"dev","demo"})`). El orden importa: `meta` va al final
  para que su `proveedor: meta` gane sobre el `fake` de `dev`.

> **`demo,meta` no arranca**, aunque parezca la combinación natural: `demo` no está en la lista
> de perfiles que generan el par de claves y el arranque muere con
> `Faltan TICKET_PRIVATE_KEY/TICKET_PUBLIC_KEY`.

**En producción**, sin perfil: `MessagingContextSource` ya no es un obstáculo —P2 entregó
`DominioMessagingContextSource` el 16/09/2026 y los stand-in de `devsupport/` no se cargan
fuera de `dev`/`demo`/`test`—, pero hay que aportar el par de claves del ticket a mano. Es
deliberado de P2: una clave generada al vuelo en producción invalidaría todos los QR ya
repartidos en el siguiente reinicio.

Manda `hello_world` a un número validado y responde desde el teléfono: la respuesta tiene que
aparecer como `whatsapp.inbound.received` en el log y como fila en `whatsapp_inbox`.

---

## 12. Pruebas

```bash
./mvnw -Djava.version=21 test      # 156 unitarias (P1 + P2), sin base de datos
./mvnw -Djava.version=21 verify    # + 70 de integracion
```

Las de P2 corren sobre **H2 en modo PostgreSQL**; las de P1 sobre **PostgreSQL real** en el
puerto 5434, porque `FOR UPDATE SKIP LOCKED` y el comportamiento de las claves unicas son de
PostgreSQL: con H2 se probaria otra base. Si la base no esta arriba se saltan con motivo
visible, nunca en falso verde.

Las `*IT` necesitan PostgreSQL real porque `FOR UPDATE SKIP LOCKED`,
`UNIQUE NULLS NOT DISTINCT` y el comportamiento de las violaciones de clave son de PostgreSQL:
con mocks se probaría el mock. Si la base no está arriba **se saltan con motivo visible**, no
se marcan verdes.

```bash
docker compose up -d postgres
```
