# Tareas: el bot le escribe a quien dejó sus datos en la landing (spec 026)

**Entrada:** `spec.md` (las reglas 1 a 9 y la tabla de pago y gratuito) y `plan.md` (los contratos).

**Rama:** `026-interesados-landing`, que sale de la 025.

**Reglas:**
- un commit por pieza, sin atribución;
- puertos de prueba 15434 y 15435, o H2;
- postulantes no se tocan;
- ningún dato personal en los logs.

## Fase 1: CRM, captura (AC-01, AC-02, AC-08, AC-15)

- [ ] T001 Migración `V52__interesados.sql`, apta para H2 y Postgres:
  - `interesado`: celular más evento único, nombre, etapa, día, consentimiento (texto, versión, fecha, IP y origen),
    UTM, clave, estado, `ultima_actividad`, `interes_mensaje_id`, motivo y fechas;
  - `interes_mensaje`: celular, cuenta, eventos, plantilla o tipo, resultado, motivo y fechas.
- [ ] T002 `PUT /api/interesados` y `DELETE /api/interesados/{clave}` (`InteresadosController`, público como el
  intake):
  - validación de casilla, celular y evento;
  - `DATOS` sin día va al primer evento con días abiertos de la campaña;
  - límites por IP y por celular, con 429;
  - la etapa nunca baja;
  - la auditoría `INTERESADO_GUARDADO` y `INTERESADO_RETIRADO` sin datos personales en claro.
- [ ] T003 Consentimiento de la landing `2026-11-v1`, que `ConfigDelRegistro` pasa a la landing. Al inscribirse por el
  intake o por chat, el interesado de ese celular y evento pasa a `INSCRITO`.

## Fase 2: CRM, decisión y envío (AC-03 a AC-07, AC-09, AC-10, AC-13, AC-14)

- [ ] T004 `ProgramadorInteresados` (`@Scheduled`, cada minuto, sin solaparse) y las reglas 1 a 9:
  - toma a las personas sin actividad desde hace el plazo;
  - descarta lo inscrito, vencido, ya ofrecido o con BAJA;
  - junta por número (spec 025);
  - aplica el tope de un mensaje cada 24 h por número;
  - elige la plantilla (`interes_evento_dia` solo con un único evento en `DIA`) y las variables (hasta 3 nombres y
    «o N eventos más»);
  - arma el `texto_normal`.
- [ ] T005 `InteresConversacion`: cliente de `POST /v1/interes`, más su falso en `dev`. Guarda el resultado
  (`PLANTILLA`, `MENSAJE`, `OMITIDO_YA_CONVERSA`, `SUPRIMIDO` o `RECHAZADO`) y el motivo, y reintenta hasta 2 h.
- [ ] T006 IT en H2: un evento de pago, uno gratuito, dos del mismo número, dos de números distintos, inscrito en uno,
  BAJA, reinicio del plazo, tope de 24 h y nunca dos veces el mismo evento.

## Fase 3: bot (AC-03 a AC-05, AC-11, AC-12, AC-14)

- [ ] T007 Migración `029_interes.sql` con la tabla `oferta_interes`.
- [ ] T008 `POST /v1/interes`:
  - **BAJA:** responde `SUPRIMIDO`;
  - **sin entrante en 24 h:** plantilla con payloads `INTERES_SI:` e `INTERES_NO:`, como envío comercial, con
    calendario y topes;
  - **con entrante, bot atendiendo, sin recorrido abierto ni pausa por celular:** el `texto_normal` como interactivo con
    los mismos botones;
  - **si no:** `OMITIDO_YA_CONVERSA`.

  Es idempotente por `interes_mensaje_id`.
- [ ] T009 Respuesta:
  - **`INTERES_SI` con un evento:** empieza el recorrido de su campaña, como `(c:código)`, y saluda por el nombre;
  - **con varios:** muestra una lista interactiva con el nombre, el día y el precio o «Gratis»; la elección lleva al
    recorrido de ese evento;
  - **`INTERES_NO`:** la respuesta corta;
  - **en ambos casos:** el evento `interes.respuesta` va a la cola de integración del CRM;
  - **texto libre:** la IA tiene los eventos ofrecidos como contexto.
- [ ] T010 Pruebas del bot (pago y gratis, uno y varios eventos, ventana abierta, recorrido abierto, BAJA). El contrato
  se copia a `contracts/openapi-conversation.yaml`.

## Fase 4: CRM, respuesta

- [ ] T011 Recibe `interes.respuesta`: `NO` marca `DESCARTADO` y `SI` deja `OFRECIDO`. Con IT, y el contrato se copia a
  `contracts/openapi-crm.yaml`.

## Fase 5: guion de la landing (AC-01, AC-02)

- [ ] T012 `registro.ts`:
  - con nombre, celular válido y casilla, después de 1,5 s, `PUT /api/interesados` con la etapa (`DIA` si eligió
    sesión);
  - guarda la `clave` en `sessionStorage`;
  - al desmarcar, `DELETE`;
  - si existe `window.fbq`, `fbq('track','Lead')` una sola vez;
  - un error de red no rompe el formulario ni el registro.

  Con pruebas en `ng test`.

## Fase 6: cierre

- [ ] T013 E2E HTTP (`probar_integracion_crm.py interesados`): AC-03 a AC-13, con evento de pago, gratuito, dos del
  mismo número y dos de números distintos.
- [ ] T014 Playwright `tests/interesados.spec.ts`, sobre una landing de prueba con dos días.
- [ ] T015 Evals de DeepSeek (`evals/escenarios-interes.json`).
- [ ] T016 Suites completas: `./mvnw verify` (H2), `uv run pytest`, `ng test` y Ruff.
