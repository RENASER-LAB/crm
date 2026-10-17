# Tasks: Automatizaciones de redes

**Input**: [spec.md](spec.md), [plan.md](plan.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts)
**Prerrequisitos**: constitución 3.0.0; specs 011–013 en `origin/main` (4e6619e).

**Abreviaturas**: `CS` = `conversation-service/src/renaser_conversacion` · `CST` = `conversation-service/tests` ·
`P` = `CS/portero` · `J` = `src/main/java/com/renaser/crm/renaser_crm` · `JT` = `src/test/java/com/renaser/crm/renaser_crm` ·
`UI` = `crm-ui/src/app` · `MVN` = `./mvnw clean verify` · `NG` = `npm --prefix crm-ui test` y build ·
`PY` = `cd conversation-service && uv run pytest` (15434) y `uv run ruff check` · `ESC0` = 112 escenarios de WhatsApp con motor falso ·
`ESCR` = `evals/escenarios-redes.json` con motor falso. Nada contra 5433/5434; nada de DeepSeek real salvo T060.

**Formato**: `- [ ] Txxx [P] [USn] {Fn} Descripción con ruta · Verifica: …`. `[P]` = otro archivo y sin dependencias pendientes.

## Frentes en paralelo

Ningún archivo pertenece a dos frentes. Si un frente necesita algo de un archivo ajeno, lo **importa** (no lo edita) o
espera la tarea del dueño indicada en «Depende de». Cada agente solo edita lo suyo, corre la verificación de cada
tarea y hace commit al terminarla (Conventional Commits, sin atribución).

| Frente | Qué hace | Archivos que le pertenecen (solo él los edita) | Arranca | Depende de |
|---|---|---|---|---|
| **F1 Portero: procesos y canales (bot)** | App y entrypoint del portero, webhooks (verificación y firma), puerto `Canal`, adaptadores Instagram/Messenger/TikTok, falsos, tabla de errores, workers de envío por cuenta, renovación/verificación de token, sondeo, salud, latido | `P/{app,main,webhooks,interno,catalogo}.py`, `P/canales/**`, `P/workers/**`, `CST/unit/test_portero_canales*.py`, `CST/unit/test_portero_errores.py`, `CST/integration/test_portero_webhooks*.py`, `CST/integration/test_portero_envios*.py`, `CST/fixtures/redes/**` | **Ya** (T012, T016, T017: puro) | T009 para workers y webhooks con base; T011 para el cliente del bot |
| **F2 Reglas, contrato y puente con el bot** | Migración 021, contratos del bot (`SujetoRed`, `DISPARO`, `canal`), normalizador de palabras, Strategy de disparadores y acciones, motor de interacción, vínculo `(r:…)`, `CanalRemoto` del despachador, ingreso de red en la cadena de turnos, OpenAPI del bot | `conversation-service/migrations/021_portero_redes.sql`, `P/dominio/**`, `CS/dominio/{contratos,modelos,politica,captacion,recorridos}.py`, `CS/infraestructura/remoto.py`, `CS/workers/{envios,cola,turnos}.py`, `CS/api/{app,integracion}.py`, `CST/unit/test_normalizacion*.py`, `CST/unit/test_disparadores*.py`, `CST/unit/test_reglas*.py`, `CST/integration/test_redes_turnos*.py`, `CST/integration/test_remoto*.py`, `CST/contract/**`, `contracts/openapi-conversation.yaml` | **Ya** (T011, T013, T014: funciones puras) | T009 (propia) antes de integración; T010 para el contrato con el CRM |
| **F3 CRM: cuentas, reglas, contactos, embudo** | V40, OAuth Meta (`ClienteOAuthMeta`), renovación y salud del token, catálogo para el portero, recepción de eventos del portero, contacto de red, vínculo, puente QR/enlace, bandeja con `canal`, OpenAPI del CRM | `src/main/resources/db/migration/V40__redes_automatizaciones.sql`, `J/redes/automatizacion/**`, `J/conversationclient/BandejaConversacion.java`, `J/api/BandejaController.java`, `J/contactos/**` (solo lectura de `contacto_red`), `J/shared/audit/Acciones.java`, `JT/redes/automatizacion/**`, `JT/redes/SoloLecturaMetaTest.java`, `JT/api/BandejaControllerIT.java`, `contracts/openapi-crm.yaml`, `contracts/openapi-chatbot-integration.yaml`, `UI/core/api/**` (generado) | **Ya** (T010, T018) | — |
| **F4 Consola** | Pestaña «Automatizaciones» en Redes sociales (Cuentas, Reglas con editor y simulador, Registro; fase 3: Salud, Embudo), puente QR/enlace, chip de red y «Vino de» en la Bandeja, tarjeta «Redes: límites y avisos», revisión de diseño | `UI/features/redes/automatizaciones/**` (nuevo), `UI/core/redes-auto/**` (nuevo), `UI/features/redes/redes-page.ts` (+ `.spec.ts`), `UI/features/conversations/{bandeja,presentacion,conversation-list}.ts` (+ `.spec.ts`), `UI/features/settings/redes-limites.ts` (nuevo) y `settings-page.ts`, `UI/features/contactos/**`, `e2e/playwright/tests/redes-automatizaciones.spec.ts` | Tras T010/T018 (modelos generados); antes, con `npm --prefix crm-ui run mock` | T018 y T041–T043 para probar contra el CRM |
| **F5 Infra, evaluación y documentación** | Fase 0: `t3.medium`, servicio del portero en compose, rutas de Caddy, CI, alertas, respaldos a S3; escenarios `ESCR`, informe de medición de la fase 2, guía de operación, bitácora | `deploy/**`, `.github/workflows/desplegar.yml`, `conversation-service/evals/escenarios-redes.json`, `conversation-service/tools/escenarios_redes.py`, `CST/unit/test_rubrica_redes.py`, `docs/redes-automatizaciones.md` (nuevo), `docs/bitacora.md`, `specs/Draft/014-redes-automatizaciones/quickstart.md` (solo línea base y apéndice del dueño) | **Ya** (T001, T004–T007) | F1 (T019) y F2 (T028) para correr `ESCR` completa |

Orden recomendado: **F5 (fase 0) y los puros de F1/F2/F3 arrancan desde el minuto cero**; F2 deja lista la migración 021
(T009) y F3 la V40 (T010) antes que nada que toque base. F4 entra con el mock. Cierre: Phase 7 con todos los frentes.
Numeración: si otra rama toma V40 o 021 antes, su frente dueño renumera al rebasar (verificado el 15/10/2026: V39 y 020).

---

## Phase 0: Bases (decisión del dueño; sin código de producto de redes)

- [x] T001 {F5} Línea base en la rama: correr MVN, NG, PY y ESC0 y anotarlo al pie de `quickstart.md` («Línea base») · Verifica: los cuatro comandos corren
- [ ] T002 {F5} Runbook `docs/redes-automatizaciones.md` §«Subir a t3.medium» (4 GB, fuera del día de un evento, según `deploy/landings.md` §1) y checklist del dueño en Meta (research R4) · Verifica: revisado por el dueño
- [ ] T003 [P] {F1} Revalidar contra la documentación de Meta lo marcado «(T003)» en research R4 (permisos y campos de Messenger, webhooks de Página y de menciones, token de Página) y anotar fuente y fecha en `research.md` R4 con permiso puntual de ese archivo · Verifica: cada celda «(T003)» queda confirmada o corregida
- [x] T004 {F5} Servicio `portero` en `deploy/conversation-prod.compose.yaml` y `deploy/conversation-compose.yaml` (misma imagen, `command: python -m renaser_conversacion.portero`, puerto interno propio, healthcheck `/salud`, reinicio automático, sin publicar puertos salvo vía Caddy) · Verifica: `docker compose config` y arranque local con el portero vacío
- [x] T005 {F5} Rutas de Caddy en `deploy/conversation.Caddyfile` y `deploy/Caddyfile`: `/webhooks/*` y `/oauth/*` públicos al portero; `/interno/*` bloqueado desde fuera; límite de tamaño de cuerpo 1 MiB · Verifica: prueba con curl local y `caddy validate`
- [x] T006 {F5} CI `.github/workflows/desplegar.yml`: construir una sola imagen, desplegar **bot + portero** y copiar los archivos de Caddy; el portero se puede desplegar sin tocar WhatsApp · Verifica: ejecución en seco del workflow y revisión
- [x] T007 [P] {F5} Alertas y respaldos: latido del portero, cola por cuenta, token por vencer y cuenta `REQUIERE_RECONEXION` → aviso (misma vía que ya usa `deploy/respaldo-conversacion.sh`); respaldo a S3 de las tablas `portero_*` y `conversation-service` con retención · Verifica: restauración de prueba descrita en `docs/redes-automatizaciones.md`
- [x] T008 {F5} Variables en `deploy/conversation.env.ejemplo` (nombres solamente): `META_APP_SECRET_IG`, `META_APP_SECRET_FB`, `META_WEBHOOK_VERIFY_TOKEN`, `REDES_CLAVE_TRANSITO`, `PORTERO_SERVICIO_TOKEN`, `CRM_CATALOGO_URL`; las claves existentes de Meta (de larga duración) se cargan en el CRM, no en el repo · Verifica: `grep` sin valores reales

**Checkpoint fase 0**: el portero vacío arranca, responde `/salud`, se despliega y se respalda; el dueño tiene `t3.medium`.

---

## Phase 1: Foundational (bloquea a las historias de la fase 1)

- [x] T009 {F2} Migración `conversation-service/migrations/021_portero_redes.sql` según [data-model](data-model.md): tablas `portero_*`, `envio.destino_remoto` y `envio.contexto` (opcionales), índices únicos parciales (una privada por comentario) · Verifica: PY (migra desde 020 y deja el esquema anterior intacto)
- [x] T010 {F3} `V40__redes_automatizaciones.sql`: `red_cuenta`, `red_regla`, `red_regla_variacion`, `contacto_red`, `red_embudo_dia`, `red_interaccion_resumen`; acciones de auditoría · Verifica: MVN (migra desde V39)
- [x] T011 [P] {F2} `CS/dominio/contratos.py`: `SujetoRed` (interlocutor alfanumérico), evento de ingreso `DISPARO` y `MENSAJE/BOTON` de red, `AtribucionCRM.canal` ampliado y opcional; `SujetoCanal` intacto · Verifica: `CST/contract/**` valida los JSON de 019/020 sin cambios
- [x] T012 [P] {F1} `P/canales/puerto.py` (Protocol `Canal`, `Capacidades`, `Salud`, `Resultado`, eventos) y `P/canales/falsos.py` (un falso por red: ráfagas, fallos por código, firma válida/inválida, eco) · Verifica: `CST/unit/test_portero_canales.py`
- [x] T013 [P] {F2} `P/dominio/normalizacion.py`: `coincide(texto, palabras, modo, excluir)` (mayúsculas, tildes latinas, emojis, signos, O/0 numérico, modos `PALABRA_EXACTA|CONTIENE|FRASE`) con tabla de pruebas de FR-013 y NFD · Verifica: `CST/unit/test_normalizacion.py`
- [x] T014 [P] {F2} `P/dominio/disparadores.py` y `acciones.py`: Protocols `Disparador` y `Accion`, registro, `PALABRA_EN_COMENTARIO`, `CUALQUIER_COMENTARIO`, `PALABRA_EN_DM`, `CUALQUIER_DM`, acciones `RESPONDER_PUBLICO`, `ENVIAR_DM`, `PASAR_A_WHATSAPP`, `ETIQUETAR`, `IGNORAR` · Verifica: `CST/unit/test_disparadores.py`
- [x] T015 {F2} `P/dominio/reglas.py`: motor (alcance → disparador → prioridad → guardas → acciones → interacción con motivo), una privada por comentario, una pública por persona/publicación/hora, variación elegida por código con semilla del comentario · Verifica: `CST/unit/test_reglas.py`
- [x] T016 [P] {F1} `P/canales/errores.py`: tabla de clasificación de errores Meta como dato (research R8) · Verifica: `CST/unit/test_portero_errores.py` (un caso por código)
- [x] T017 [P] {F1} Parsers puros de Instagram (comentarios, mensajes, postbacks, lecturas, menciones; anuncios con `original_media_id`) y verificación HMAC con ambos secretos, con payloads anonimizados de la documentación de Meta en `CST/fixtures/redes/` · Verifica: `CST/unit/test_portero_canales_instagram.py` (incluye eco, propio, eliminado, no soportado)
- [x] T018 {F3} Contratos del CRM: `contracts/openapi-crm.yaml` y `openapi-chatbot-integration.yaml` con catálogo, sobre y API de la consola ([redes-feed-y-crm](contracts/redes-feed-y-crm.md)); regenerar `UI/core/api/**` · Verifica: MVN y generación sin diff
- [x] T019 {F5} Esqueleto de `ESCR`: 30 escenarios adversariales de eventos (SC-003) y los del ejemplo «CATÁLOGO» (Q1) en `evals/escenarios-redes.json` con corredor `tools/escenarios_redes.py` y motor falso · Verifica: corre vacío contra el portero con falsos

**Checkpoint**: contratos, esquemas y lógica pura listos; las historias avanzan en paralelo.

---

## Phase 2: US1 — «CATÁLOGO» llega al CRM y a WhatsApp (P1) 🎯 MVP (fase 1: Instagram, 1–2 cuentas propias)

**Independent Test**: quickstart Q1 con falsos; luego una cuenta de prueba real en modo prueba.

### Portero (F1, F2)

- [x] T020 [US1] {F1} `P/app.py`, `P/main.py`, `P/webhooks.py`: GET de verificación, POST con firma, guardar `portero_evento` y 200 solo si quedó guardado; 401 sin copiar el cuerpo; deduplicación por `(cuenta,id,tipo)` · Verifica: `CST/integration/test_portero_webhooks.py` (mismo evento ×10 = 1 efecto)
- [x] T021 [P] [US1] {F1} `P/canales/instagram.py`: `MetaInstagram` (Instagram Login) con `enviar` (respuesta privada con `recipient.comment_id`, DM, botón → texto con enlace), `responder_comentario`, `capacidades`, `salud`, cliente `httpx` inyectable, versión de API en entorno, clave en cabecera `Authorization` nunca en URL · Verifica: `CST/unit/test_portero_canales_instagram_envio.py` con transporte falso
- [x] T022 [US1] {F2} Ingreso al bot: `P` emite `DISPARO`/`MENSAJE`/`BOTON` al endpoint de ingreso del bot; en el bot, `CS/api/integracion.py` y `CS/workers/turnos.py` aceptan `SujetoRed`, crean identidad/conversación y `atribucion_campana`; ventana `PRIVADA_7D` en `CS/dominio/politica.py` · Verifica: `CST/integration/test_redes_turnos.py` (Q1 pasos 1–3) y ESC0 sin cambios
- [x] T023 [US1] {F2} `CS/infraestructura/remoto.py` y `CS/workers/envios.py`: para `destino_remoto='portero'` el despachador llama `POST /interno/v1/envios` (idempotente), espera el acuse y deja `INCIERTO` si vence; WhatsApp no cambia · Verifica: `CST/integration/test_remoto.py` y ESC0
- [x] T024 [US1] {F1} `P/interno.py` y `P/workers/envios.py`: recibir envíos del bot, cola `portero_envio` por cuenta, cupo atómico (`portero_cupo`), rotación entre cuentas, clasificación de resultado, acuse al bot, devolución de cupo, freno de cuenta · Verifica: `CST/integration/test_portero_envios.py` (privada ≤ 750/h con colchón, rechazo libera cupo, `INCIERTO` no reintenta)
- [x] T025 [US1] {F1} `P/catalogo.py`: lector del catálogo del CRM (cada 60 s, `ETag`), copia local en `portero_cuenta/portero_regla`, descifrado de credencial en memoria · Verifica: `CST/integration/test_portero_catalogo.py` (con CRM caído usa la copia)
- [x] T026 [US1] {F2} Vínculo `(r:token)`: emisión del token de un solo uso, botón `wa.me` con el token en el DM, y en el bot reconocimiento del token en el primer mensaje de WhatsApp para enlazar `identidad_canal.crm_contact_id` con evidencia · Verifica: `CST/integration/test_vinculo.py` (sin token = sin vínculo; reuso/expirado = ignorado)
- [x] T027 [US1] {F1} `P/workers/sobre.py`: entrega al CRM de contactos y agregados con `Idempotency-Key`, reintento en orden · Verifica: `CST/integration/test_portero_sobre.py`
- [x] T028 [US1] {F5} Rellenar `ESCR` con el ejemplo completo y los casos de reglas (Q1–Q3) y ejecutarla · Verifica: ESCR 100 % verde con motor falso

### CRM (F3)

- [x] T029 [P] [US1] {F3} `J/redes/automatizacion/infraestructura/ClienteOAuthMeta.java` (única clase con POST: código→token largo, suscripción de webhooks) + `FalsoOAuthMeta`; ajustar `SoloLecturaMetaTest` para permitir solo esa clase y esos puntos · Verifica: MVN
- [x] T030 [US1] {F3} Conexión de cuentas: `ConexionCuentas` (modo «clave existente» cargada por el dueño **y** OAuth), cifrado con `CifradoDeTokens`, estado inicial `modo_prueba=true`, auditoría · Verifica: `JT/redes/automatizacion/ConexionCuentasIT.java`
- [x] T031 [US1] {F3} Salud del token por cuenta: verificación horaria (`/me`, `debug_token`), renovación a ≤ 10 días de vencer, `REQUIERE_RECONEXION` con aviso (cambio de contraseña, permisos o rol quitado) · Verifica: `JT/redes/automatizacion/SaludTokenIT.java`
- [x] T032 [US1] {F3} `GestionReglas` + `CatalogoParaPortero` (revisión creciente, tombstone, `ETag`) + validaciones (palabras no vacías, modo, variaciones ≤ 10, campaña existente, cuenta en modo prueba) · Verifica: `JT/redes/automatizacion/ReglasIT.java`
- [x] T033 [US1] {F3} `RecepcionDelPortero`: crea/actualiza `contacto_red` con campaña y etiqueta, vínculo con propagación a `contacto_etiqueta` e `interesado`, 409 por teléfono ya vinculado · Verifica: `JT/redes/automatizacion/RecepcionIT.java`
- [x] T034 [P] [US1] {F3} `PuenteWhatsApp`: enlace `wa.me` con `(c:código)` y QR PNG sin datos personales · Verifica: `JT/redes/automatizacion/PuenteWhatsAppTest.java`

### Consola (F4)

- [x] T035 [US1] {F4} **Antes de escribir componentes**: pasada de diseño con `emil-design-eng` (frecuencia → qué anima), `design-taste-frontend` y `redesign-existing-projects` (auditar contra patrones genéricos) sobre `redes-page.ts` y la Bandeja; anotar decisiones al inicio de `UI/features/redes/automatizaciones/LEEME-diseno.md` (R13 de la 011, azul de la 004) · Verifica: lista de decisiones revisada
- [x] T036 [US1] {F4} Pestaña «Automatizaciones» ▸ **Cuentas** (conectar, estado, pausar, modo prueba, “Requiere reconexión”) en `UI/features/redes/automatizaciones/cuentas.ts` con cliente `UI/core/redes-auto/` · Verifica: NG y `npm run mock`
- [x] T037 [US1] {F4} **Reglas**: lista, editor lateral (publicación o «próximo reel», palabras, modo, exclusiones, variaciones, mensaje y botón del DM, campaña, etiqueta), vista previa y **simulador** · Verifica: NG; Q2 en el mock
- [x] T038 [US1] {F4} **Registro** (interacciones con el porqué en palabras llanas, búsqueda por usuario/comentario, acciones sugeridas; sin reenvío ciego para `INCIERTO`) · Verifica: NG
- [x] T039 [P] [US1] {F4} `puente-qr.ts`: enlace y QR por campaña, con el conteo de entradas · Verifica: NG
- [x] T040 [US1] {F4} Bandeja: chip de red («Instagram · @usuario», icono y texto), filtro «Red», tarjeta «Vino de» con comentario y regla; contactos «de red» · Verifica: NG; reglas R13 (≥ 40 px, sin `transition: all`)
- [x] T041 [US1] {F4} Tarjeta «Redes: límites y avisos» en Ajustes (`redes-limites.ts`) · Verifica: NG
- [x] T042 [US1] {F3} Endpoints de la consola ([contrato](contracts/redes-feed-y-crm.md)) incl. `/reglas/simular` (llama al simulador del portero con canal falso) e `/interacciones` · Verifica: `JT/redes/automatizacion/AutomatizacionesAdminControllerIT.java`
- [x] T043 [US1] {F3} `BandejaConversacion`/`BandejaController`: `canal`, `red`, `origen` opcionales · Verifica: `JT/api/BandejaControllerIT.java`

**Checkpoint US1**: Q1 completo con falsos; una cuenta de prueba real en modo prueba responde solo al equipo.

---

## Phase 3: US3, US4 (registro) y US5 básico — se cubren en la fase 1

US3 (reglas y simulador) = T032, T037, T042. US4 (registro) = T038, T042. US5 básico (la conversación sigue en el bot con
recorridos, grupos, baja y toma humana) = T022, T023, T040 más:

- [x] T044 [US5] {F2} Cadena de turnos con capacidades del canal (botones ≤ 3, títulos ≤ 20, sin plantillas); pasos que exigen teléfono → «continúa por WhatsApp» con `(r:…)`; BAJA suprime a la persona vinculada en todos los canales · Verifica: `CST/integration/test_redes_turnos.py` (Q6) y ESC0
- [x] T045 [P] [US5] {F2} Ampliar `ESCR` de continuidad (recorrido, grupo por ciudad, BAJA, toma humana) con el motor falso · Verifica: ESCR verde; ESC0 sin cambios
- [x] T046 [US5] {F4} Toma humana desde la Bandeja para conversaciones de red con aviso de ventana cerrada · Verifica: NG

---

## Phase 4: Salida a producción de la fase 1 (por escalón, con el dueño)

- [ ] T047 {F5} Guía `docs/redes-automatizaciones.md`: conectar la clave existente, crear la primera regla, probar con el simulador, pasar de modo prueba a real; qué hacer si la cuenta pide reconexión · Verifica: revisada por el dueño
- [ ] T048 {F5} Escalón 1 (cuenta de prueba del equipo, modo prueba) y escalón 2 (una cuenta real): lista de comprobación Q1/Q4/Q5 contra producción sin DeepSeek real; respaldo antes · Verifica: bitácora con evidencia
- [x] T049 {F5} Playwright local `e2e/playwright/tests/redes-automatizaciones.spec.ts` (conectar → regla → simular → registro) · Verifica: Playwright local

---

## Phase 5: Fase 2 — Medir 4 semanas, con criterio de parada

- [x] T050 {F3} Tablero mínimo en «Registro»: contactos de red/mes, pasaron a WhatsApp, inscritos atribuidos por origen · Verifica: `JT/redes/automatizacion/MedicionIT.java`
- [ ] T051 {F5} Informe semanal y **criterio de parada** documentado: si tras 4 semanas hay **< 2 000 contactos/mes** o **ninguna inscripción atribuida**, se detiene la fase 3 y se revisa la estrategia · Verifica: el dueño firma la decisión en la bitácora

---

## Phase 6: Fases 3 y 4 — planificadas (se detallan al decidir tras la fase 2)

**Fase 3 — Escalar** (US2, US4, US6): cuentas múltiples con prueba de aislamiento SC-002 · {F1} `P/canales/messenger.py` y OAuth de Página (con {F3}) ·
{F1} sondeo de reserva por cuenta · {F1}/{F3} **panel de salud** (token, webhook, último evento, cola, cupo, último error, latido) y {F4} vista «Salud» ·
{F2}/{F3} **embudo por publicación** (comentario → DM → WhatsApp → inscripción → asistencia) y {F4} vista «Embudo» · {F2} estrategias `MENCION_EN_HISTORIA`,
`RESPUESTA_A_HISTORIA`, `PRIMER_MENSAJE_CON_REFERENCIA`, `PALABRA_DE_DERIVACION`, `CUALQUIER_COMENTARIO` con tope · {F1} `human_agent` opcional solo humano.

**Fase 4 — TikTok** (US7): 4a el puente por enlace/QR ya está (T034, T039); 4b {F1} `P/canales/tiktok.py` con capacidades en `false` y, con acceso aprobado a la
Business Messaging API (beta con aprobación), solo `dm_entrante` con respuesta en 48 h · {F3} `ClienteTiktok` solo para estado de acceso · {F4} aviso «solo enlace a WhatsApp»
en la cuenta. Nada de scraping.

---

## Phase 7: Polish y cierre

- [x] T052 {F5} `CST/unit/test_rubrica_redes.py` + corrida final de `ESCR` y ESC0; `docs/bitacora.md` · Verifica: todo verde
- [x] T053 {F3} Auditoría de seguridad: sin credenciales en logs/respuestas, cuerpo no copiado en firma inválida, escapado de texto de terceros · Verifica: pruebas de contrato y revisión
- [ ] T054 {F4} Pasada final de diseño (los tres skills) contra lo construido · Verifica: lista de ajustes aplicada
- [ ] T060 {F5} (solo con permiso del dueño) corrida de ≤ 10 escenarios con DeepSeek real · Verifica: informe

## Dependencias y orden

- Fase 0 (F5) y Phase 1 en paralelo salvo T009/T010 antes de lo que toque base.
- Dentro de la fase 1: T020/T021/T024/T025 (F1) esperan T009; T022/T023/T026 (F2) esperan T011 y T009; T030–T034 (F3) esperan T010; F4 empieza con T035 y el mock.
- `ESCR` completa (T028, T045) necesita F1 y F2 listos.

## Matriz FR → tareas (resumen)

FR-001/002 T012, T021 · FR-003 T024, T030 · FR-004/005/006 T029–T031 · FR-007/008/009 T017, T020 · FR-010 fase 3 · FR-011–FR-018 T013–T015, T037, T042 ·
FR-019–FR-024 T022–T024 · FR-025–FR-029 T011, T026, T033, T044 · FR-030–FR-032 T022, T040, T044, T046 · FR-033–FR-036 T035–T041, fase 3 ·
FR-037/038 T034, T039, fase 4 · FR-039–FR-043 T008, T025, T053 · FR-044 T004, T020.

## Notas

- `[P]` = otro archivo y sin dependencias pendientes. `{Fn}` = frente dueño.
- Excepciones de propiedad pactadas: `research.md` R4 lo toca F1 solo en T003; `quickstart.md` lo toca F5 solo en T001 y el apéndice del dueño.
- La nota de despliegue de `deploy/` y la subida a `t3.medium` son de F5 y requieren al dueño; ningún frente despliega a producción por su cuenta.
