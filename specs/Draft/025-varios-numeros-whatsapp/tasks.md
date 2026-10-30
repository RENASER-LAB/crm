# Tareas: varios números de WhatsApp en un solo bot, con coexistencia (spec 025)

**Entrada:** `plan.md`, `research.md` (R1–R12), `data-model.md`, `contracts/` y `quickstart.md`.

**Rama:** `025-varios-numeros-whatsapp`. Las tareas con [P] pueden ir en paralelo.

**Reglas:**
- un commit por pieza terminada, sin atribución;
- puertos de prueba 15434 (bot) y 15435 (CRM), o H2;
- **no tocar postulantes**, salvo T016 y solo con el OK de Ricardo;
- ningún token en la consola, en los logs ni en la auditoría.

## Fase 1: bot, números (AC-07, AC-12, AC-14, AC-17)

- [ ] T001 Migración `028_numeros_whatsapp.sql`:
  - columnas de `cuenta_canal` y `conversacion.celular_hasta`;
  - índice único parcial del principal;
  - relleno: la cuenta `whatsapp` `NUEVO` queda principal y `ACTIVO`.
- [ ] T002 `settings.py`: `meta_app_id`, `clave_tokens` (SecretStr, 32 bytes en base64, obligatoria en producción si hay
  números con token) y `celular_pausa_min` (720).
- [ ] T003 [P] `infraestructura/cifrado.py`: AES-GCM con nonce aleatorio, más tests de ida y vuelta y de clave errónea.
- [ ] T004 `infraestructura/meta_registro.py`, más su falso en `dev`:
  - `cambiar_code` (con `/oauth/access_token`);
  - `numeros_de_la_waba` (con `is_on_biz_app` y `platform_type`);
  - `suscribir_app`;
  - `comprobar`: token, app suscrita, conectado, coexistencia, calidad, plantillas de pase, recordatorio y pago, y
    último aviso.
- [ ] T005 `dominio/numeros.py` y `api/numeros.py`:
  - `GET /v1/numeros`, `POST /v1/numeros/conectar` (idempotente por `phone_number_id`), `PATCH /v1/numeros/{id}`
    (If-Match) y `POST /v1/numeros/{id}/comprobar`;
  - scope `numeros:admin`, que también recibe la credencial de la consola en `consola.aprovisionar`;
  - un número nuevo se suma a las `cuentas` del operador «consola»;
  - auditoría sin secretos;
  - `POR_CONECTAR` → `ACTIVO` con «comprobar» en verde más el primer aviso.
- [ ] T006 Tests de integración de T001 a T005: alta, idempotencia, `marca_sin_guia`, pausar, que el token nunca salga
  en las respuestas, y el falso de Meta.

## Fase 2: bot, envíos por número (AC-03, AC-05, AC-06)

- [ ] T007 `infraestructura/meta.py` y `medios.py`: el token se elige por cuenta (el descifrado; si no hay, el global).
  `workers/envios.py` lo resuelve desde `cuenta_canal`.
- [ ] T008 Solo `ACTIVO` abre turnos y envía. Si Meta responde que la plantilla no existe en esa cuenta, el envío falla
  con el motivo «Falta la plantilla en la cuenta de <nombre>» y no se reintenta por otra cuenta. Con tests.

## Fase 3: bot, coexistencia (AC-15, AC-16)

- [ ] T009 `api/webhook.py`: interpretar `smb_message_echoes` (ecos) y `account_update` (`ACCOUNT_OFFBOARDED`,
  `ACCOUNT_RECONNECTED` y `PARTNER_REMOVED`, buscando por `waba_id`). La firma se valida igual que hoy.
- [ ] T010 `infraestructura/postgres.py`:
  - guarda el eco como `SALIENTE` con `contenido.eco=true`, dedupe por `provider_message_id`;
  - crea la conversación si no existía;
  - fija `celular_hasta`;
  - actualiza `ultimo_aviso` y el estado ante `account_update`.
- [ ] T011 `workers/cola.py:33` salta las conversaciones con `celular_hasta > now()`. «Devolver al bot»
  (`dominio/atencion.py`) limpia `celular_hasta`. La Bandeja expone `eco` y `celular_hasta`.
- [ ] T012 Tests: eco que pausa, plazo vencido, devolver, eco duplicado, eco sin conversación previa,
  offboarded/reconnected.

## Fase 4: bot, catálogo y propósito por número (AC-01, AC-02, AC-04, AC-11, AC-13)

- [ ] T013 `dominio/numero_catalogo.py`: `recortar_a_numero(publicaciones, cuenta)` y el mapa
  `código → {numero, nombre}` de redirección (R10). Se aplica en `workers/cola.py:90`.
- [ ] T014 `workers/turnos.py` y `dominio/menu.py`:
  - redirección determinista antes de captación y recorridos (AC-04);
  - `bienvenida(texto)` por número;
  - `MARCA`: si no hay código ni recorrido abierto, usa `Guias` (spec 016) con `cuenta_canal.guia`, y si no sabe, deriva.
- [ ] T015 [P] `dominio/contactos.py` y `api/contactos.py`: `solo_cuenta`.
- [ ] T016 **BLOQUEADA hasta el OK de Ricardo:** `dominio/postulantes.py::cuenta_ex` agrega `AND principal`.
- [ ] T017 Tests de T013 a T015: dos números, evento solo de Kelin, evento en los dos, FAQ general solo en el principal,
  redirección y bienvenida. El contrato se copia a `contracts/openapi-conversation.yaml`.

## Fase 5: CRM, eventos y publicación (AC-01, AC-08, AC-11)

- [ ] T018 `V51__numeros_whatsapp.sql`: tabla `evento_numero` y `asistente.cuenta_whatsapp_id`.
- [ ] T019 `conversationclient/NumerosConversacion`: cliente de `/v1/numeros`, más su falso en `dev` con «Renaser» y
  «Kelin Merma».
- [ ] T020 Evento:
  - `EventoGuardar`, `GestionEventos.Datos`, `EventoDetalle` y `AltaCampana.EventoAlta` con `numeros` (ausente = sin
    cambios; vacía = 400; desconocido = 422);
  - guardado en `evento_numero` con la copia de nombre y número;
  - auditoría `EVENTO_NUMEROS_CAMBIADOS`.
- [ ] T021 `PublicacionesConversacion.evento()` agrega `facts.numeros`, que se omite si no hay filas, y un cambio de
  números crea una revisión nueva.

## Fase 6: CRM, envíos por número (AC-03, AC-05, AC-06, AC-13)

- [ ] T022 La inscripción por chat (`INSCRIBIR`) guarda `asistente.cuenta_whatsapp_id` desde `subject_ref.account_id`;
  una inscripción repetida no la cambia.
- [ ] T023 `MessagingContext` (+`cuentaWhatsapp`), `DominioMessagingContextSource`, `PeticionEnvio` (+`cuenta`) y
  `EnvioEjecutor`. Sin cuenta, se usa el primer número del evento y, si no hay, ninguna (el principal de hoy).
- [ ] T024 `RuteoDeEnvios`: elige la fase por la cuenta de la petición; una cuenta desconocida va como `NUEVO` (R12).
  Con IT en H2: recordatorio de Kelin por su cuenta y de Renaser por la principal.

## Fase 7: CRM, enlaces por evento (AC-08)

- [ ] T025 `NumeroDelEvento` (`campanas`), usado en `ConfigDelRegistro` (landing), `Preparacion` (lista de verificación)
  y `PuenteWhatsApp` (botón de redes). Usa el número `orden 0` del evento y, si no hay, `renaser.campanas.whatsapp.numero`.

## Fase 8: CRM, API para la consola (AC-09, AC-10, AC-12, AC-14, AC-17)

- [ ] T026 `api/NumerosWhatsAppController`: `/api/admin/numeros-whatsapp*`, más `registro-integrado` (appId, configId y
  falso en `dev`). Auditoría `NUMERO_WHATSAPP_CONECTADO` y `_ACTUALIZADO`.
- [ ] T027 Bandeja: `?cuenta=` en la lista; cada conversación trae `cuentaId` y `numeroVisible`. Exportación:
  `?cuentaId=` → `solo_cuenta`.
- [ ] T028 IT en H2 de T018 a T027 con el bot falso. El contrato se copia a `contracts/openapi-crm.yaml`.

## Fase 9: consola (AC-08 a AC-12, AC-14, AC-17)

- [ ] T029 `core/numeros/numeros-api.ts` y `registro-integrado.ts`: carga el SDK de Facebook solo al pulsar y escucha el
  mensaje `WA_EMBEDDED_SIGNUP`; en `dev` hay un falso.
- [ ] T030 `features/settings/numeros-whatsapp.ts`:
  - lista con estado, «Conectar número» y «Comprobar conexión» (puntos en verde o rojo, con el paso que falta);
  - edición de nombre, número, propósito, bienvenida y guía;
  - pausar y reanudar.
- [ ] T031 `evento-editor.ts` y `alta-evento.ts`: «Números que lo atienden», con el principal marcado por defecto.
- [ ] T032 Conversaciones: filtro por número, etiqueta en cada chat, «desde el celular» en los ecos y «Atendida desde el
  celular» con «Devolver al bot». En exportar, la opción por número.
- [ ] T033 `ng test` de todo lo anterior. El bundle inicial queda por debajo de 500 kB.

## Fase 10: E2E y cierre

- [ ] T034 `probar_integracion_crm.py numeros`: la tabla de la sección 1 de `quickstart.md`, con el evento de pago de
  Kelin y el gratuito de Renaser.
- [ ] T035 Playwright `tests/numeros-whatsapp.spec.ts`, a 1280 × 800 y 390 × 844.
- [ ] T036 Evals de DeepSeek para `MARCA` y la redirección.
- [ ] T037 Suites completas: `uv run pytest`, `./mvnw verify` (H2) y `ng test`, con Ruff y lint en verde.
- [ ] T038 `deploy/desplegar.remoto.sh` genera `CONVERSATION_CLAVE_TOKENS` si falta y pasa `CONVERSATION_META_APP_ID` y
  `RENASER_META_REGISTRO_CONFIG_ID`. `.env.ejemplo` documenta las variables.
