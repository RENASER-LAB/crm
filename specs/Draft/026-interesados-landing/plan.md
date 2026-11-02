# Implementation Plan: el bot le escribe a quien dejó sus datos en la landing

**Branch**: `026-interesados-landing`, que sale de `025-varios-numeros-whatsapp` | **Date**: 2026-11-02 | **Spec**:
[spec.md](spec.md)

## Summary

| Pieza | Qué hace |
|---|---|
| **Guion de la landing** (`crm-ui/src/landing/registro.ts`) | Con nombre, celular válido y casilla marcada, informa el evento y la etapa con `PUT /api/interesados`, 1,5 s después de que la persona deja de escribir. Guarda la `clave` que devuelve el CRM en `sessionStorage` y la usa para retirar al desmarcar (`DELETE /api/interesados/{clave}`). |
| **CRM, nuevo módulo `interesados`** | Guarda una fila por celular y evento, con su etapa y su consentimiento. Un programador revisa cada minuto a las personas cuya última actividad pasó el plazo, aplica las reglas 1 a 9, junta por número los eventos que siguen pendientes y pide **un** mensaje al bot por número (`POST /v1/interes`). Recibe del bot la respuesta de la persona. |
| **Bot** | `POST /v1/interes` decide qué sale: plantilla (con el calendario comercial), mensaje normal dentro de la ventana, o nada si ya está en un recorrido o con una persona. Guarda la oferta. Con `INTERES_SI:<oferta>` inscribe directo o muestra la lista; con `INTERES_NO:<oferta>` responde corto. En ambos casos avisa al CRM por la cola ordenada de integración. |

## Technical Context

- **Stack:** el de siempre (CRM Java 25 / Spring Boot 4.1.1; bot Python 3.12 / FastAPI; guion en TypeScript). No se
  agregan dependencias.
- **Storage:**
  - CRM: migración `V52__interesados.sql`, con las tablas `interesado` e `interes_mensaje`;
  - bot: migración `029_interes.sql`, con la tabla `oferta_interes` (conversación, cuenta, `interes_mensaje_id`,
    eventos con su código, nombre, día, precio y etapa, y estado).
- **Testing:**
  - `./mvnw verify` (H2), `uv run pytest` (15434) y `ng test`, que incluye `registro.ts`;
  - E2E HTTP bot ↔ CRM (pago y gratis, varios eventos y dos números);
  - Playwright sobre una landing de prueba con dos días;
  - evals de DeepSeek.
- **Constraints:**
  - el principio I exige el consentimiento `2026-11-v1`, y el II, revisar la BAJA en el CRM y en el bot;
  - `/api/intake` no cambia;
  - postulantes no se tocan;
  - nunca los puertos 5433, 5434, 8080 ni 4200;
  - ningún dato personal en los logs.

## Constitution Check

| Principio | Cumple | Cómo |
|---|---|---|
| I | ✅ | Solo se guarda con la casilla marcada y el texto versionado, con fecha, IP y origen. |
| II | ✅ | La BAJA se revisa en el CRM antes de pedir el envío y en el bot antes de enviar. |
| V | ✅ | El CRM es dueño de los interesados y de qué eventos ofrecer. El bot es dueño de la conversación y decide plantilla, mensaje o nada, y envía. Se integran por contrato (`/v1/interes` y la cola de integración). |
| VI | ✅ | Migraciones aditivas, intake intacto y el canal falso en `dev`. |
| VII | ✅ | Todas las reglas son deterministas. La IA solo atiende el texto libre después del mensaje. |
| Stack | ✅ | Contratos en `contracts/`, auditoría `INTERESADO_*`, UUIDv7 y español. |

## Contratos (resumen; detalle en `contracts/`)

**`PUT /api/interesados`** (CRM, público, con límites por IP y celular)
- Cuerpo: `{eventoSlug, nombre, telefono, etapa: DATOS|DIA, dia?, consentimiento:{aceptado:true, textoVersion,
  textoAceptado}, origen:{utm…, campana?}, clave?}`.
- Respuesta 202: `{clave}`. Errores: 422 si falta la casilla, el celular es inválido o el evento no existe; 429 por
  los límites.
- Una etapa `DATOS` sin día se asocia a la campaña de la landing: su primer evento con días abiertos.
- `DELETE /api/interesados/{clave}` retira todo lo de esa clave que aún no se ofreció.

**`POST /v1/interes`** (bot; scope `channel:send`; `Idempotency-Key` = `interes_mensaje.id`)

Cuerpo:

```json
{
  "account_id": "…",
  "interlocutor": "519…",
  "nombre": "Ana",
  "interes_mensaje_id": "…",
  "eventos": [
    {"evento_id": "…", "campana_codigo": "…", "nombre": "…", "dia": "sáb 15/11 18:00", "precio": "S/ 30.00", "etapa": "DIA"}
  ],
  "plantilla": {"name": "interes_evento_dia", "language": "es", "variables": {"1": "Ana", "2": "…", "3": "…"}},
  "texto_normal": "…"
}
```

`precio` es `null` si el evento es gratuito.

Respuesta 200: `{resultado: PLANTILLA | MENSAJE | OMITIDO_YA_CONVERSA | SUPRIMIDO | RECHAZADO, motivo?, envio_id?}`.
La plantilla lleva los botones con los payloads `INTERES_SI:<oferta_id>` e `INTERES_NO:<oferta_id>`.

**Del bot al CRM** (cola ordenada de integración, como las atribuciones)
- Evento `interes.respuesta`: `{interes_mensaje_id, respuesta: SI|NO, evento_id?}`.
- El CRM marca `DESCARTADO` con `NO`. Con `SI` deja `OFRECIDO`; la inscripción llega como siempre y pasa a `INSCRITO`.

## Project Structure

```text
crm-ui/src/landing/registro.ts (+ spec)                       # interés mientras escribe, retiro, fbq('track','Lead')
src/main/resources/db/migration/V52__interesados.sql
src/main/java/.../interesados/                                # Interesado, InteresMensaje, ServicioInteresados,
                                                              #   ProgramadorInteresados (@Scheduled), ReglasDeInteres
src/main/java/.../api/InteresadosController.java              # PUT/DELETE /api/interesados (público, límites)
src/main/java/.../intake/ (consentimiento de la landing 2026-11-v1; IntakeService → INSCRITO)
src/main/java/.../conversationclient/InteresConversacion.java # cliente de /v1/interes (+ falso en dev)
src/main/java/.../conversationclient/ (recepción de interes.respuesta en la integración)
conversation-service/migrations/029_interes.sql
conversation-service/src/renaser_conversacion/
├── api/interes.py, dominio/interes.py      # decide plantilla, mensaje o nada; guarda la oferta
├── dominio/operaciones.py (opcion_elegida) # INTERES_SI: e INTERES_NO:
├── workers/turnos.py, dominio/recorridos.py, dominio/menu.py   # un evento → recorrido; varios → lista con precio o «Gratis»
└── integración al CRM: interes.respuesta
contracts/openapi-crm.yaml, contracts/openapi-conversation.yaml
e2e: tools/probar_integracion_crm.py (modo interesados), e2e/playwright/tests/interesados.spec.ts, evals/escenarios-interes.json
```

## Fases (un commit por pieza)

1. **CRM, captura:** V52, `PUT` y `DELETE /api/interesados` con límites, el consentimiento `2026-11-v1` (que
   `ConfigDelRegistro` pasa a la landing) y el paso a `INSCRITO` desde el intake y desde la inscripción por chat.
2. **CRM, decisión:**
   - el programador y las reglas 1 a 9;
   - junta por número y con el tope de 24 h;
   - arma las variables y el `texto_normal`;
   - cliente de `/v1/interes` y su falso;
   - estados, reintento hasta 2 h y auditoría.
3. **Bot, envío:** migración 029 y `/v1/interes` (plantilla con calendario comercial, mensaje normal o nada; BAJA).
4. **Bot, respuesta:** `INTERES_SI` (un evento lleva al recorrido; varios, a la lista y luego al recorrido),
   `INTERES_NO` y el aviso `interes.respuesta` al CRM.
5. **CRM, respuesta:** recibe `interes.respuesta`.
6. **Guion de la landing:** interés mientras escribe, retiro y pixel.
7. **Cierre:** E2E, Playwright, evals y suites completas.
