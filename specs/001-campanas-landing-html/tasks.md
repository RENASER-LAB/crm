---
description: "Tareas de Campañas con landing HTML por evento"
---

# Tasks: Campañas con landing HTML por evento

**Input**: `specs/001-campanas-landing-html/` (plan, spec, research, data-model, contracts, quickstart)

**Tests**: se incluyen. La constitución (VI) exige tests de contrato para intake y el texto del
bot, y la detección determinista es la garantía de FR-010.

Abreviaturas de rutas: `J/` = `src/main/java/com/renaser/crm/renaser_crm/`,
`T/` = `src/test/java/com/renaser/crm/renaser_crm/`, `UI/` = `crm-ui/src/app/`.

## Phase 1: Setup

- [ ] T001 Añadir `software.amazon.awssdk:s3` (con el BOM `software.amazon.awssdk:bom`) y `org.jsoup:jsoup` en `pom.xml`
- [ ] T002 [P] Crear `J/shared/Uuid7.java` (UUIDv7 RFC 9562: 48 bits de epoch ms, ver=7, var=10, resto de `SecureRandom`) y `T/shared/Uuid7Test.java` (versión 7, orden monótono entre ms distintos)
- [ ] T003 [P] Crear `crm-ui/tools/construir-guion.mjs` (esbuild de `src/landing/registro.ts` → `public/landing/registro.js` IIFE `RenaserRegistro` + `public/landing/registro.css` con los ESTILOS de `construir-landing.mjs`, movidos a `crm-ui/src/landing/estilos.css` y leídos por ambos scripts), y el script `"landing:guion"` en `crm-ui/package.json`. `landing` lo encadena
- [ ] T004 [P] En `Dockerfile`, ejecutar `npm run landing:guion` antes de `npm run build`

## Phase 2: Foundational (bloquea todas las historias)

- [ ] T005 Migración `src/main/resources/db/migration/V17__campanas.sql` con `campana`, `campana_version`, `campana_revision`, `campana_hallazgo`, `campana_atribucion` y `campana_visita` exactamente como `data-model.md`: `nombre` 1–120 con `UNIQUE (evento_id, lower(nombre))`, `codigo` UNIQUE, `estado` CHECK en (`BORRADOR`, `PUBLICADA`, `PAUSADA`, `ARCHIVADA`), `UNIQUE (campana_id, numero)`, `bytes` ≤ 5242880, CHECK de descarte con motivo y autor, `UNIQUE (asistente_id, campana_id)` y PK `(campana_id, dia)`
- [ ] T006 Crear el módulo `J/campanas/package-info.java` (`@ApplicationModule(allowedDependencies = {"attendee", "shared", "shared :: ports", …})`, ajustado a los named interfaces que ya existen) y comprobar `T/ModularidadTest` (o el test de Modulith que exista)
- [ ] T007 [P] Entidades y repositorios en `J/campanas/dominio/`: `Campana` (transiciones de estado del data-model; `publicar()` lanza `OperacionNoPermitidaException` con motivos), `CampanaVersion` (inmutable), `Revision`, `Hallazgo` (`descartar(motivo, actor)` exige un motivo de 5–500 caracteres), `Atribucion`, y los repositorios Spring Data
- [ ] T008 [P] `J/campanas/dominio/CodigoPublico.java`: 8 caracteres de Crockford base32 `[0-9a-hjkmnp-tv-z]` desde `SecureRandom`, con reintento si choca, y `T/campanas/CodigoPublicoTest.java`
- [ ] T009 [P] Puerto `J/campanas/infraestructura/AlmacenLandings.java` (`guardar(clave, bytes)`, `leer(clave)`), `AlmacenLandingsS3` (`@Profile("!dev & !test")`, bucket de `renaser.campanas.s3-bucket`, credenciales de la cadena por defecto) y `AlmacenLandingsEnDisco` (`@Profile({"dev","test"})`, `target/campanas/`)
- [ ] T010 [P] Acciones nuevas en `J/shared/audit/Acciones.java`: `CAMPANA_CREADA`, `CAMPANA_VERSION_SUBIDA`, `CAMPANA_HALLAZGO_DESCARTADO`, `CAMPANA_MAPEO_CONFIRMADO`, `CAMPANA_PUBLICADA`, `CAMPANA_PUBLICADA_SIN_IA`, `CAMPANA_PAUSADA`, `CAMPANA_REANUDADA`, `CAMPANA_ARCHIVADA`, `CAMPANA_DUPLICADA` y `CAMPANA_TOQUE_WHATSAPP`
- [ ] T011 Propiedades `renaser.campanas.*` (`s3-bucket`, `base-publica`, `max-bytes=5242880`, `cache-mb=64`, `revision-timeout=45s`) en `J/campanas/CampanasProperties.java` y en `application*.yml`

**Checkpoint**: la base migra (`./mvnw verify` en verde) y el módulo arranca vacío.

## Phase 3: US1 — Subir el HTML y verlo en escritorio y móvil (P1) 🎯 MVP

**Independent Test**: quickstart, escenario 1.

- [ ] T012 [P] [US1] `J/campanas/revision/LectorLanding.java` (jsoup, solo lectura). Devuelve `LandingLeida{fragmentosVisibles (máx. 600 caracteres cada uno, sin `<script>`/`<style>`/base64), opcionesSelect (de `select#session` o, si no existe, del primer `<select>` del `<form>`; ignora «selecciona…»), tieneFormulario, camposEncontrados}`. Con `T/campanas/LectorLandingTest.java` sobre las dos landings de `Landing page/` (copiadas a `src/test/resources/landings/`)
- [ ] T013 [US1] `J/campanas/aplicacion/GestionCampanas.java`: `crear`, `renombrar`, `subirVersion` (valida que `Content-Type`/extensión sean HTML y que contenga `<html` o `<body`, ≤ 5 MB → 413/415; calcula el sha256 y, si es igual al de la vigente, devuelve `sinCambios`; bloquea la campaña con `SELECT … FOR UPDATE`, numero = max+1; guarda en el almacén ANTES del commit y, si falla, 502 sin cambiar nada; publica `VersionSubida` para la revisión) y `duplicar` (copia el objeto del almacén, `duplicada_de`, sin descartes ni mapeo)
- [ ] T014 [US1] `J/campanas/montaje/MontadorLanding.java`: port de `encauzar` y de la inyección de `crm-ui/tools/construir-landing.mjs` (reemplazos de texto, nunca reserializa). Métodos `montar(html, config, Modo.PUBLICA|VISTA_PREVIA)`; añade `<meta name="viewport" content="width=device-width, initial-scale=1">` si falta. Con `T/campanas/MontadorLandingTest.java`: el HTML sin inyección queda byte a byte igual fuera de los puntos tocados
- [ ] T015 [US1] `J/campanas/web/CampanasAdminController.java`: `GET/POST /api/admin/eventos/{eventoId}/campanas`, `GET/PATCH /api/admin/campanas/{id}`, `POST …/versiones` (multipart), `GET …/versiones/{n}/html` (`text/plain; charset=utf-8` + `Content-Disposition: attachment`, montado en VISTA_PREVIA) y `POST …/duplicar`, según `contracts/campanas-api.yaml`. `ManejadorDeErrores` mapea 409/413/415/502
- [ ] T016 [US1] `T/campanas/CampanasAdminControllerTest.java`: crear → subir → sin cambios → v2 → historial; 413 y 415; nombre duplicado → 409; duplicar a otro evento
- [ ] T017 [P] [US1] `crm-ui/src/landing/registro.ts`: `ConfigRegistro` con `campana?: {codigo, version}` y `modo?: 'publica' | 'vista-previa'`. En vista previa no hace el POST y muestra «Vista previa: el registro está desactivado». En pública manda `origen.campana`, `origen.campana_version`, `utm_campaign` y `utm_content`. Actualizar `crm-ui/src/landing/registro.spec.ts`
- [ ] T018 [P] [US1] Cliente `UI/core/campanas/campanas-api.ts` (+ tipos del contrato)
- [ ] T019 [US1] `UI/features/campanas/campanas-evento.ts`: lista del evento, crear, duplicar. Pestaña «Campañas» en `UI/features/eventos/evento-editor` y ruta `eventos/:id/campanas/:campanaId` en `UI/app.routes.ts`
- [ ] T020 [US1] `UI/features/campanas/campana-detalle.ts`: subir por arrastre o selector, historial de versiones y `vista-previa.ts` con dos `<iframe sandbox="allow-scripts allow-forms" [srcdoc]>` **sin** `allow-same-origin`, uno de 1280 px escalado y otro de 390 px, con conmutador Escritorio/Móvil/Ambos
- [ ] T021 [US1] `UI/features/campanas/vista-previa.spec.ts`: el iframe no lleva `allow-same-origin`

**Checkpoint**: US1 se demuestra sola, sin revisión ni publicación.

## Phase 4: US2 — Revisión que bloquea (P1)

**Independent Test**: quickstart, escenario 2.

- [ ] T022 [P] [US2] `J/campanas/revision/DetectorIncongruencias.java` (interfaz: `List<HallazgoPropuesto> detectar(LandingLeida, DatosEvento)`) y `DatosEvento` (días con id, fecha, inicio, fin; sede; zona)
- [ ] T023 [US2] `J/campanas/revision/DetectorFechas.java`: día de semana (completo o abreviado, con o sin tilde o punto, en mayúsculas) + número, `n de <mes>`, `dd/mm[/aaaa]` y año de 4 cifras. Genera `DIA_SEMANA_INCORRECTO` (BLOQUEANTE, sugerencia con el día correcto y la misma capitalización), `FECHA_FUERA_DEL_EVENTO` (BLOQUEANTE si está en las opciones del select y AVISO en el resto) y `ANIO_INCORRECTO` (BLOQUEANTE). Sin mes explícito, usa el mes del día del evento con ese número o, si no, el del primer día
- [ ] T024 [US2] `T/campanas/DetectorFechasTest.java`: «Jueves 18» con el 18 en viernes, «SÁB. 19», «sábado 19 de septiembre de 2025», «19/09», «inscripciones hasta el 15» (AVISO) y las dos landings reales contra los días 16–19/09/2026 (sin falsos positivos en la V8)
- [ ] T025 [P] [US2] `J/campanas/revision/HuellaEvento.java`: sha256 de (fechas, inicios, fines, sede, zona) ordenados, con test
- [ ] T026 [US2] Puerto `J/campanas/revision/RevisorIa.java`, `J/campanas/infraestructura/RevisorIaHttp.java` (RestClient hacia `agent.base-url` + `/agent/revisar-landing`, timeout `revision-timeout`; si hay error, `NoDisponible(motivo)`) y `RevisorIaFalso` (`@Profile("dev")` cuando `agent.fake=true`, igual que `FakeAgentClient`)
- [ ] T027 [US2] `J/campanas/revision/RevisorLanding.java`: `@TransactionalEventListener(AFTER_COMMIT)` + `@Async` sobre `VersionSubida` y `relanzar(campanaId)`. Crea la revisión `EN_CURSO`, lee del almacén, pasa por todos los `DetectorIncongruencias` y por la IA (con `yaDetectados`), filtra los hallazgos IA cuyo fragmento no esté en los fragmentos, marca `RESUELTO` los abiertos de versiones anteriores y termina en `SIN_HALLAZGOS`, `CON_HALLAZGOS` o `NO_DISPONIBLE`. Guarda `mapeo_propuesto` y, si la campaña no tiene mapeo confirmado, lo copia sin confirmar
- [ ] T028 [US2] Endpoints `POST /api/admin/campanas/{id}/revisiones` (202) y `POST …/hallazgos/{hid}/descartar` (motivo de 5–500 caracteres; auditoría `CAMPANA_HALLAZGO_DESCARTADO` con el actor del panel) en `CampanasAdminController`. El detalle calcula `DESACTUALIZADA` comparando `HuellaEvento`
- [ ] T029 [US2] `T/campanas/RevisorLandingTest.java` con `RevisorIaFalso`: bloqueo, descarte con motivo, IA caída → `NO_DISPONIBLE` con solo deterministas, huella distinta → `DESACTUALIZADA` y fragmento inventado por la IA → descartado
- [ ] T030 [P] [US2] agent-service: `agent-service/src/event_agent/agents/revisar_landing/{__init__,graph,prompts,guards}.py`. Grafo de un nodo con DeepSeek en salida estructurada Pydantic; `guards.filtrar_literal(hallazgos, fragmentos)`; mapeo con confianza; `run_name="revisar_landing"` sin datos personales. Esquemas en `agent-service/src/event_agent/schemas.py`, registro en `agents/registry.py` y ruta `POST /agent/revisar-landing` en `api/routes.py` (presupuesto de 45 s, nunca 500)
- [ ] T031 [P] [US2] `agent-service/tests/test_revisar_landing.py`: guardarraíl literal, timeout → `disponible=false` y esquema de respuesta (con LLM falso)
- [ ] T032 [US2] Consola: panel de hallazgos en `UI/features/campanas/hallazgos.ts` (fragmento resaltado → esperado → sugerencia con botón copiar; descartar con motivo obligatorio), la etiqueta derivada del estado, un sondeo cada 3 s mientras está `EN_CURSO` y el botón «Relanzar revisión»

**Checkpoint**: US1 y US2 en marcha; una versión con errores no se puede publicar.

## Phase 5: US3 — Publicar y registrar (P1)

**Independent Test**: quickstart, escenario 3.

- [ ] T033 [US3] `PUT /api/admin/campanas/{id}/mapeo` (cada `diaEventoId` tiene que ser del evento; si no, 422; auditoría `CAMPANA_MAPEO_CONFIRMADO`) en `CampanasAdminController` + `GestionCampanas`
- [ ] T034 [US3] `J/campanas/aplicacion/PublicacionCampanas.java`: `publicar(id, confirmoRevisionManual)` con los motivos de 409 del contrato (`HALLAZGOS_ABIERTOS`, `MAPEO_INCOMPLETO`, `REVISION_DESACTUALIZADA`, `REVISION_EN_CURSO`, `SIN_VERSION`, `FALTA_CONFIRMACION_MANUAL`) y la respuesta `Publicacion` con `urlPublica`, `urlEjemploMeta` y `endpointRegistro` (`base-publica` + `/api/intake`). Maneja también pausar, reanudar y archivar desde el PATCH
- [ ] T035 [US3] `J/campanas/montaje/CacheLandings.java`: LRU por sha con un tope en bytes (`cache-mb`) del HTML montado, e invalidación al publicar o pausar
- [ ] T036 [US3] `J/campanas/web/LandingPublicaController.java`: `GET /c/{codigo}` → 200 `text/html` montado en modo PUBLICA con `sesiones` desde el mapeo (etiqueta → {fecha del `dia_evento`, slug del evento}), consentimiento de `renaser.consentimiento.*` (hoy en `Landing page/config.json`: moverlo a propiedades) y `grupoWhatsapp` del evento si existe. `ETag` = sha, `Cache-Control: public, max-age=60`, `Content-Security-Policy: frame-ancestors 'none'`. Pausada o archivada → 410 con página neutra; inexistente → 404; almacén caído y sin caché → 503 neutro. Añade `c/` a `NO_SON_DEL_FRONT` en `J/api/SpaFallbackConfig.java`
- [ ] T037 [US3] `T/campanas/LandingPublicaControllerTest.java`: publicada sirve la versión publicada aunque haya otra vigente más nueva; 410 al pausar; el HTML contiene `registro.js` y `iniciarRegistro` con el código y la versión
- [ ] T038 [US3] Consola: `UI/features/campanas/publicar.ts` (tabla del mapeo con desplegable de días del evento y la confianza de la IA, motivos del bloqueo en lenguaje llano, casilla «Revisé las fechas a mano» solo si `NO_DISPONIBLE`, y al publicar la URL, el ejemplo con UTM para Meta y el endpoint con botones de copiar y un QR de la URL)
- [ ] T039 [US3] `deploy/Caddyfile`: bloque `{$DOMINIO_LANDINGS}` que solo hace `reverse_proxy` de `/c/*`, `/landing/*`, `/api/intake`, `/api/eventos*` y `/entrada*` (lo demás → `respond 404`), con `encode zstd gzip`. `deploy/env.ejemplo` con `DOMINIO_LANDINGS=eventos.23-21-173-90.sslip.io`, `RENASER_CAMPANAS_S3_BUCKET` y `RENASER_CAMPANAS_BASE_PUBLICA`. En `deploy/compose.yaml` se pasan las variables
- [ ] T040 [US3] Nota de infraestructura en `docs/16-despliegue-ec2-cli.md`: crear el bucket (bloqueo de acceso público, SSE-S3, versionado desactivado porque las claves ya son inmutables) y la política del rol de instancia `s3:GetObject`/`s3:PutObject` sobre `arn:aws:s3:::<bucket>/campanas/*`

**Checkpoint**: MVP completo, con la URL lista para pegar en Meta.

## Phase 6: US4 — Atribución y bot (P2)

**Independent Test**: quickstart, escenario 4.

- [ ] T041 [US4] Puerto `J/shared/ports/AtribucionSink.java` (`atribuir(asistenteId, eventoId, codigo, version, utm)` y `Optional<CampanaAtribuida> campanaDe(asistenteId)`) con una implementación no-op por defecto (`@ConditionalOnMissingBean`)
- [ ] T042 [US4] `J/intake/SolicitudIntake.java` + `J/api/IntakeController.java`: `origen.campana`, `campana_version`, `utm_campaign` y `utm_content`, todos opcionales. `IntakeService.alta` y `reingreso` llaman a `AtribucionSink.atribuir` en la misma transacción (un código desconocido o de otro evento se ignora con un log WARN, sin romper el registro)
- [ ] T043 [US4] `J/campanas/aplicacion/AtribucionCampanas.java` implementa `AtribucionSink`: la fila es única por (asistente, campaña) y `primera` se marca si no había otra
- [ ] T044 [US4] Test de contrato `T/intake/IntakeContratoCampanaTest.java`: el cuerpo de hoy sin `campana` sigue dando 201 igual; con `campana` crea la atribución; con código inexistente da 201 sin atribución; registrarse dos veces por dos campañas deja un asistente y dos filas, con `primera` en la primera
- [ ] T045 [US4] `J/intake/InscripcionPorWhatsApp.java` (y la entrega de la entrada de `5df7b3a`): al resolver al asistente, si hay `campanaDe`, auditoría `CAMPANA_TOQUE_WHATSAPP {codigo, campana}`. El texto contrato no cambia. Test en `T/intake/InscripcionPorWhatsAppTest.java`
- [ ] T046 [US4] Visitas: el upsert de `campana_visita` en `LandingPublicaController` (solo un 200 cuenta, y no cuenta con `?preview`). `J/campanas/aplicacion/EmbudoCampanas.java` hace una consulta con visitas, registros (atribución), pidió entrada (auditoría de entrega), confirmados (estado) y asistieron (checkin). `GET /api/admin/campanas/{id}/embudo`
- [ ] T047 [US4] Consola: campaña, versión y UTM en la ficha 360 (`J/api/dto/ContactoFicha.java` + `UI/features/contactos`), la campaña en el detalle de la conversación y el embudo en `campana-detalle.ts`

## Phase 7: Polish

- [ ] T048 [P] Fusionar `contracts/campanas-api.yaml` en `contracts/openapi-crm.yaml` y `contracts/agent-revisar-landing.yaml` en `contracts/openapi-agent.yaml`
- [ ] T049 [P] `J/campanas/README.md` (dueño P2+P3, puertos y cómo añadir un detector) y la sección «Campañas» en `docs/20-plan-mejora-crm-y-landings.md` (marcar 1.1 y 1.4 como cubiertos)
- [ ] T050 [P] `docs/bitacora.md` de agent-service: agente `revisar_landing`
- [ ] T051 Recorrer `quickstart.md` completo en local (perfil dev, Chrome a 390 px y 1280 px) y anotar el resultado
- [ ] T052 `./mvnw verify`, `npm --prefix crm-ui test -- --watch=false` y `uv run pytest` en verde

## Dependencies & Execution Order

- Setup (T001–T004) → Foundational (T005–T011) → US1 → US2 → US3 → US4 → Polish.
- US2 necesita el `LectorLanding` de US1 (T012). US3 necesita el mapeo propuesto de US2 (T027),
  aunque se puede confirmar a mano sin la IA. US4 solo necesita US3 para probarse de punta a
  punta: T041–T044 se pueden hacer justo después de Foundational.
- agent-service (T030–T031) es independiente del backend: se hace en paralelo desde el día 1.

## Parallel Example

```text
Tras T011:  T012 (lector) ‖ T017 (registro.ts) ‖ T018 (cliente UI) ‖ T030 (agente) ‖ T041 (puerto atribución)
En US2:     T022 ‖ T025 ‖ T030 ‖ T031
```

## Implementation Strategy

1. **MVP = US1 + US2 + US3**: subir, revisar y publicar. Con eso, marketing pega la URL en Meta
   y ninguna fecha mal escrita pasa.
2. Luego US4 (atribución y bot), que no cambia nada de lo publicado: solo suma datos.
3. Ventana de despliegue: nunca el día de un evento. V17 va después de ejecutar `respaldo.sh`.
