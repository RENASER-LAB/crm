# Plan: R24 a R28 · Aprendizaje (spec 043)

Estado: borrador. Implementación solo tras `/harness ready` y la confirmación del controlador. Cada decisión de negocio que falta está en
`spec.md`, «Preguntas para aclarar» (Q-…); aquí se asume la opción **recomendada** y se dice dónde cambiaría si Ricardo o Kelin eligen otra.

Siglas de carpeta (igual que la 042): `bot/` = `conversation-service/src/renaser_conversacion/`, `crm/` =
`src/main/java/com/renaser/crm/renaser_crm/`, `ui/` = `crm-ui/src/app/`, `agente/` = `agent-service/src/event_agent/`.
Convención: `docs/21-convenciones-de-carpetas.md` (CRM por módulo y capa `dominio / aplicacion / infraestructura / web`; bot `dominio / infraestructura /
api / workers`; consola `core/` y `features/<pantalla>/`; ningún archivo nuevo pasa de ~800 líneas).

## 1. Principios de diseño (SOLID y código limpio)

1. **Funciones puras para decidir; adaptadores para ejecutar.** `puntuar`, `repartir`, `avanzo`, `esGanadora`, `validarCambio` y `costoPorVenta` no
   tocan reloj, red ni base: reciben datos y devuelven una decisión. Los workers y repositorios solo la ejecutan.
2. **Un cambio = una razón** (S): calificar, repartir, medir, informar, aplicar, revertir y tablear son piezas distintas.
3. **Abierto a extender, cerrado a modificar** (O): los tipos de cambio del informe son una estrategia por tipo (`AplicadorDeCambio`); agregar uno no
   toca a los demás. Los criterios del scorecard son una tabla de pesos, no un `if`.
4. **Dependencias hacia abstracciones** (D): el informe habla con un puerto (`RedactorDelInforme`) y el tablero con otro (`FuenteDeGasto`); la IA
   y la Marketing API son adaptadores con su falso.
5. **Interfaces pequeñas** (I): `AplicadorDeCambio` tiene `aplicar` y `revertir`; `FuenteDeGasto` tiene una consulta; el coach en el bot recibe un
   `Juez` (el `Protocol` de `rubrica.py:431`) y no un cliente HTTP.
6. **Un solo punto de verdad**: los pesos del scorecard (un archivo), la definición de cada cifra del tablero (una consulta nombrada), el hash de
   variante (el de `elegir_variante`), el orden de las etapas (el de `EtapaOportunidad`).
7. **Lo nuevo nace apagado** y se prueba también apagado (compatibilidad, FR-34, FR-36).
8. **Sin clave de pago, sin número real, sin datos personales al modelo**: se prueban como propiedades (FR-05, FR-35).

### Piezas nuevas y por qué no se mezclan (tabla SOLID)

| Pieza | Capa | Responsabilidad única | Principio | Por qué no va dentro de otra |
|---|---|---|---|---|
| `bot/dominio/scorecard.py` (`PESOS`, `puntuar`) | dominio | Convierte los 10 criterios y los vetos en un total de 100, parcial o completo (FR-02 a FR-04) | S, O | La rúbrica de evals mide escenarios; el scorecard mide conversaciones reales. Los pesos son datos |
| `bot/dominio/rubrica.py` (movida desde `evals/`) | dominio | La rúbrica pura de la 012, **única** para evals y coach | DRY, D | `evals/rubrica.py` no es importable desde el servicio; se mueve y `evals/run.py` la importa del paquete |
| `bot/dominio/conversacion_limpia.py` | dominio | Texto de la conversación sin teléfonos, documentos, correos ni temas delicados, con tope (FR-05) | S | La limpieza ya existe en `pase_resumen`; se **extrae** para que la usen el pase y el coach (sin copiar) |
| `bot/dominio/coach_cierre.py` | dominio | Decide si un ciclo de conversación está cerrado (2 h) y cuál es su clave (FR-01) | S | Es una regla de tiempo pura, con reloj inyectado |
| `bot/infraestructura/scorecards.py` | infraestructura | SQL de `scorecard`: reclamar, guardar, listar, promedios | S | El SQL no entra a la regla |
| `bot/infraestructura/coach_modelo.py` | infraestructura | Cliente HTTP del `agent-service` (`/agent/coach/calificar`) con motivo cerrado ante fallo; falso en proceso | D, L | El modelo falso cumple el mismo contrato (como `agente_modelo.ModeloFalso`) |
| `bot/workers/coach.py` | workers | Una vuelta: busca ciclos cerrados, limpia, califica, guarda. Solo orquesta | S | No decide nada: llama a `coach_cierre`, `rubrica`, `scorecard` |
| `bot/api/scorecards.py` | api | `GET` de puntajes para el panel y el resumen semanal para el CRM | S, I | Una ruta por necesidad; el scope del CRM es distinto del de la consola |
| `bot/dominio/experimento.py` (`repartir`, `clave_de_envio`) | dominio | Qué variante de un paso A/B le toca a una persona y con qué clave se registra | S | Envuelve `elegir_variante` sin reescribirlo; el reparto se prueba como propiedad |
| `bot/workers/experimentos.py` | workers | Entrega recuperable de cada envío A/B al CRM (mismo ciclo que `Atribuciones`) | S, D | El CRM mide; el bot solo informa |
| `crm/experimentos/dominio/Avance.java` (`avanzo`, `esGanadora`) | dominio | «Avanzó de etapa» y «ganadora» (z de dos proporciones, mínimos) (FR-13, FR-14) | S | Puras y con valores límite probados |
| `crm/experimentos/aplicacion/RegistrarEnvio`, `MedirExperimentos` | aplicacion | Guardar el envío con la etapa de ese momento; a las 48 h guardar la etapa y marcar avance | S | Dos casos de uso: uno sincrónico, otro programado |
| `crm/experimentos/infraestructura/ExperimentosJdbc`, `TareaDeMedicionAB` | infraestructura | SQL y tarea programada (ShedLock) | S | Mismo patrón que `TrabajoDeMedicion` (`agentes/infraestructura`) |
| `crm/experimentos/web/ExperimentosController` | web | Panel A/B y entrada de envíos del bot | S | El de integración y el de consola no comparten ruta |
| `crm/coach/dominio/CambioPropuesto`, `ValidadorDeCambios` | dominio | Tipos cerrados y reglas puras del cambio (FR-19, FR-20) | S, O | Extiende el `Validador` de la 032 sin tocarlo |
| `crm/coach/aplicacion/ArmarContextoDelCoach` | aplicacion | Junta cifras, scorecards, A/B y objeciones **sin datos personales** (FR-18) | S | Reutiliza `ArmarContexto` de agentes; solo agrega fuentes |
| `crm/coach/aplicacion/GenerarInforme`, `ProgramarInformes` | aplicacion | Pide el informe de la semana (idempotente) y lo guarda | S | Igual que `GenerarReporte` y `ProgramarReportesDeMarca`, con su cron |
| `crm/coach/aplicacion/AplicarCambio`, `RevertirCambio` + `AplicadorDeCambio` (3 estrategias) | aplicacion | Aprobar aplica y revertir deshace, por tipo (FR-21, FR-25) | O, L, I | Una estrategia por tipo; ninguna conoce a las otras |
| `crm/coach/infraestructura/CoachJdbc`, `RedactorDelInformeHttp` | infraestructura | SQL y cliente de `POST /agent/coach/informe` | D | Con falso en `dev`, como `AnalistaDeProyecto` |
| `crm/coach/web/CoachController` | web | Informes, cambios, aprobar, descartar, revertir, regenerar | S | Un dueño |
| `crm/agente/aplicacion/GestionDocumentos` (**ampliar**) y `DocumentosJdbc` | aplicacion | Historial de versiones del documento (FR-24) | O | Lo que existe sigue igual; se agrega una tabla de versiones |
| `crm/tablero/dominio/Cifras`, `CostoPorVenta` | dominio | Las 9 cifras y el costo (FR-28 a FR-30) | S | Definiciones en un solo lugar |
| `crm/tablero/aplicacion/ConsultarTablero`, `CargarGasto` | aplicacion | Leer el tablero; guardar gasto manual | S | Lectura y escritura separadas |
| `crm/tablero/infraestructura/TableroJdbc`, `GastoJdbc`, `GastoMetaGraph` (+ `GastoMetaFalso`) | infraestructura | SQL del tablero; lectura de la Marketing API **apagada** | D | Tolera fallos con motivo cerrado como `PortafolioMetaGraph` |
| `crm/tablero/web/TableroController` | web | `GET /api/admin/tablero`, gasto | S | Módulo propio, dueño del dato |
| `agente/agents/coach/` (`calificar`, `informe`) | agent-service | Dos grafos: calificar una conversación (10 criterios) y redactar el informe | S | El analista de la 028 y el chat de la 041 no cambian |
| `ui/features/coach/*`, `ui/features/tablero/*`, `ui/features/experimentos/*` | consola | Pantallas, una por tarea de la persona | S | Se incrustan con una línea; no crecen `atencion.ts` ni `agente-marca.ts` |

## 2. Migraciones exactas (verificar antes del PR)

Bot: `origin/main` llega a `034_alta_desde_el_portal_ex.sql`; esta rama (Sprints 1 a 3) a `039_cierre.sql` → **`040_coach.sql`**.
CRM: V72 es de la 041 y V73 de la 042 → **`V74__coach_aprendizaje.sql`**.
Repetir `git fetch -q origin && git ls-tree --name-only origin/main conversation-service/migrations/ src/main/resources/db/migration/` al abrir el PR
(hoy `origin/main` solo llega a V65, así que el número se confirma al integrar las ramas 037 a 042).

### Bot · `conversation-service/migrations/040_coach.sql` (solo aditiva)

```sql
-- Coach y A/B (spec 043, R24 y R25). Solo agrega: sin filas, el bot se comporta como antes. Nace apagado (CONVERSATION_COACH_MODO).
-- R24 · la calificación de cada ciclo cerrado de una conversación (FR-01 a FR-04, FR-07)
CREATE TABLE scorecard (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 hasta_secuencia bigint NOT NULL,                                -- el ciclo: última secuencia vista al calificar
 estado text NOT NULL CHECK (estado IN ('RECLAMADA','CALIFICADA','OMITIDA')),
 motivo text,                                                    -- por qué OMITIDA: apagado, tema_delicado, sin_respuesta…
 puntaje_total smallint CHECK (puntaje_total BETWEEN 0 AND 100),
 puntaje_por_criterio jsonb NOT NULL DEFAULT '{}'::jsonb,        -- {"intencion":8,"veracidad":null,…}  (null = no evaluado)
 evaluados smallint NOT NULL DEFAULT 0 CHECK (evaluados BETWEEN 0 AND 10),
 vetos jsonb NOT NULL DEFAULT '[]'::jsonb,
 momento_clave text CHECK (momento_clave IS NULL OR char_length(momento_clave) <= 300),
 mejoras jsonb NOT NULL DEFAULT '[]'::jsonb,                     -- de 0 a 3 frases
 version_rubrica text NOT NULL,
 proveedor text CHECK (proveedor IS NULL OR proveedor IN ('SUSCRIPCION','CLAVE_API','FALSO','REGLAS')),
 ganadora boolean NOT NULL DEFAULT false,                        -- >= 90 y sin veto: se PROPONE al informe (nunca entra sola)
 created_at timestamptz NOT NULL DEFAULT now(), calificada_en timestamptz,
 FOREIGN KEY (conversacion_id, cuenta_id, ambito) REFERENCES conversacion (id, cuenta_id, ambito),
 UNIQUE (conversacion_id, hasta_secuencia));
CREATE INDEX scorecard_cuenta_hora_idx ON scorecard (cuenta_id, calificada_en);
CREATE INDEX scorecard_estado_idx ON scorecard (estado, created_at);

-- R25 · cada envío de un paso A/B: qué variante salió, a quién y cuándo; se entrega al CRM con reintento (FR-12)
CREATE TABLE experimento_envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, conversacion_id uuid_v7 NOT NULL,
 experimento text NOT NULL,                                      -- clave: sha256(campaña|flujo|paso|textos)[:16]
 variante smallint NOT NULL CHECK (variante IN (0, 1)),
 interlocutor text NOT NULL,                                     -- teléfono E.164 (no sale en el panel)
 envio_id uuid_v7,                                               -- el envío de la cola que lo llevó
 enviado_en timestamptz NOT NULL,
 entregado_en timestamptz,                                       -- cuando el CRM lo aceptó
 UNIQUE (ambito, experimento, interlocutor));                    -- una persona, una variante por experimento
CREATE INDEX experimento_envio_pendiente_idx ON experimento_envio (entregado_en) WHERE entregado_en IS NULL;
```

### CRM · `src/main/resources/db/migration/V74__coach_aprendizaje.sql` (H2 y Postgres: sin índices parciales ni jsonb)

```sql
-- Aprendizaje (spec 043, R25 a R28). Solo agrega: sin filas ni interruptores, el CRM se comporta como antes.
-- Interruptores por marca (todo apagado, FR-06, FR-22, FR-34)
CREATE TABLE coach_marca (
  marca_id uuid PRIMARY KEY REFERENCES marca (id),
  califica boolean NOT NULL DEFAULT false, informe boolean NOT NULL DEFAULT false,
  actualizada_en timestamp with time zone NOT NULL, actualizada_por text);

-- R25 · el experimento y la medición de cada envío (FR-10 a FR-15)
CREATE TABLE experimento (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id), campana_id uuid REFERENCES campana (id),
  clave text NOT NULL,                                          -- la que manda el bot
  flujo text NOT NULL, paso text NOT NULL,
  variante_a text NOT NULL, variante_b text NOT NULL,           -- textos, para el panel
  estado text NOT NULL CHECK (estado IN ('EN_CURSO','GANADORA','SIN_DIFERENCIA','ARCHIVADO')),
  ganadora smallint CHECK (ganadora IN (0, 1)),
  creado_en timestamp with time zone NOT NULL, cerrado_en timestamp with time zone,
  CONSTRAINT uq_experimento_clave UNIQUE (clave));
CREATE TABLE experimento_envio (
  id uuid PRIMARY KEY, experimento_id uuid NOT NULL REFERENCES experimento (id),
  telefono_normalizado text NOT NULL, variante smallint NOT NULL CHECK (variante IN (0, 1)),
  enviado_en timestamp with time zone NOT NULL,
  etapa_al_enviar text NOT NULL, etapa_a_48h text, avanzo boolean,    -- NULL = todavía no pasaron 48 h
  medido_en timestamp with time zone,
  CONSTRAINT uq_experimento_envio UNIQUE (experimento_id, telefono_normalizado));
CREATE INDEX ix_experimento_envio_pendiente ON experimento_envio (medido_en, enviado_en);

-- R26 · el informe semanal y sus 3 cambios exactos (FR-17 a FR-21, FR-25)
CREATE TABLE coach_informe (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  desde date NOT NULL, hasta date NOT NULL CHECK (hasta >= desde),
  estado text NOT NULL CHECK (estado IN ('PENDIENTE','EN_CURSO','LISTO','SIN_MODELO','FALLIDO','PAUSADO_POR_TOPE')),
  motivo text,                                                  -- por qué no salió con cambios, dicho para personas
  contexto text NOT NULL, huella varchar(64) NOT NULL,          -- las cifras que armó el CRM (JSON) y su SHA-256
  resumen text, proveedor text, modelo text, tokens_entrada integer, tokens_salida integer,
  costo_usd numeric(12, 6) NOT NULL DEFAULT 0,
  creado_en timestamp with time zone NOT NULL, actualizado_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_coach_informe UNIQUE (marca_id, desde, huella));
CREATE TABLE coach_cambio (
  id uuid PRIMARY KEY, informe_id uuid NOT NULL REFERENCES coach_informe (id),
  orden smallint NOT NULL CHECK (orden BETWEEN 1 AND 3),
  tipo text NOT NULL,                                           -- sin CHECK a propósito (regla de la 032): un tipo inventado queda BLOQUEADO
  objetivo text,                                                -- documento o experimento al que apunta
  titulo text NOT NULL CHECK (char_length(titulo) <= 120),
  antes text, despues text NOT NULL,                            -- texto exacto
  dato_cifra text, dato_valor numeric(18, 4), resultado_esperado text NOT NULL,
  validacion text NOT NULL CHECK (validacion IN ('AUTOMATICO','REVISION','BLOQUEADO')), regla text NOT NULL, detalle text,
  estado text NOT NULL CHECK (estado IN ('PENDIENTE','APLICADO','DESCARTADO','REVERTIDO')),
  version_base integer,                                         -- la versión vigente cuando se generó (control de concurrencia)
  version_creada integer, version_previa integer,               -- lo que nació al aprobar y a lo que se vuelve al revertir
  decidido_por text, decidido_en timestamp with time zone, revertido_por text, revertido_en timestamp with time zone,
  CONSTRAINT uq_coach_cambio UNIQUE (informe_id, orden));

-- R27 · historial de los documentos del segundo cerebro (FR-24)
CREATE TABLE conocimiento_doc_version (
  id uuid PRIMARY KEY, doc_id uuid NOT NULL REFERENCES conocimiento_doc (id),
  version integer NOT NULL CHECK (version >= 1),
  titulo text NOT NULL, texto text NOT NULL, palabras text ARRAY NOT NULL, siempre boolean NOT NULL, activo boolean NOT NULL,
  restaurada_de integer, creada_por text NOT NULL, creada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_conocimiento_doc_version UNIQUE (doc_id, version));

-- R28 · el gasto de anuncios (FR-30, FR-31). La clave natural impide contar dos veces el mismo día.
CREATE TABLE anuncio_gasto (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  campana_id uuid NOT NULL REFERENCES campana (id), variante_id uuid REFERENCES campana_variante (id),
  cuenta_anuncios_id uuid REFERENCES cuenta_anuncios (id),
  dia date NOT NULL, monto numeric(12, 2) NOT NULL CHECK (monto >= 0), moneda char(3) NOT NULL DEFAULT 'PEN',
  origen text NOT NULL CHECK (origen IN ('MANUAL','META')),
  cargado_por text, cargado_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_anuncio_gasto UNIQUE (campana_id, variante_id, dia, origen));
```

Aplican limpias sobre 038/V73. El backfill es nulo: no se tocan filas. `scripts/verificar.sh` valida H2 y Postgres.
Si Q-A6 elige la opción 2 (tipo `GANADORA`), V74 agrega además el valor al `CHECK` de `conocimiento_doc.tipo` (hoy `V72:16`).

## 3. Lo que se reutiliza (con archivo:línea) y cómo se amplía

| Qué | Dónde | Cómo se usa o amplía |
|---|---|---|
| Rúbrica de 10 criterios y 4 vetos | `conversation-service/evals/rubrica.py:25-44,330-340,431-494` | Se **mueve** a `bot/dominio/rubrica.py`; `evals/run.py` y `tests/unit/test_rubrica.py` la importan de ahí. La prueba existente sigue verde (es la que protege el movimiento) |
| Limpieza del texto para el resumen | `bot/dominio/pase_resumen.py:16-49` | Se extrae `conversacion_limpia.py`; `pase_resumen` la importa. Sin copiar |
| Ciclo de worker con reloj inyectado | `bot/workers/alertas.py:1-60`, `bot/workers/main.py:100-165` | El coach es otro worker con el mismo molde (`una_vez`, reloj, modo apagado) y una línea en `main.py` |
| Modelo del agente por HTTP y su falso | `bot/infraestructura/agente_modelo.py:22-82` | Mismo contrato de motivos cerrados para `coach_modelo.py` |
| Elección estable de variante | `bot/dominio/seguimiento_recorrido.py:59-62`, usos `:322` y `flujos_recorrido.py:439` | `repartir` la envuelve: devuelve **índice y texto** y se prueba como 50/50. No hay otro hash |
| Variantes en el contrato del flujo | `bot/dominio/contrato_flujos.py:59-66`, `crm/recorridos/ValidadorFlujos.java:27,182-190` | Un campo opcional `ab` en el paso de texto: si es `true`, **exactamente 2** variantes; sin él, nada cambia |
| Entrega recuperable de hechos al CRM | `bot/workers/atribuciones.py`, `IntegracionConversacionController.java:96` | `Experimentos` y `POST /api/integration/experimentos/envios` con el mismo ciclo, `Idempotency-Key` y scope |
| Etapas y su derivación | `crm/api/EtapaOportunidad.java:13-31,60-100`, uso en `crm/api/IndiceContactos.java:236` | Se agrega el puerto `shared/ports/EtapaDeLaPersona` con un adaptador que llama a `derivar` (extraído de `IndiceContactos`, sin duplicar); `avanzo` compara el orden del `enum` |
| Medición programada con ShedLock | `crm/agentes/infraestructura/TrabajoDeMedicion.java:28`, `TareaLecturaMeta.java:26` | `TareaDeMedicionAB` y `TareaGastoMeta` con el mismo molde (cron configurable, `-` apaga) |
| Ciclo del informe (tarea, contexto, validación, decisión) | `crm/agentes/aplicacion/GenerarReporte`, `ArmarContexto`, `ProcesarTareas`, `ValidadorDePropuestas`, `V56`, `V61` | El informe del coach **reutiliza** `ArmarContexto` (se le agregan fuentes) y el `Validador`; tiene sus tablas porque el cambio es «antes/después» y no una tarea del equipo |
| Cron semanal con zona de Lima | `crm/agentes/infraestructura/TrabajoSemanalDeMarcas.java:20-37` | `TrabajoDeInformeDelCoach`: `0 0 7 * * MON`, propiedad `renaser.coach.cron-informe`, zona `renaser.zona-horaria` |
| Puerto de la IA | `crm/shared/ports/AnalistaDeProyecto.java` + adaptador en `agentclient/` | `RedactorDelInforme` con la misma forma (`disponible`, `proveedor`, `motivo`) y su falso en `dev` |
| Versiones de instrucciones y restaurar | `crm/agente/aplicacion/GestionAgente.java:44-91`, `AgenteController.java:51-61` | `AplicadorDeInstrucciones` llama a `guardar` y `restaurar`; **no se escribe otro versionado** |
| Documentos del segundo cerebro | `crm/agente/aplicacion/GestionDocumentos.java`, `DocumentosController.java:64-96`, `V72:14-24` | Se agrega `conocimiento_doc_version`; cada guardado conserva el anterior; `restaurarDocumento(doc, n)` |
| Botón «Volver a esta versión» y su confirmación | `ui/features/marcas/agente-marca.ts:71-90,199` | Mismo patrón y mismas clases para «Revertir este cambio» |
| Tablero: embudo de campaña y variante | `crm/campanas/aplicacion/EmbudoCampanas.java:35-45`, `CampanasAdminController.java:224` | `TableroJdbc` reutiliza sus consultas de registros, confirmados y asistentes (se **extraen** a una consulta compartida, no se copian) |
| KPIs, atribución por cuenta | `crm/attendee/web/KpisService.java`, `crm/marcas/aplicacion/AtribucionPorMarca.java:22-80` | Se leen sus definiciones para que «leads» y «respuesta» coincidan con las del KPI |
| Temperatura, citas, pagos, clientes | `lead_calificacion` (`V72:25`), `cita` (`V70:75`), `orden_pago` (`V45:25`), `ClienteAlPagar.java` | Fuentes de calientes, citas, VIP y ventas |
| Cuentas de anuncios y su permiso | `V58__marcas.sql:29-43`, `PortafolioMetaGraph.java:55-57` | `GastoMetaGraph` usa el mismo cliente y permisos (`ads_read`), apagado |
| Proveedor del modelo con respaldo apagado | `agente/proveedores/seleccion.py:101-114`, `settings.py:55-57,91` | Los dos grafos nuevos usan `crear_proveedor_chat`; **sin tocar** las dos banderas |
| Evaluación del agente | `conversation-service/evals/run.py`, `agente-casos.jsonl` (R18) | Los casos del scorecard se miden con ese runner antes de encender el modo `real` |

## 4. Bot (`bot/`)

### 4.1 Coach y scorecard (R24)
- `workers/coach.py` (cada minuto, con `CONVERSATION_COACH_MODO`): `apagado` no hace nada; `falso` usa el juez falso; `real` llama a `coach_modelo`.
  Reclama un ciclo con `INSERT … ON CONFLICT DO NOTHING` sobre `UNIQUE (conversacion_id, hasta_secuencia)`: dos workers no calificarán lo mismo.
- Orden por ciclo: `coach_cierre.cerrado(...)` → `conversacion_limpia` → si hay tema delicado, solo reglas → `rubrica.evaluar_vetos` y los criterios por
  reglas → si el modo es `real`, el juez de los 8 de juicio → `scorecard.puntuar` → guardar. Si el modelo no está disponible, `proveedor='REGLAS'` y `evaluados<10`.
- `scorecard.puntuar(criterios, vetos)`: `PESOS = {criterio: 10}` (Q-A1); total = suma normalizada sobre lo evaluado; con veto, tope 59 (Q-A5); `ganadora = total ≥ 90 and not vetos`.
- Prioridad de conversaciones: solo las con respuesta de bot o agente y del número con el coach encendido (Q-A4); las del equipo (`conversacion.equipo`, 042)
  y las de postulantes se omiten.
- Presupuesto: cada llamada al juez pasa por `Presupuestos` (existente); al tope, `OMITIDA('tope_diario')` y se reintenta al día siguiente.

### 4.2 A/B (R25)
- `dominio/experimento.py`: `clave_experimento(campana, flujo, paso, textos)`, `repartir(semilla, textos) -> (indice, texto)` (envuelve `elegir_variante`).
- En el envío del paso (`flujos_recorrido.py:439`, `seguimiento_recorrido.py:322`): si el paso tiene `ab`, se usa `repartir` y en la **misma transacción**
  que el envío se inserta `experimento_envio` (clave natural única). Sin `ab`, el camino actual **no cambia**.
- `workers/experimentos.py`: entrega cada fila sin `entregado_en` al CRM; un rechazo terminal no se reintenta; repetir es inocuo (clave de idempotencia).

## 5. CRM (`crm/`)

### 5.1 Rutas (T00)

| Ruta | Quién | Para qué |
|---|---|---|
| `POST /api/integration/experimentos/envios` | bot (scope `crm:capture`) | Registra el envío con su variante; el CRM guarda la etapa de ese momento |
| `GET /api/admin/experimentos` y `/{id}` | consola (permiso KPIs) | Envíos, medidos, avanzaron y tasa por variante; veredicto |
| `GET /api/admin/coach/informes`, `/{id}` | consola | Lista y detalle del informe con sus 3 cambios |
| `POST /api/admin/coach/informes/{id}/regenerar` | consola (administrar) | Pide otro informe de esa semana |
| `POST /api/admin/coach/cambios/{id}/aprobar` | consola (administrar) | Aplica y crea la versión; `409` si la versión base cambió |
| `POST /api/admin/coach/cambios/{id}/descartar`, `/revertir` | consola (administrar) | Descarta o vuelve a la versión previa; repetir no hace nada |
| `GET\|PUT /api/admin/marcas/{id}/coach` | consola (administrar) | Interruptores `califica` e `informe` |
| `GET /api/admin/tablero?marcaId&desde&hasta` | consola (KPIs) | Fila por campaña y por anuncio con las 9 cifras |
| `GET\|PUT /api/admin/tablero/gasto` | consola (administrar) | Carga manual de gasto por campaña o anuncio y día |
| `GET /v1/scorecards`, `/v1/conversaciones/{id}/scorecard`, `/v1/coach/resumen-semana` | consola y CRM → bot | Puntajes (consola) y agregados sin datos personales (CRM, scope `crm:coach`) |
| (sin rutas nuevas) `POST /api/admin/marcas/{id}/agente/versiones/{n}/restaurar` | consola | Ya existe (041); el revertir del cambio la usa por dentro |

### 5.2 Ciclo del informe (R26 y R27)
1. `TrabajoDeInformeDelCoach` (lunes 7:00 Lima, ShedLock) → `ProgramarInformes` deja una tarea por marca con `coach_marca.informe=true` y `renaser.coach.habilitado=true`. No llama a la IA.
2. `ProcesarInformes` arma el contexto (`ArmarContextoDelCoach`: embudo, tablero, objeciones y motivos de pase, scorecards del bot por el puerto, A/B, resultado de cambios previos),
   calcula la huella y, **si no cambió** desde el último informe de esa semana, no llama al modelo. Pide `POST /agent/coach/informe`.
3. Cada cambio devuelto pasa por `ValidadorDeCambios` (pura). Se guardan los 3 con su `version_base` (la vigente al generar).
4. Aprobar: `AplicarCambio` elige el `AplicadorDeCambio` por tipo → `AplicadorDeInstrucciones` (`GestionAgente.guardar` con `version_base`), `AplicadorDeDocumento`
   (historial de FR-24) o `AplicadorDeGanadora` (deja una sola redacción). Guarda `version_creada` y `version_previa`.
5. Revertir: el aplicador deshace al estado `version_previa` (una versión nueva copia, sin borrar). Segunda vez: `OperacionNoPermitidaException`, sin efecto.
6. El informe **no usa** la clave de pago: si el `agent-service` dice `disponible=false` sale `SIN_MODELO` con las cifras y sin cambios.

### 5.3 Tablero (R28)
Una consulta nombrada por cifra en `TableroJdbc` (todas sobre el rango y por teléfono distinto):

| Cifra | Definición asumida (Q-D1 a Q-D3) | Fuente |
|---|---|---|
| leads | personas con atribución a la campaña o anuncio (landing) más las que escribieron con `(c:…)` | `campana_atribucion`, entradas del bot de `EmbudoCampanas` |
| respuesta | leads con al menos un mensaje entrante, y % sobre leads | mensajes de la conversación (como `KpisService`) |
| calientes | temperatura `CALIENTE` más reciente | `lead_calificacion` y `interesado` |
| VIP | orden de entrada de pago `PAGADA` | `orden_pago` |
| confirmados | etapa `CONFIRMADO` o posterior | `EtapaOportunidad` |
| asistentes | con escaneo en puerta | `EmbudoCampanas.asistieron` |
| citas | cita agendada o realizada | `cita` |
| ventas | etapa `CLIENTE` (con ingresos de órdenes pagadas al lado) | `cliente_marca`, `orden_pago` |
| costo por venta | `Σ gasto ÷ ventas`; «sin gasto» o «sin ventas» si falta alguno | `anuncio_gasto` |

Si Q-D4 elige el anuncio de Meta (opción 2 o 3), T00 amplía además `parser_meta.py:184-186` para guardar `source_id` y el contrato de atribución; no es necesario con la recomendada.

## 6. Plantillas Meta
Con la recomendación Q-C3.1 **no hay plantillas nuevas**. Si se elige avisar por WhatsApp (Q-C3.2), una plantilla `informe_semanal_coach` (UTILITY, `es`) sigue las reglas
de `meta/plantillas/README.md`, y mientras no esté aprobada el aviso queda `OMITIDO(plantilla_no_aprobada)` (como la 042).

## 7. Consola (`ui/`)

| Archivo | Qué hace | Por qué ahí |
|---|---|---|
| `core/coach/coach-api.ts`, `core/tablero/tablero-api.ts`, `core/experimentos/experimentos-api.ts`, `core/conversaciones/scorecard-api.ts` | Clientes HTTP y modelos | Los componentes no hablan HTTP |
| `features/conversations/scorecard-chip.ts` | Chip de puntaje en la lista y detalle con criterios, momento clave y mejoras | Se incrusta con una línea; no crece `atencion.ts` |
| `features/experimentos/experimentos-page.ts` | Envíos, medidos, avanzaron y tasa por variante; «faltan N envíos»; ganadora | Pantalla propia, ruta `/experimentos` |
| `features/coach/informes-page.ts`, `cambio-card.ts` | Lista de informes; 3 cambios con antes/después, cifra, **Aprobar**, **Descartar**, **Revertir este cambio** | Ruta `/coach`; misma confirmación de 041 |
| `features/marcas/coach-marca.ts` | Interruptores `califica` e `informe` con el aviso «usa el modelo solo si Ricardo lo enciende» | Pestaña, como `agente-marca.ts` |
| `features/tablero/tablero-page.ts` | Filas por campaña y por anuncio con las 9 cifras, rango de fechas, definición de cada cifra y gasto manual | Ruta `/tablero`; menú «Resultados» (`navegacion.ts:84`) |
| `app.routes.ts`, `navegacion.ts` | Tres rutas nuevas y su entrada de menú | Cambio de una línea cada uno |

## 8. `agent-service` (`agente/`)
- `agents/coach/` con dos grafos registrados en `registry.py`: `calificar` (devuelve los 8 criterios de juicio, el momento clave y las mejoras, con salida validada) y
  `informe` (devuelve hasta 3 cambios con antes, después y la cifra). Ambos con `crear_proveedor_chat`: **suscripción primero, respaldo de clave apagado** (`settings.py:91`).
- Rutas `POST /agent/coach/calificar` y `POST /agent/coach/informe` (token de agente como `/agent/conversacion/responder`, `routes.py:221`); ante cualquier fallo responde
  `200` con `disponible=false` y un motivo cerrado. Sin texto de mensajes en los registros.
- Proveedor `falso` determinista para las pruebas (puntajes y cambios fijos), como `falso_chat.py`.
- Pruebas: contrato del esquema, salida inválida → `disponible=false`, y **que con `AGENTE_CHAT_RESPALDO_CLAVE=false` nunca se llame al proveedor de clave**.

## 9. E2E · escenario `coach` (`conversation-service/tools/probar_integracion_crm.py`)

Se agrega `if sys.argv[1:] == ["coach"]:` junto a los de `agente-ia` y `cierre` (`probar_integracion_crm.py:11792,11805`), con CRM en perfil `dev`, bot real, canal falso,
agente falso, bases 15434/15435. Corre en **evento gratuito y de pago**. Casos (cada uno con su prueba escrita antes):

1. **R24** Tras una conversación con el agente (guion corto) y avanzar el reloj 2 h: aparece **una** `scorecard` con total, criterios, momento clave y mejoras; correr el worker otra vez no crea otra; con un veto sembrado (precio inventado) el total ≤ 59 y `ganadora=false`; con el coach apagado no hay fila ni llamada al modelo.
2. **R25** Un paso A/B con 2 variantes enviado a 200 personas sembradas (100 por variante ±): el reparto queda entre 48 % y 52 %; el CRM recibe 200 envíos (idempotentes); a 48 h simuladas, avanzan las personas sembradas como «Inscrito»; el panel muestra envíos y avance por variante y la **ganadora** solo con ≥ 100 por variante y diferencia clara; con 99 dice «faltan 1».
3. **R26** Con el reloj en lunes 7:00 (Lima) el informe aparece con **exactamente 3 cambios**; sin sesión de modelo sale `SIN_MODELO` con cifras y **ninguna llamada al proveedor de clave**; **aprobar** el cambio de instrucciones crea la versión N+1 y el feed del bot trae la nueva huella; un cambio con la versión base vencida da 409.
4. **R27** Revertir el cambio crea la versión N+2 copia de la previa; el feed trae la **huella anterior** y la respuesta del modelo falso con esas instrucciones es **idéntica** a la de antes del cambio; revertir otra vez no cambia nada; revertir un documento restaura su texto.
5. **R28** Campaña sembrada con 20 leads (casos conocidos: 14 respondieron, 6 calientes, 3 VIP, 5 confirmados, 4 asistieron, 2 citas, 2 ventas) y gasto de S/ 400: el tablero devuelve **exactamente** esos números y costo por venta S/ 200,00; por anuncio, las filas suman el total de la campaña (con una persona atribuida a dos anuncios contando una vez en el total); en gratuito, VIP y ventas = 0 y «sin ventas».
6. **Compatibilidad** Con todo apagado: ninguna fila nueva, ninguna llamada al modelo y los escenarios `agente-ia` y `cierre` siguen en `APROBADO`.

Salida: el informe JSON de siempre en `$E2E_SALIDA`, con una fila por caso. DeepSeek no interviene (modelo falso); la prueba con el modelo real es manual, `--real --confirmo-costo`, solo si Ricardo lo pide.

### Prueba de pantalla (obligatoria por I-002) · `e2e/playwright/tests/coach.spec.ts`
Escrita **antes** que las pantallas y roja hasta que existan; entrada nueva en `e2e/playwright/correr-grupos.sh`; verificada con
`.arnes/chequear-playwright.sh specs/Draft/043-coach <registro>` en OK. Pila `pila-grupos.py` (perfil dev, canal falso, agente falso, coach en `falso`). Pasos:
1. `/marcas/<id>` → pestaña «Coach»: ver los dos interruptores **apagados** y el aviso; encenderlos y guardar.
2. `/conversaciones`: sembrar una conversación cerrada (reloj +2 h); ver el **chip con el puntaje** y, al abrir, los criterios, el momento clave y las mejoras. Una sin cerrar dice «sin calificar».
3. `/experimentos`: ver el experimento con sus envíos, medidos, avanzaron y tasa por variante; con 99 envíos, «faltan 1»; con 100 y diferencia clara, la **ganadora**.
4. `/coach`: ver el informe del lunes con **3 cambios**, su antes/después y la cifra; **Aprobar** el de instrucciones → ver «Aplicado» y la versión nueva en `/marcas/<id>` → «Agente».
5. **Revertir este cambio** → confirmar → el cambio pasa a «Revertido» y `/marcas/<id>` muestra la versión vigente como copia de la anterior (`copia de la N`).
6. `/tablero`: la campaña sembrada con sus 9 cifras **iguales al conteo manual** del paso, el anuncio desplegado, el costo por venta y «sin gasto» en otra fila; cargar un gasto y ver el costo.
7. Móvil 375 px: sin scroll horizontal en `/tablero` ni `/coach`.
Capturas en `E2E_CAPTURAS`. Gratuito y de pago, cada uno con su campaña sembrada.

## 10. Contratos (T00, un solo commit antes de los carriles)
`contracts/openapi-conversation.yaml`: `GET /v1/scorecards`, `/v1/conversaciones/{id}/scorecard`, `/v1/coach/resumen-semana`.
`contracts/openapi-crm.yaml`: rutas de §5.1. `contracts/openapi-chatbot-integration.yaml`: `POST /experimentos/envios`, el campo `ab` del paso de texto y el scope `crm:coach`.
`contracts/openapi-agent.yaml`: `POST /agent/coach/calificar` y `/agent/coach/informe`. `contracts/events.md`: sin cambios.
Reglas de siempre: descripciones con coma o dos puntos entre comillas; una publicación sin `ab` ni coach sigue válida (el lector la tolera: se verifica).

## 11. Riesgos técnicos y respuestas

| Riesgo | Respuesta |
|---|---|
| Mover `rubrica.py` rompe los evals | Primero la prueba de que `evals/run.py` importa del paquete; `test_rubrica.py` verde antes y después |
| Dos workers califican la misma conversación | `UNIQUE (conversacion_id, hasta_secuencia)` y reclamo por `ON CONFLICT` |
| Entrega duplicada de un envío A/B | `UNIQUE (ambito, experimento, interlocutor)` en el bot, `UNIQUE (experimento_id, telefono)` en el CRM, `Idempotency-Key` |
| La etapa al enviar se calcula tarde | El CRM la calcula al **recibir** el hecho (el bot lo entrega al enviar); se mide y se documenta el retraso máximo |
| Aprobar aplica sobre una versión distinta | `version_base` y el control de `GestionAgente.crear`; 409 sin efecto |
| Revertir deja al agente sin instrucciones | Revertir **restaura** una versión previa existente; nunca borra; si no hay previa, el botón no aparece |
| El tablero cuenta distinto que el KPI | Las dos usan las mismas consultas extraídas; hay una prueba que compara ambas en el mismo rango |
| El reloj del lunes 7:00 con ShedLock en dos instancias | Un solo disparo por `lockAtMostFor`; la tarea es idempotente por marca, semana y huella |
| Gasto cargado a mano y de la API se pisan | Clave `(campaña, anuncio, día, origen)`: se suman por origen y el panel muestra el de mayor prioridad según una regla escrita (manual manda) |
| El orden de despliegue | bot (040) → CRM (V74) → agent-service → consola; todo apagado hasta que Ricardo encienda |

## 12. Método de trabajo (skill `ub-mode`)

Primero que funcione, luego que quede bien, y se abre PR (no se empuja a main: fusiona Ricardo).

1. **Primero que funcione, con TDD.** Cada tarea de `tasks.md` empieza por **la prueba que falla** (se ve fallar por la razón esperada) y recién después el cambio
   mínimo que la pasa. Si una prueba honesta no es práctica (por ejemplo, la Marketing API real), se dice y no se escribe una mala.
2. **Forma de los datos antes de la lógica.** Las migraciones 040 y V74 y los esquemas de T00 van primero; el estado ilegal se hace imposible con la estructura:
   `UNIQUE (conversacion_id, hasta_secuencia)`, `UNIQUE (experimento_id, telefono)`, `UNIQUE (informe_id, orden)`, `CHECK` de puntaje 0-100, de variante 0/1 y de estados.
3. **Funciones puras para las decisiones.** `puntuar`, `repartir`, `avanzo`, `esGanadora`, `validarCambio`, `costoPorVenta` y `cerrado` reciben datos y devuelven decisiones.
4. **Validar donde entra.** Teléfonos (E.164), tipos de cambio (lista cerrada), rangos de fecha, monto y moneda del gasto, y el `Idempotency-Key` se parsean **una vez**.
5. **Idempotencia.** Calificar, registrar un envío, medir, generar el informe, aprobar, revertir y cargar gasto se pueden repetir y terminan en el mismo estado.
6. **Causa raíz y sin duplicar.** Se mueve la rúbrica (no se copia), se extrae la limpieza del pase y las consultas del embudo, y se amplía `ArmarContexto`.
7. **Compuertas de calidad al cerrar cada carril.** CRAP < 10 por función (se parte o se prueba), duplicación ≥ 0,8 eliminada (dryer), mutaciones: cubrir lo no cubierto,
   matar sobrevivientes y borrar código muerto (mutator), **si están instaladas**; si no, se anota en el registro. Las pruebas llaman al código como lo haría su usuario.
8. **Registro.** Cada tarea deja en su commit el porqué, el qué y cómo se probó; el log de acciones se entrega al cerrar. Todo texto en español de Perú; commits sin atribución.
