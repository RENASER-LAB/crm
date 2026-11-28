# Plan: R19 a R23 · Cierre (spec 042)

Base: rama `042-cierre`, desde `041-agente-ia` (incluye 036 a 041). Spec: `spec.md` (FR-01 a FR-41). Rutas: `bot/` =
`conversation-service/src/renaser_conversacion/`, `crm/` = `src/main/java/com/renaser/crm/renaser_crm/`, `ui/` = `crm-ui/src/app/`.
Se sigue `docs/21-convenciones-de-carpetas.md` (dominio, aplicación, infraestructura, web / dominio, infraestructura, api, workers).

## 1. Principios de diseño (SOLID y código limpio)

Pedido de Ricardo. Se cumple así, y cada pieza nueva dice **por qué no se mezcla con otra**:

- **Responsabilidad única.** Abrir un pase, armar su resumen, programar alertas, enviar una alerta y mostrarlas son cinco piezas.
- **Dependencias por puertos.** El dominio recibe interfaces (`Protocol` en Python, interfaces en Java); el SQL y el HTTP viven en infraestructura. Los casos de uso de Java usan puertos de `shared/ports`, nunca las tripas de otro módulo.
- **Abierto/cerrado.** El pago manual **no modifica** `RecibirAvisoPago`: crea un `AvisoPago` y lo usa. El origen `EQUIPO` se **agrega** a las tablas de `politica.py` y `calendario.py`, sin tocar los demás.
- **Sin duplicar y sin código muerto.** Se generaliza `SeguimientoNoResponde.emitir` (ya recibe `origen`) en lugar de copiarlo; no se agrega un parámetro ni una rama que nada use; cada función ≤ ~25 líneas.
- **Nombres del negocio, en español**: `Pase`, `Alerta`, `Responsable`, `CapturaDePago`, `ValidarCapturaDePago`.

### Piezas nuevas y por qué no se mezclan

| Pieza | Qué hace | Por qué no se mezcla con otra |
|---|---|---|
| `bot/dominio/pase.py` · `Pases` | Abre, actualiza y cierra el pase (reglas: uno abierto por conversación, ciclo `ABIERTO`→`ATENDIDO`/`CERRADO`). Recibe la conexión de quien lo llama. | Solo decide **cuándo hay un pase**; no arma texto ni envía nada. `Cola.completar` solo lo invoca. |
| `bot/dominio/pase_resumen.py` · `resumen_de_pase(...)` | Función pura: de motivo, perfil y últimos mensajes devuelve **3 líneas** ≤ 140. Sin SQL ni reloj. | Es la regla de FR-02/03/04; se prueba sola (propiedad: nunca más de 3 líneas). Cambiarla no toca el registro. |
| `bot/dominio/pase_motivos.py` · `MOTIVOS` | Tabla motivo → texto legible y siguiente paso. | Dato, no lógica; la consola y el resumen leen la misma tabla. |
| `bot/dominio/escalamiento.py` · `PlanDeAlertas` | Pura: con minutos y responsables devuelve **qué niveles tocan y a quién**, saltando bajas y repetidos (FR-09, 11, 12). | Es la regla de R20 sin reloj ni base: se prueba con tiempos sintéticos. |
| `bot/workers/alertas.py` · `Alertas` | Bucle `una_vez` con reloj inyectable: lee los pases abiertos, pide el plan, programa y envía. | Solo **orquesta**; no sabe de política ni de SQL de pases (los recibe por puertos). |
| `bot/infraestructura/pases.py` · `PasesPostgres`, `AlertasPostgres` | SQL de `pase_humano` y `alerta_pase`. | Todo el SQL en un lugar; el dominio no importa `psycopg`. |
| `bot/infraestructura/responsables.py` · `ResponsablesPublicados` | Lee `facts.escalamiento` de la publicación `marca:<id>` y devuelve `Responsable`. | Adaptador del puerto `OrigenDeResponsables`; si algún día vienen de otro lado, solo cambia este. |
| `bot/dominio/conversacion_equipo.py` · `CuartoDelEquipo` | Busca o crea la conversación `equipo` del responsable. | No mezcla leads con personal; es lo único que sabe que un responsable «es» una conversación. |
| `bot/dominio/captura_pago.py` · `CapturasDePago` | Registra la captura (`pago_captura_revision`), su imagen privada y su estado (`PENDIENTE`/`VALIDADA`/`RECHAZADA`). | Separa **el hecho de la captura** de `MetodosDePago` (que ya tiene 800 líneas); `MetodosDePago.captura` solo la llama. |
| `bot/dominio/acceso_vip.py` · `AccesoVip` | Dado un pago confirmado, arma la propuesta del grupo de la campaña (reutiliza `SelectorTurno` y `propuesta_de`). | Un solo motivo de cambio: qué se manda al pagar. `workers/pagos.py` solo la encola. |
| `bot/api/pases.py` | Rutas `/v1/pases` y `/v1/capturas` (esquemas y permisos). | La API no tiene reglas; delega en `Pases` y `CapturasDePago`. |
| `crm/escalamiento/` (módulo) | `dominio/Responsable`, `ReglaDeEscalamiento`; `aplicacion/GestionEscalamiento`; `infraestructura/EscalamientoJdbc`; `web/EscalamientoController`. | Responsables y tiempos son datos de la marca; no se mezclan con `agente/` ni con `conversationclient/`. |
| `crm/pagos/aplicacion/ValidarCapturaDePago.java` | Caso de uso: pide la orden, arma el `AvisoPago` `MANUAL` y lo pasa por `RecibirAvisoPago.aplicar`; audita. | Un solo caso de uso por clase. No sabe del bot: avisa por el puerto `CapturasDelBot`. |
| `crm/shared/ports/CapturasDelBot.java` + `crm/conversationclient/CapturasConversacion.java` | Puerto (lista, imagen, resolver) y su adaptador HTTP al bot. | El módulo `pagos` no importa `conversationclient`: depende del puerto (convención 21). |
| `crm/pagos/web/PagosPorValidarController.java` | Rutas admin; valida permiso y traduce DTO. | Sin lógica: delega en `ValidarCapturaDePago`. |
| `ui/core/escalamiento/escalamiento-api.ts`, `ui/core/pagos/pagos-por-validar-api.ts`, `ui/core/conversaciones/pase-api.ts` | Clientes HTTP y modelos. | Los componentes no hablan HTTP. |
| `ui/features/conversations/pase-humano.ts` | Tarjeta del pase (solo presentación). | No toca `atencion.ts` (que ya pasó de 600 líneas); se incrusta con una línea. |
| `ui/features/pagos/pagos-por-validar.ts` | Lista y botón. | Pantalla propia, por su dueño de negocio (pagos). |
| `ui/features/marcas/alertas-marca.ts` | Responsables y minutos. | Una pestaña, un componente, como `agente-marca.ts`. |

## 2. Migraciones exactas (verificar antes del PR)

Bot: `origin/main` llega a `034_alta_desde_el_portal_ex.sql`; esta rama a `038_agente_ia.sql` → **`039_cierre.sql`**.
CRM: V72 es de la 041 → **`V73__escalamiento_y_pago_manual.sql`**. Repetir
`git fetch -q origin && git ls-tree --name-only origin/main conversation-service/migrations/ src/main/resources/db/migration/` al abrir el PR.

### Bot · `conversation-service/migrations/039_cierre.sql` (solo aditiva)

```sql
-- Cierre (spec 042, R19 a R23). Solo agrega: sin filas nuevas, el bot se comporta como antes.
ALTER TABLE conversacion ADD COLUMN equipo boolean NOT NULL DEFAULT false;   -- responsables: no son leads

CREATE TABLE pase_humano (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 origen text NOT NULL CHECK (origen IN ('AGENTE','BOT','PAGO','CITA','PORTERO')),
 motivo text NOT NULL CHECK (char_length(motivo) BETWEEN 1 AND 60),
 resumen text NOT NULL CHECK (char_length(resumen) <= 450),            -- 3 líneas separadas por \n
 estado text NOT NULL DEFAULT 'ABIERTO' CHECK (estado IN ('ABIERTO','ATENDIDO','CERRADO')),
 abierto_en timestamptz NOT NULL DEFAULT now(), resuelto_en timestamptz, resuelto_por text,
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito));
CREATE UNIQUE INDEX pase_abierto_uk ON pase_humano (conversacion_id) WHERE estado = 'ABIERTO';
CREATE INDEX pase_abierto_hora_idx ON pase_humano (abierto_en) WHERE estado = 'ABIERTO';

CREATE TABLE alerta_pase (
 id uuid_v7 PRIMARY KEY, pase_id uuid_v7 NOT NULL REFERENCES pase_humano (id) ON DELETE CASCADE,
 nivel smallint NOT NULL CHECK (nivel BETWEEN 1 AND 3),
 responsable_nombre text NOT NULL, destino text,                       -- E.164; solo para enviar
 estado text NOT NULL CHECK (estado IN ('PROGRAMADA','ENVIADA','OMITIDA','FALLIDA')),
 motivo text, envio_id uuid_v7, programada_para timestamptz NOT NULL, enviada_en timestamptz,
 UNIQUE (pase_id, nivel));                                             -- una sola vez por nivel (FR-11)

CREATE TABLE pago_captura_revision (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 mensaje_id uuid_v7 NOT NULL, registro_id uuid, campana_id uuid,
 medio_id uuid_v7,                                                     -- imagen privada (NULL si no se guardó)
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','VALIDADA','RECHAZADA')),
 creada_en timestamptz NOT NULL DEFAULT now(), resuelta_en timestamptz, resuelta_por text, nota text,
 UNIQUE (mensaje_id));
CREATE INDEX captura_pendiente_idx ON pago_captura_revision (cuenta_id, creada_en) WHERE estado = 'PENDIENTE';
-- No se toca `envio.origen` (no tiene CHECK) ni `autorizacion_envio.finalidad` (se usa TRAMITE).
```
Pruebas: aplica sobre 038; las columnas existentes quedan intactas; el índice único impide dos pases abiertos; `(pase, nivel)` único.

### CRM · `src/main/resources/db/migration/V73__escalamiento_y_pago_manual.sql` (H2 y Postgres: sin índices parciales)

```sql
-- Cierre (spec 042). Solo agrega.
CREATE TABLE escalamiento_regla (
  marca_id uuid PRIMARY KEY REFERENCES marca (id),
  activo boolean NOT NULL DEFAULT false,
  minutos_siguiente integer NOT NULL DEFAULT 5 CHECK (minutos_siguiente BETWEEN 1 AND 60),
  minutos_jefe integer NOT NULL DEFAULT 15 CHECK (minutos_jefe BETWEEN 2 AND 120),
  actualizada_en timestamp with time zone NOT NULL, actualizada_por text,
  CONSTRAINT ck_escalamiento_minutos CHECK (minutos_jefe > minutos_siguiente));
CREATE TABLE escalamiento_responsable (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  cuenta_id uuid,                                    -- número de WhatsApp; NULL = toda la marca
  orden smallint NOT NULL CHECK (orden BETWEEN 1 AND 20),
  nombre text NOT NULL, telefono text NOT NULL,      -- normalizado E.164
  rol text NOT NULL CHECK (rol IN ('RESPONSABLE','JEFE')),
  silencio_desde text, silencio_hasta text,          -- 'HH:MM' en la zona de la marca (Q-A6); NULL = sin silencio
  activo boolean NOT NULL DEFAULT true,
  CONSTRAINT uq_escalamiento_orden UNIQUE (marca_id, cuenta_id, orden));
CREATE TABLE pago_validacion_manual (
  id uuid PRIMARY KEY, captura_id text NOT NULL, orden_id uuid NOT NULL REFERENCES orden_pago (id),
  validado_por text NOT NULL, validado_en timestamp with time zone NOT NULL, nota text,
  CONSTRAINT uq_validacion_captura UNIQUE (captura_id));   -- idempotencia: una captura, una validación
```
Sin `orden_pago.metodo` nuevo: el medio `MANUAL` va en `orden_pago.medio` (texto libre). Pruebas: H2 y Postgres; sin filas, nada cambia.

## 3. Lo que se reutiliza (con archivo:línea) y cómo se amplía

| Reutiliza | Dónde | Cómo se amplía (sin rehacer) |
|---|---|---|
| Cierre del turno con `derivar` | `bot/workers/cola.py:289,482` | Una línea llama `Pases.abrir(...)` dentro de la misma transacción; el motivo sale de `propuesta.motivo`; `Propuesta` ya existe (`modelos.py:47`). |
| Portero de redes | `bot/dominio/redes.py:226-234` | Misma llamada, origen `PORTERO`. |
| Atención humana | `bot/dominio/atencion.py:106` (`Atencion.comando`), `cola.py:166` | `TOMAR` → `Pases.atender`; `CERRAR`/`DEVOLVER`/`devolver_sin_atender` → `Pases.cerrar`. |
| `pasar_a_humano` del agente | `bot/dominio/agente_herramientas.py:243-258`, `agente.py:295` | El `resumen` y el `pase` ya viajan en `Resultado`; solo se pasan a `Pases.abrir`. |
| Resumen con IA bajo demanda | `agent-service/.../routes.py:275`, `ui/features/conversations/resumen-ia.ts` | Sin cambios; queda como ayuda extra. |
| Captura | `bot/dominio/pagos_metodos.py:716-760`, `026_pago_metodos.sql:28` | `MetodosDePago.captura` devuelve `derivar=True` y llama `CapturasDePago.registrar`; el texto `CAPTURA` (línea 80) se vuelve el editable `captura_recibida`. |
| Descarga de medios | `bot/infraestructura/medios.py:226-266` (`descargar`), almacén privado (`almacen_privado_configurado`) | `CapturasDePago` usa el mismo puerto de canal y el mismo almacén; solo cambia la regla de **qué** se descarga (imagen/PDF con pago pendiente). |
| Emisión por política | `bot/dominio/seguimiento_recorrido.py:390` (`emitir`), `politica.py:96-160`, `calendario.py:71` | El origen `EQUIPO` se agrega a `finalidades` (TRAMITE) y queda **fuera** de `_CLASES` (no proactivo: sin horario de contacto). `emitir` ya recibe `origen`/`clave`/`accion`. |
| Bucle y mantenimiento | `bot/workers/main.py:100-143` | Una línea: `Alertas.una_vez()` en el ciclo, con su propio intervalo de 15 s. |
| Plantillas aprobadas | `bot/workers/plantillas.py` (`FINALIDAD_NUEVA = TRAMITE`) | Sin cambios: las dos plantillas entran solas con TRAMITE. |
| Pago confirmado y «llegó» | `bot/workers/pagos.py:173-198` | `_avisar_pagado` encola además `AccesoVip` una vez (misma transacción, misma marca `PAGADO`). |
| Grupo de la campaña | `bot/dominio/grupos.py:282-296,365` (`SelectorTurno`, `ya_enviado`), `crm/…/V39__grupos_whatsapp.sql:31` (`campana.grupo_whatsapp_id`) | Sin cambios de datos. |
| Cobro, Yape y cupos | `crm/pagos/aplicacion/PagoConYape.java`, `ElegirMetodoDePago`, `crm/cupos/Cupos.java:85-201`, `RecibirAvisoPago.java:97` | Sin cambios; la prueba literal los recorre. |
| Entrega al pagar | `crm/pagos/aplicacion/EntregaDePago.java:57-76` | Sin cambios (la validación manual pasa por `aplicar`, que la invoca). |
| Etapas | `crm/api/EtapaOportunidad.java:83-89` | Sin cambios (según Q-A1). |
| Agenda | `crm/citas/**`, `bot/dominio/citas.py`, `crm/citas/aplicacion/PlantillasDeAgenda.java:119` | Solo plantillas Meta y E2E; sin código nuevo. |
| Publicación de la marca | `crm/conversationclient/FactsDeMarca.java:71-79`, `bot/workers/cola.py:182` (`separar_marca`) | Se agrega `facts.escalamiento` solo si la marca tiene regla; sin ella el hash no cambia. |
| Textos editables del agente | `crm/agente/dominio/TextosDelAgente.java` (041) | Se suman claves `captura_rechazada` y `acceso_vip`; no se crea otra tabla de textos. |

## 4. Bot (`bot/`)

### 4.1 Pase y resumen (R19)
- `Pases.abrir(conn, convo, origen, motivo, resumen)`: si hay uno `ABIERTO`, actualiza motivo y resumen (no el reloj); si no, inserta. `atender` y `cerrar` actualizan el estado. Todo con la conexión recibida (misma transacción que el turno).
- `resumen_de_pase(motivo, perfil, ultimos, resumen_agente=None) -> str` devuelve `"\n".join(l1, l2, l3)`; recorta con `recortar(texto, 140)`; ya usa `es_delicado` de `agente_guardas`.
- `GET /v1/conversaciones/{id}/pase` y campo opcional `pase` en `ResumenConversacion` (`contratos.py:793`) con `{motivo, motivo_texto, resumen[], abierto_en, estado, alertas[{nivel, responsable, estado, motivo, enviada_en}]}`.

### 4.2 Alertas (R20)
- `PlanDeAlertas.siguientes(pase, responsables, reglas, alertas_previas, ahora) -> list[AlertaPorEnviar]` (pura). Nivel 1: al abrir; nivel 2: `abierto_en + minutos_siguiente`; nivel 3: `abierto_en + minutos_jefe`. Aplica FR-11 y FR-12.
- `Alertas.una_vez()`: (1) lee pases abiertos, (2) pide el plan, (3) inserta `alerta_pase` `PROGRAMADA` (único por nivel), (4) envía las vencidas con `SeguimientoNoResponde.emitir(origen="EQUIPO", clave=f"alerta:{pase}:{nivel}", …)` a la conversación `equipo` del responsable (`CuartoDelEquipo`), (5) marca `ENVIADA`/`OMITIDA`/`FALLIDA`. Reloj inyectable (`reloj=ahora`) y modo `CONVERSATION_ALERTAS_MODO` (`settings.py`).
- `politica.py`: `"EQUIPO": "TRAMITE"` en `finalidades`. La autorización de la alerta es la propia del bot (como la de `workers/pagos.py:229`): permiso `TRAMITE` con evidencia `{origen: "alerta_pase"}`.
- `Cola.tomar` (`cola.py:38`) y `Bandeja` (`bandeja.py:155-177`) excluyen `conversacion.equipo`; el portero no abre pases para ellas.

### 4.3 Capturas y validación (R22)
- `CapturasDePago.registrar(turno, mensaje, registro, campana)` inserta `pago_captura_revision` (único por mensaje) y, si hay almacén privado, descarga y guarda la imagen (≤ 5 MiB, imagen o PDF). Retención: `retencion.py` purga a los 30 días (`settings.captura_retencion_dias`) y al resolver.
- Rutas (scope `channel:send` no basta; scope propio `crm:capturas`): `GET /v1/capturas?estado=PENDIENTE`, `GET /v1/capturas/{id}/archivo` (bytes, solo con credencial del CRM), `POST /v1/capturas/{id}/resolver` `{estado: VALIDADA|RECHAZADA, por, nota}` con `Idempotency-Key`. El bot **no** valida: solo registra lo que el CRM le dice.
- `VALIDADA` programa «llegó» al instante (marca `PAGADO` pendiente → `avisar_pagados` en su próxima vuelta) y `RECHAZADA` envía `captura_rechazada` como respuesta de servicio dentro de la ventana.

### 4.4 Acceso VIP (R21/R22)
- `AccesoVip.propuesta(selector) -> Propuesta | None`: grupo de la campaña del pago (`pago_eleccion.campana_id`); `None` si no hay grupo, ya se envió o es evento gratuito. `Pagos._avisar_pagado` la encola con el mismo `_encolar` (sin duplicar el armado de envío).

## 5. CRM (`crm/`)

| Archivo | Qué hace |
|---|---|
| `escalamiento/…` (módulo nuevo, `package-info.java`) | Casos: `GestionEscalamiento.guardar(marca, regla, responsables)` (valida teléfonos, orden único, rol `JEFE`, minutos), `leer`. Audita. |
| `conversationclient/FactsDeMarca.java` | `facts.escalamiento = {activo, minutos:{siguiente, jefe}, responsables:[…]}` solo si hay regla; los teléfonos viajan al bot por la publicación (red privada). |
| `pagos/aplicacion/ValidarCapturaDePago.java` | 1) `CapturasDelBot.obtener(id)` (debe estar `PENDIENTE`); 2) orden pendiente de esa persona y campaña (`OrdenesPago`) o `SolicitarCobro`; 3) `AvisoPago(PAGADO, idAviso="manual:"+captura, medio "MANUAL", importe = el de la orden)`; 4) `RecibirAvisoPago.aplicar`; 5) `pago_validacion_manual` + auditoría `PAGO_VALIDADO_MANUAL`; 6) `CapturasDelBot.resolver`. Idempotente por `captura_id`. `RechazarCapturaDePago` hace lo propio sin tocar la orden. |
| `pagos/web/PagosPorValidarController.java` | Rutas de §5.1; exige el permiso `pagos:validar` (propiedad `renaser.pagos.validar-permitido`, igual que `agente.encender-permitido`). |
| `conversationclient/CapturasConversacion.java` | Adaptador del puerto; usa el token con scope `crm:capturas` (no el que usa el agente). |
| `conversationclient/web/IntegracionAgenteController.java` | **Sin** ruta de validar: el bot no puede (AC-05). |
| `agente/dominio/TextosDelAgente.java` | Claves `captura_rechazada`, `acceso_vip`. |

### 5.1 Rutas (T00)
Admin (`/api/admin`): `GET|PUT /marcas/{id}/escalamiento`; `GET /pagos/por-validar?marcaId=`; `GET /pagos/capturas/{id}/archivo`;
`POST /pagos/capturas/{id}/validar` (`Idempotency-Key`, cuerpo `{nota?}`); `POST /pagos/capturas/{id}/rechazar` `{motivo}`.
Bandeja (proxy existente `ui` → CRM → bot): `GET /api/bandeja/conversaciones/{id}/pase`.

## 6. Plantillas Meta nuevas (`meta/plantillas/*.json`, idioma `es`, categoría UTILITY, creadas por API)

Sin las palabras `código`, `acceso`, `verificación`, `PIN`; la variable no abre ni cierra el cuerpo; pie ≤ 60 sin variables (README de `meta/plantillas`).

| Nombre | Variables | Texto propuesto |
|---|---|---|
| `alerta_pase_humano` | `{{1}}` nombre del responsable · `{{2}}` marca · `{{3}}` primer nombre de la persona · `{{4}}` motivo | «Hola {{1}}, en {{2}} {{3}} espera a una persona del equipo por {{4}}. Ábrela en el panel para atenderla cuanto antes.» + botón URL «Abrir» (`…/conversaciones?abrir={{1}}` con el id corto del pase) + pie «Aviso interno del equipo.» |
| `alerta_pase_sin_atender` | `{{1}}` nombre del responsable · `{{2}}` marca · `{{3}}` primer nombre · `{{4}}` minutos | «Hola {{1}}, en {{2}} {{3}} lleva {{4}} minutos sin atención. Si puedes, tómala ahora en el panel; de lo contrario pasará a la siguiente persona.» + botón URL + el mismo pie |
| `cita_confirmacion`, `cita_preparacion`, `cita_recordatorio_largo`, `cita_recordatorio_corto`, `cita_reagendar` (R23) | `{{1}}` nombre · `{{2}}` fecha y hora · `{{3}}` responsable · `{{4}}` enlace (la de preparación sin botón; las demás con botón «Reagendar») | El texto sugerido de `PlantillasDeAgenda.sugerido` (sin duplicar: el JSON se genera de ahí en T-C07 y se revisa por la regla de «variable al final»). Los nombres son los **valores por defecto**; la agenda guarda el nombre que elijan. |

Nombres a confirmar en Q-A11. `contracts/templates.md` suma las 7 filas. En `finalidad` entran solas como TRAMITE (`plantillas.py`).

## 7. Consola (`ui/`)

| Archivo | Qué hace |
|---|---|
| `core/conversaciones/pase-api.ts`, `core/escalamiento/escalamiento-api.ts`, `core/pagos/pagos-por-validar-api.ts` (+ `.spec.ts`) | Clientes y modelos de §4.1 y §5.1. |
| `features/conversations/pase-humano.ts` (+ spec) | Tarjeta: motivo, 3 líneas, «espera hace N min», alertas (nivel, a quién, estado). Se incrusta en `conversacion-abierta.ts` con una línea. Chip de motivo en `conversation-list.ts`. |
| `features/marcas/alertas-marca.ts` (+ spec) | Pestaña «Alertas»: encendido, minutos, lista ordenada con rol y silencio, avisos «sin plantilla aprobada», prueba «enviar alerta de ejemplo» solo en modo falso. `marca-detalle.ts` suma la pestaña. |
| `features/pagos/pagos-por-validar.ts` (+ spec) | Lista, vista previa de la imagen, «Validar pago» con confirmación del monto, «Rechazar». Ruta `pagos` en `app.routes.ts` y entrada de menú con contador. |
| `features/contactos/…` (cambio mínimo) | Insignia «VIP» en la ficha cuando hay orden `PAGADA` de entrada de pago. |

Español de Perú, sin jerga; validar y rechazar piden confirmación en la propia pantalla (nada de `confirm()`).

## 8. `agent-service` (mínimo)

`agents/conversacion/prompts.py`: el pedido de `pasar_a_humano.resumen` dice «3 líneas: quién y qué, qué pidió, por qué pasa». No hay endpoint nuevo ni otra llamada al modelo: el pase no depende de una IA (D-02).

## 9. E2E · escenario `cierre`

`conversation-service/tools/probar_integracion_crm.py`: `probar_cierre(salida)` y la rama `if sys.argv[1:] == ["cierre"]` (mismo formato `APROBADO/FALLIDO`). Bot real (workers de turnos, pagos y alertas), CRM real, canal falso, pasarela en sandbox/simulador, reloj controlado, bases 15434/15435, **nunca** el número real. Cada caso en **evento gratuito y de pago**.

| Caso | Qué prueba |
|---|---|
| C0 | Compatibilidad: alertas apagadas y sin responsables → mismas respuestas; pase abierto sin envíos a WhatsApp |
| C1 (R19) | El bot de botones y el agente derivan: `pase_humano` con motivo y **3 líneas** (≤ 140, sin teléfono ni delicado); `GET …/pase` y chip; segundo derivar no crea otro; tomar → `ATENDIDO` |
| C2 (R20) | Tres responsables; pase sin atender: alerta 1 en t0, 2 a los 5 min, 3 a los 15 min (reloj controlado), a los destinatarios correctos, una vez cada una; tomar a los 3 min cancela 2 y 3; responsable con `BAJA` se omite; sin plantilla aprobada → `OMITIDA`; el responsable que contesta no recibe respuesta del bot ni abre pase |
| C3 (R21) | Persona elige Yape en el menú, paga en sandbox: cupos libres N → N−1, «llegó», entrada y **grupo** una sola vez; sin cupo → devolución y lista de espera, sin acceso; evento **gratuito**: sin oferta VIP ni acceso automático |
| C4 (R22) | Captura de imagen con orden pendiente → pase `captura_pago` (también con el agente, sin pasar por el modelo), imagen guardada; validar por la ruta admin → orden `PAGADA` `MANUAL`, cupo −1, recibe grupo y entrada, etapa según Q-A1; rechazar → mensaje y pase abierto; doble validación → una; **el token del bot recibe 403** al validar; gratuito → pase sin nada que validar |
| C5 (R23) | Agenda de ensayo (responsable Kelin, tramos, número) con plantillas aprobadas: el asistente pide cita, elige horario, queda `AGENDADA` en la agenda y en `CalendarioFalso`; el mismo horario no se toma dos veces; evento gratuito y de pago |

### Prueba de pantalla (obligatoria por I-002) · `e2e/playwright/tests/cierre.spec.ts`
Se corre con `E2E_SPECS=tests/cierre.spec.ts e2e/playwright/correr-grupos.sh <carpeta>` (y se agrega a la lista por defecto del script) y con
`.arnes/chequear-playwright.sh specs/Draft/042-cierre <registro>` en OK. Pila `pila-grupos.py` (perfil dev, canal falso, modo de alertas `falso`, permiso de validar encendido). Pasos:
1. `/marcas/<id>` → pestaña «Alertas»: encender, poner minutos 1 y 2, agregar tres responsables (el último `JEFE`), guardar y ver el aviso de plantilla.
2. Sembrar un pase sin atender por la API de integración del bot; en «Conversaciones» ver el chip y la **tarjeta del pase** con sus 3 líneas y el motivo; esperar y ver pasar las alertas 1, 2 y 3 a `ENVIADA` con nombres y horas.
3. Tomar otra conversación a tiempo: sus alertas 2 y 3 quedan canceladas.
4. Sembrar una captura de pago; ir a `/pagos`: ver la fila con vista previa y el monto; «Validar pago» → confirmar; la fila desaparece, el contador baja, la ficha muestra la insignia «VIP» y la etapa; «Rechazar» en otra fila muestra el mensaje.
5. `/agendas/<id>`: la agenda de Kelin con su horario libre; elegir horario por la API del bot y ver la cita en la lista.
Capturas en `E2E_CAPTURAS`. DeepSeek no interviene (el agente va con el modelo falso).

## 10. Contratos (T00, un solo commit antes de los carriles)
`contracts/openapi-conversation.yaml`: `GET /v1/conversaciones/{id}/pase`, `pase` en `ResumenConversacion`, `/v1/capturas*`. `contracts/openapi-crm.yaml`: rutas de §5.1.
`contracts/openapi-chatbot-integration.yaml`: `facts.escalamiento` y el scope `crm:capturas`. `contracts/templates.md`: las 7 plantillas. `contracts/events.md`: sin cambios.
Reglas de siempre: descripciones con coma o dos puntos entre comillas; una publicación `marca:<id>` sin `escalamiento` sigue válida (el lector la tolera: se verifica).

## 11. Riesgos técnicos y respuestas

| Riesgo | Respuesta |
|---|---|
| `Cola.completar` crece | Solo recibe una llamada a `Pases.abrir`; el resto vive en módulos nuevos |
| Dos workers envían la misma alerta | `UNIQUE (pase_id, nivel)` + `emitir` con clave `alerta:<pase>:<nivel>` |
| El feed tarda en traer cambios de responsables | Se mide en C2; el ciclo de sincronización es de valor del bot |
| La alerta rompe la política de la conversación del responsable | `EQUIPO` tiene finalidad propia en `politica.py` y prueba unitaria de rechazo |
| Meta rechaza las plantillas | Se editan, no se borran; las alertas quedan `OMITIDA` visibles |
| El orden de despliegue | bot (039) → CRM (V73) → consola; todo apagado hasta que Ricardo encienda |

## 12. Método de trabajo (skill `ub-mode`)

Primero que funcione, luego que quede bien, y se abre PR (no se empuja a main: fusiona Ricardo).

1. **Primero que funcione, con TDD.** Cada tarea de `tasks.md` empieza por **la prueba que falla** (se ve fallar por la razón esperada) y recién
   después el cambio mínimo que la pasa. Si una prueba honesta no es práctica (por ejemplo, Google real), se dice y no se escribe una mala.
2. **Forma de los datos antes de la lógica.** Las migraciones 039 y V73 y los esquemas de T00 van primero; el estado ilegal se hace imposible
   con la estructura: índice único de un pase abierto por conversación, `UNIQUE (pase, nivel)`, `UNIQUE (mensaje)`, `UNIQUE (captura)`,
   `CHECK` de estados y de minutos (`minutos_jefe > minutos_siguiente`).
3. **Lógica de negocio en funciones puras.** `resumen_de_pase`, `PlanDeAlertas`, `AccesoVip.propuesta` y las reglas de `ValidarCapturaDePago`
   (elegir la orden, armar el aviso) no tocan reloj, red ni base: reciben datos y devuelven decisiones. Los workers y adaptadores solo ejecutan.
4. **Validar donde entra.** Teléfonos (E.164), motivos (lista cerrada), minutos, tamaño y tipo de la captura y el `Idempotency-Key` se parsean
   **una vez** en la API del bot, en los controladores del CRM o en el cliente de la consola; adentro se confía.
5. **Idempotencia.** Abrir pase, enviar alerta, registrar captura, validar y resolver se pueden repetir o reanudar tras una caída y terminan en
   el mismo estado (claves y únicos de arriba; `emitir` con clave `alerta:<pase>:<nivel>`; `aplicar` ya distingue avisos repetidos).
6. **Causa raíz y sin duplicar.** Se generaliza `emitir` y se reutiliza `RecibirAvisoPago.aplicar`; ninguna guarda tapa un fallo: si una prueba
   existente se rompe (la de captura que ahora deriva) se corrige su expectativa con la razón escrita en el commit.
7. **Compuertas de calidad al cerrar cada carril.** CRAP < 10 por función (se parte o se prueba), duplicación ≥ 0,8 eliminada (dryer),
   mutaciones: cubrir lo no cubierto, matar sobrevivientes y borrar código muerto (mutator). Las herramientas se usan **si están instaladas**; si no, se
   anota en el registro y se hace con la cobertura y la revisión del verificador. Las pruebas llaman al código como lo haría su usuario
   (API, worker con reloj controlado, pantalla) y no a detalles internos.
8. **Registro.** Cada tarea deja en su commit el porqué, el qué y cómo se probó; el log de acciones se entrega al cerrar.
