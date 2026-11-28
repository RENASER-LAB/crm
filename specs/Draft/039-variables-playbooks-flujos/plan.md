# Plan: C5 · C4 · R4 · variables, playbooks y flujos (spec 039)

Base: rama `039-variables-playbooks-flujos`, desde `038-marcas-numeros-asistente`. Spec: `spec.md` (FR-01 a FR-30). Convención de
carpetas: `docs/21-convenciones-de-carpetas.md` (CRM por módulo y capa; bot `dominio`/`workers`/`api`/`infraestructura`; consola
`features/` y `core/`). Un archivo de más de ~800 líneas no crece: `conversacion-bot.ts` (833) y `contratos.py` (>1000) reciben
piezas **nuevas en archivos nuevos**.

## 1. Dónde vive cada dato y cómo llega

```
Consola ──► CRM ──────────────────────────────► Bot
 campaña: enlace  dia_evento.enlace_virtual ──► feed campana:<id>/evento.facts.dias[].lugar.enlace_virtual
                  └► ParametrosPlantilla {{4}} al ENVIAR el recordatorio (CRM, sin pasar por el bot)
 alta desde       campana.playbook (modelo) ──► solo CRM; el modelo nunca va al feed
 playbook         recorrido_flujo.borrador copiado del modelo
 Automatizaciones recorrido_version.definicion.flujos ──feed recorrido:<id>──► recorrido_version (bot)
                  seguimiento_envio (flujo=<id>) ◄── disparos: frase, hechos del CRM (INSCRIPCION, PAGO_CONFIRMADO)
 Ejecuciones      ◄── GET proxy ◄─────────────── bot: filas de seguimiento_envio por flujo
```

| Dato | Dueño | Tabla / columna | Cómo llega |
|---|---|---|---|
| Enlace de la sesión | CRM | `dia_evento.enlace_virtual` (nuevo) | recordatorio: `MessagingContext.Dia.lugar` (CRM); bot: `lugar.enlace_virtual` del feed |
| Marca de playbook | CRM | `campana.playbook` (nuevo) | no sale del CRM |
| Flujos | CRM (definición) / Bot (ejecución) | `recorrido_version.definicion.flujos` (JSON, sin tabla) / `seguimiento_envio` (columnas nuevas) | feed `recorrido:<id>` |

## 2. Migraciones exactas

Confirmado con `git fetch` y `git ls-tree origin/main`: `main` tiene el CRM hasta V65 y el bot hasta 034; V66 está en el PR #116,
V67 en 037, V68 y bot 035 en 038. Antes de numerar se vuelve a mirar; el contenido no depende del número.

### CRM · `src/main/resources/db/migration/V69__variables_playbooks.sql` (corre en H2 y Postgres: sin índices parciales)
```sql
ALTER TABLE dia_evento ADD COLUMN enlace_virtual text;
ALTER TABLE campana ADD COLUMN playbook text;
ALTER TABLE campana ADD CONSTRAINT ck_campana_playbook CHECK (playbook IS NULL OR playbook IN
  ('EVENTO_GRATUITO','EVENTO_PAGADO','MASTERCLASS_VIRTUAL','RETIRO','CITA_UNO_A_UNO','VENTA_PRODUCTO','FIDELIZACION','REACTIVACION'));
ALTER TABLE campana ADD CONSTRAINT uq_campana_playbook UNIQUE (playbook);   -- NULL se repite; un modelo por tipo
```
Solo agrega. No hay tablas de flujos ni de playbooks (A-05, AC-16 de la 037). El sembrado de los dos modelos **no** va en SQL:
lo hace `SembradorDePlaybooks` (Java, idempotente) porque necesita evento, marca y recorrido.

### Bot · `conversation-service/migrations/036_flujos_recorrido.sql`
```sql
ALTER TABLE seguimiento_envio ADD COLUMN flujo text NOT NULL DEFAULT 'seguimiento';
ALTER TABLE seguimiento_envio ADD COLUMN base_en timestamptz;               -- arranque del flujo (para «respondió»)
ALTER TABLE seguimiento_envio ADD COLUMN prueba boolean NOT NULL DEFAULT false;  -- «Ejecutar con una persona» del panel
-- paso 0..4 -> 0..9 (un flujo tiene hasta 10 pasos); estado nuevo EVALUADO (la condición no envía, elige rama)
-- Los CHECK y la UNIQUE se buscan por pg_get_constraintdef en un bloque DO (como la 035) y se recrean:
--   CHECK (paso BETWEEN 0 AND 9)
--   CHECK (estado IN ('PENDIENTE','ENVIADO','CANCELADO','OMITIDO','EVALUADO'))
--   CHECK (estado<>'ENVIADO' OR envio_id IS NOT NULL)            -- sin cambio
--   UNIQUE (recorrido_id, ancla_mensaje_id, flujo, paso)         -- antes sin flujo
CREATE INDEX seguimiento_envio_flujo_idx ON seguimiento_envio(flujo, estado);
```
Las filas de la 036 quedan con `flujo='seguimiento'`; su clave única sigue siendo única. `ancla_mensaje_id` no tiene FK: en los
flujos por hecho es `uuid5(hecho)` (determinista, así el hecho dispara una sola vez).

Pruebas de migración: filas de seguimiento previas intactas; mismo `ON CONFLICT` efectivo; `ENVIADO` sin `envio_id` sigue rechazado.

## 3. CRM (Java) · `src/main/java/com/renaser/crm/renaser_crm/`

### C5
| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `attendee/DiaEvento.java` | `enlaceVirtual` (get/set); **no** cambia `tieneLugarPropio()` |
| puerto | `shared/ports/Lugar.java` | campo `enlaceVirtual` (constructor de 5 argumentos se conserva, queda nulo) |
| dominio | `attendee/LugarDeDia.java` | lleva `enlaceVirtual` del día; si el día no tiene lugar propio pero sí enlace, devuelve el lugar del evento **con** el enlace del día |
| aplicación | `scheduling/application/ParametrosPlantilla.java` | `textoSede(...)` agrega el enlace según FR-04; sin enlace, rama idéntica a la actual |
| aplicación | `campanas/aplicacion/DiasDeCampana.java` (`DiaPedido`), `AltaCampana.DatosCampana`, `GestionCampanas`, `ConsultasCampanas` | `enlaceVirtual`: validación (https, ≤500, solo VIRTUAL/MIXTA), escritura al día, lectura en `DiaCampana`; auditoría con el campo cambiado |
| web | `campanas/web/CampanasAdminController.java` | DTO con `enlaceVirtual` (alta y edición) |
| feed | `conversationclient/PublicacionesConversacion.java` (`lugar(...)`) | `enlace_virtual` (nulo si no hay; el hash sin enlace no cambia) |
| recorridos | `recorridos/ValidadorRecorrido.java`, `DatosDeCampana.java` | marcador `enlace` en `MARCADORES`; `hayEnlace` en `DatosDeCampana`; falta «no tiene enlace de la sesión» |

Rutas existentes que se amplían: `POST /api/admin/campanas/alta` (cuerpo `DatosCampana.enlaceVirtual`), `PUT/GET /api/admin/campanas/{id}`.
Cambiar el enlace con inscritos no es 409 (FR-06): `DiasDeCampana` ya prohíbe cambiar fecha u hora, no sede ni enlace; se prueba.

### C4
| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `campanas/dominio/Campana.java` | `playbook` (get; se fija solo desde el sembrador) |
| dominio | `campanas/dominio/TipoDePlaybook.java` (nuevo) | enum de los ocho valores con su nombre del Encargo |
| aplicación | `campanas/aplicacion/CatalogoDePlaybooks.java` (nuevo) | los ocho tipos con `disponible`, `modeloId`, `variables` (derivadas de modalidad, acceso y marcadores del recorrido) |
| aplicación | `campanas/aplicacion/SembradorDePlaybooks.java` (nuevo, `ApplicationRunner`) | crea idempotente el evento «Playbooks de fábrica» **archivado** y dos campañas modelo (`EVENTO_GRATUITO`, `EVENTO_PAGADO`) con `PlantillasRecorrido.de(tipo)` como borrador; no toca nada existente |
| aplicación | `campanas/aplicacion/AltaCampana.java` | si el origen tiene `playbook`: tras crear la campaña llama `RecorridosCampana.copiarBorrador(origen, nueva)`; lo demás igual. Si `disponible=false`: 409 `playbook_sin_contenido` antes de crear. Auditoría con `playbook` solo si hay |
| aplicación | `recorridos/RecorridosCampana.java` | `copiarBorrador(origenId, destinoId, clave)` (nuevo, `crearDesdePlantilla` como modelo): copia `tipo` y `borrador` con revisión 1. `campanas` ya importa `recorridos` (`PublicarCampana`) |
| aplicación | `campanas/aplicacion/PublicarCampana.java` | 409 `campana_de_fabrica` si `playbook != null` |
| web | `campanas/web/PlaybooksController.java` (nuevo) | `GET /api/admin/playbooks` |
| listas y feed | `ConsultasCampanas`, `EventosAdminConsulta`/`api/EventosAdminController`, `PublicacionesConversacion` | defensa doble: el evento archivado ya se excluye; además se filtra `playbook is null` donde se listan campañas, KPIs y publicaciones. **Verificar** en C-05 que `ModulithTest` y los IT de listas lo respetan |

Editar el modelo: la consola abre el editor del modelo con las rutas de siempre (`PUT /api/admin/campanas/{modeloId}/recorrido/borrador`).
**Verificar** que `RecorridosCampana` no rechaza campañas de un evento archivado (hoy no lo comprueba); si algún guard lo hiciera, se exceptúa `playbook != null`.

### R4
| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `recorridos/ValidadorFlujos.java` (nuevo) | FR-22: forma, rangos, profundidad, disparador según tipo, plantillas aprobadas (`PlantillasAprobadas`), `ENVIAR_PASO` existente, etapas, total ≤ 14 días, marcadores cerrados |
| aplicación | `recorridos/ValidadorRecorrido.java` | llama a `ValidadorFlujos` si hay `flujos`; sin ellos no cambia nada |
| aplicación | `recorridos/Huella.java` | la huella canónica omite `flujos` si no hay (o está vacío): AC-03 |
| plantillas | `recorridos/PlantillasRecorrido.java` | sin cambio (los flujos nacen vacíos) |
| cliente | `conversationclient/FlujosDelBot.java` (nuevo; mismo patrón que `NumerosConversacion`) | proxy a `POST /v1/recorridos/{campana}/flujos/{flujo}/simular`, `GET .../ejecuciones`, `POST .../ejecutar` con la credencial del bot; el token nunca sale |
| web | `recorridos/web/FlujosController.java` (nuevo) | rutas de abajo; auditoría de «ejecutar» |

Rutas nuevas (todas bajo `/api/admin`, clave de panel):
- `GET /playbooks`
- `POST /campanas/{campanaId}/recorrido/flujos/{flujoId}/simulacion` → rastro (sin enviar)
- `GET /campanas/{campanaId}/recorrido/flujos/{flujoId}/ejecuciones?pagina=` → filas por paso (teléfono enmascarado)
- `POST /campanas/{campanaId}/recorrido/flujos/{flujoId}/ejecuciones` cuerpo `{recorridoId}` + `Idempotency-Key`: 409 `flujo_apagado` si no está activo y vigente
Rutas que se amplían: `PUT /campanas/{id}/recorrido/borrador` y `POST .../publicaciones` aceptan `flujos`; `POST /campanas/alta` acepta `copiarDe` de un modelo.

## 4. Contratos y feed (T00)

- `contracts/openapi-crm.yaml`: `enlaceVirtual` en `DatosCampana`, `Campana`, `DiaCampana`; `RecorridoDefinicion.flujos` con los esquemas
  `RecorridoFlujo`, `RecorridoPasoFlujo` (unión por `tipo`); rutas de playbooks y de flujos; códigos 409 `playbook_sin_contenido`,
  `campana_de_fabrica`, `flujo_apagado`. **Las descripciones con coma o dos puntos van entre comillas** (regla del 409 de la 037, `7e2aadfd`).
- `contracts/openapi-conversation.yaml`: las tres rutas `/v1/recorridos/{campana}/flujos/...`.
- `contracts/openapi-chatbot-integration.yaml` y `contracts/events.md`: `facts.dias[].lugar.enlace_virtual` en `EVENTO`/`CAMPANA`; `definicion.flujos` en `RECORRIDO`.
- `specs/Draft/012-flujos-por-campana/contracts/recorrido-definicion.schema.json`: bloque `flujos` (opcional) y marcador `enlace`.

Forma de `flujos` (ejemplo; los textos son del equipo, no del código):
```json
{"flujos":[{"id":"gracias","nombre":"Gracias y recordatorio","activo":false,
  "disparador":{"tipo":"INSCRIPCION_CONFIRMADA"},
  "pasos":[{"tipo":"ESPERAR","minutos":15},
           {"tipo":"CONDICION","condicion":"RESPONDIO",
            "si":[{"tipo":"ENVIAR_TEXTO","variantes":["..."]}],
            "no":[{"tipo":"ENVIAR_PLANTILLA","plantilla":"..."}]}]}]}
```
Aplanado para la agenda: `paso` = posición en el orden de la definición contando acciones y condiciones, ramas `si` y luego `no`
(máximo 10). `ESPERAR` no es fila: suma su tiempo al paso siguiente de su camino.

## 5. Bot (Python) · `conversation-service/src/renaser_conversacion/`

| Capa | Archivo | Cambio |
|---|---|---|
| dominio | `dominio/contrato_flujos.py` (nuevo, como `contrato_ex.py`) | `FlujoRecorrido`, `PasoFlujo` (unión discriminada), validadores de FR-22; `Contrato` con `extra=forbid` |
| dominio | `dominio/contratos.py` | `DefinicionRecorrido.flujos: list[FlujoRecorrido] \| None = None` (única línea) |
| dominio | `dominio/recorridos.py` | `MARCADORES` + `enlace`; `datos_de_campana`: `datos["enlace"]` = `lugar.enlace_virtual` del primer día |
| dominio | `dominio/seguimiento_recorrido.py` | **sin cambio de comportamiento**: sus consultas se limitan a `flujo='seguimiento'`, `ON CONFLICT` con `flujo`; `_encolar` se generaliza para recibir el contenido ya armado. Las pruebas de la 036 pasan sin tocarlas |
| dominio | `dominio/flujos_recorrido.py` (nuevo) | `FlujosRecorrido`: `disparar` (inserta filas, idempotente), `una_vez` (resuelve condiciones, envía vencidos reutilizando `_encolar`/`politica.rechazar`/`calendario`), `cancelar` (baja, recorrido cerrado, atención humana), `simular` (pura, reloj acelerado, dos ramas) |
| dominio | `dominio/politica.py`, `dominio/calendario.py` | origen `FLUJO`: finalidad `SERVICIO` (texto) o `CAMPANA` (plantilla) como `SEGUIMIENTO`; `_CLASES["FLUJO"] = COMERCIAL`; pausa de cuenta también para `FLUJO` |
| disparo frase | `dominio/recorridos.py` (`_abrir_o_retomar`) | al **abrir** un recorrido nuevo cuyo código vino de la frase de entrada, `FlujosRecorrido.disparar(FRASE_ENTRADA, ancla=id del mensaje entrante)` en la misma transacción |
| disparo hechos | `workers/recorridos.py` (`_aplicar`) | tras mover el estado a `INSCRIPCION` / `PAGO_CONFIRMADO`, `disparar(..., ancla=uuid5(registro))`; se actualiza el docstring («nada proactivo» pasa a «salvo un flujo encendido») |
| worker | `workers/main.py` | un `FlujosRecorrido.una_vez` por vuelta junto al seguimiento |
| api | `api/recorridos.py` | `POST /v1/recorridos/{campana}/flujos/{flujo}/simular`, `GET .../ejecuciones`, `POST .../ejecutar` (persona del recorrido; `prueba=true`; solo si el flujo está activo en la versión vigente) |
| acciones | `flujos_recorrido.py` | `ENVIAR_TEXTO` (variante estable por persona, `elegir_variante`), `ENVIAR_PLANTILLA`, `ENVIAR_PASO` (mensaje y botones del paso; mueve el recorrido a ese paso), `ENVIAR_BIENVENIDA` (reutiliza el envío de bienvenida de campaña; **si no es reutilizable sin cambios queda anotado y no bloquea la prueba literal**), `MARCAR_ETAPA` (etapa de la entrega 1) |

Reglas por envío, en este orden, bajo bloqueo (las de la 036): baja → cuenta pausada o no activa → atención humana → ventana de 24 h
(texto fuera = `OMITIDO ventana_cerrada`) → calendario (`retry_after`) → tope por hora → permiso de campaña (plantilla). Atraso mayor de 2 h =
`OMITIDO atrasado`. «Respondió» = `EXISTS mensaje ENTRANTE` con `occurred_at > base_en` (y secuencia posterior al ancla si el ancla es un mensaje).

## 6. Consola (Angular) · `crm-ui/src/app/`

| Pieza | Archivo | Cambio |
|---|---|---|
| Enlace | `features/campanas/campana-form.ts` (+ `core/campanas/campanas-api.ts`, modelos `datos-campana.ts`, `campana.ts`) | campo «Enlace de la sesión» visible con modalidad Virtual o Mixta, junto a «lugar»; aviso FR-02 y FR-06 |
| Variables | `features/campanas/variables-campana.ts` (nuevo) | resumen FR-07 (fecha, lugar/enlace, precio, cupos, imágenes, grupo, frase) con «lista/falta» y enlaces a donde se edita |
| Marcador | `core/recorridos/recorridos-api.ts`, `core/api/models/recorrido-paso.ts`, vista previa | `{{enlace}}` en la lista cerrada y en la vista previa |
| Playbooks | `core/playbooks/playbooks-api.ts` (nuevo) | `GET /api/admin/playbooks` |
| Alta | `features/eventos/empezar-desde-playbook.ts` (nuevo componente) + enlace mínimo en `alta-evento.ts` (699 líneas: no crece más de lo imprescindible) | «Empezar desde un playbook»: tarjetas de los disponibles; los demás en una línea «Sin contenido todavía». Elegir uno hace `copiarDe = modeloId`, llena condiciones y pide solo las variables |
| Playbooks (admin) | `features/playbooks/playbooks-page.ts` + ruta `/playbooks` | lista, «Editar» (aviso FR-14) abre el editor del modelo |
| Automatizaciones | `features/campanas/conversacion-bot/automatizaciones.ts` (nuevo; `conversacion-bot.ts` solo suma la pestaña y no pasa de ~850) | lista de flujos, disparador, pasos (espera, condición con dos ramas, acciones), encender/apagar, «Probar» (Simular / Ejecutar), «Ejecuciones» |
| API | `core/recorridos/flujos-api.ts` (nuevo) | simulación, ejecuciones, ejecutar |

Accesibilidad: etiquetas, foco, `role="status"` en mensajes; textos en español de Perú. Ningún texto de playbook ni de marca en el código.

## 7. E2E · escenario `variables-playbooks-flujos`

`conversation-service/tools/probar_integracion_crm.py`: `probar_variables_playbooks_flujos(salida)` y la rama
`if sys.argv[1:] == ["variables-playbooks-flujos"]` (mismo formato `APROBADO/FALLIDO` que `marcas-numeros`). Bases de ensayo 15434/15435,
canal falso, reloj controlado; nunca el número real. Cada caso corre en **evento gratuito y de pago**.

| Caso | Qué prueba |
|---|---|
| V1 | Alta desde el modelo `EVENTO_GRATUITO` solo con variables: nace con borrador del recorrido, sin ruta activa ni envíos; «Faltan» vacío; publicar llega al bot |
| V2 | Ídem `EVENTO_PAGADO` con precio y cobro |
| V3 | Masterclass virtual con enlace A: el recordatorio programado dice A; se cambia a B **sin reprogramar**; el recordatorio dice B y no A (AC-04) |
| V4 | Modelo sin contenido (`MASTERCLASS_VIRTUAL`): 409 `playbook_sin_contenido`, nada creado; el modelo no aparece en listas, KPIs ni feed; publicarlo es 409 |
| V5 | Flujo de prueba creado por la API del panel: `FRASE_ENTRADA` → esperar 15 min → condición; persona A responde (rama «sí»), persona B no (rama «no»); filas `EVALUADO` y `ENVIADO` con motivo |
| V6 | Ventana: texto fuera de 24 h → `OMITIDO ventana_cerrada`; plantilla sale |
| V7 | Calendario: paso a la 1 a. m. se reprograma al horario de contacto; tope por hora respetado |
| V8 | Disparo por hecho: `INSCRIPCION_CONFIRMADA` (gratuito) y `PAGO_CONFIRMADO` (pago); el mismo hecho no dispara dos veces; reinicio del worker no duplica |
| V9 | Bot pausado, baja y atención humana cancelan el flujo |
| V10 | Compatibilidad: campaña sin flujos ni enlace → misma `huella`, mismos parámetros de recordatorio, seguimiento de la 036 igual |
| V11 | «Simular» no escribe filas ni envía; «Ejecutar con una persona» exige flujo activo y deja registro |

Playwright: `e2e/playwright/tests/variables-playbooks-flujos.spec.ts` (alta desde playbook, enlace de la masterclass, flujo de prueba con «Probar»)
y su entrada en `correr-grupos.sh` si agrupa por tema. DeepSeek no interviene (el flujo es determinista; la IA solo entiende en el recorrido).

## 8. Riesgos y respuestas

| Riesgo | Respuesta |
|---|---|
| Un día compartido entre campañas cambia el enlace de la otra | FR-02: aviso con las campañas; mismo criterio que la sede |
| El modelo sembrado se cuela en listas o feed | Evento archivado **y** filtro `playbook is null`; V4 lo prueba |
| Generalizar `seguimiento_envio` rompe la 036 | Cambio sin comportamiento, `flujo='seguimiento'` por defecto, las pruebas de la 036 sin editar son la guarda |
| Bot viejo rechaza `flujos` | Despliegue bot (036) → CRM (V69) → consola; el CRM nuevo con bot viejo no publica `flujos` hasta que el bot lo acepte (se prueba el 422 del bot como error legible) |
| Proactividad no deseada | Flujos apagados por defecto; solo ventana de 24 h o plantilla aprobada; `Q-R4c` |
| Número de V69/036 se ocupa antes | Se renumera al integrar |
| `copiarDe` con bienvenida con archivos | Fuera de alcance; los modelos sembrados no tienen bienvenida |
