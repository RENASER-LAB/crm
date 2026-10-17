# Implementation Plan: Flujos por campaña en el bot

**Branch**: `012-flujos-por-campana` | **Date**: 2026-10-15 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/012-flujos-por-campana/spec.md`

## Summary

Cada campaña puede tener una **conversación propia** en el bot: pasos con mensajes y botones aprobados en el
CRM, elegidos por el código `(c:código)`. El **CRM** guarda el flujo, lo edita en la consola (sección
«Conversación del bot» de la campaña y renglón en «Lista para publicar», desde plantillas gratuito/pagado) y
publica **versiones inmutables** por el feed de publicaciones (tipo nuevo `RECORRIDO`). El **bot** guarda cada
versión que recibe, ejecuta un **recorrido** por conversación (uno solo abierto; cambiar de campaña cierra el
anterior; volver retoma) con un motor determinista; la IA solo **elige una opción** del paso o del «¿Sobre cuál
evento?». Los estados canónicos «duros» (inscripción, pago confirmado por Hotmart, check-in) solo los fijan
hechos del CRM leídos por `/registros` y `/asistencias`. El **calendario de contacto por persona** (horario,
topes entre campañas, transaccional antes que comercial, motivo de lo suprimido) entra en la política de envío
del bot, el único despachador. La evaluación gana una **rúbrica de 10 criterios** con vetos deterministas y
juez con modelo limitado a 50 escenarios. Detalle de decisiones en [research.md](research.md).

## Technical Context

**Language/Version**: Java 25 (Spring Boot 4.1.1) · TypeScript/Angular (`crm-ui`) · Python 3.12 (FastAPI,
`conversation-service`)

**Primary Dependencies**: Spring Web/JdbcClient/Flyway; Angular signals; FastAPI + psycopg; PydanticAI ya usado
por `MotorPydantic` (modo cerrado de elección); validación de JSON Schema en Java (dependencia ya presente o
validación manual equivalente, ver T004)

**Storage**: PostgreSQL. CRM: `V38__recorridos_campana.sql`. Bot: `019_recorridos.sql`. Ambas solo aditivas
(verificado: últimas V37 y 018)

**Testing**: `./mvnw verify` · `npm --prefix crm-ui test` · `uv run pytest` · 112 escenarios con motor falso
(no-regresión) · suite nueva `evals/escenarios-recorridos.json` (≈ 30) con rúbrica; con modelo solo bajo pedido
y `--max 50`

**Target Platform**: EC2 (Docker Compose + Caddy); consola en laptop de 1366 px

**Project Type**: aplicación web (CRM Spring + consola Angular + bot Python)

**Performance Goals**: el bot usa una versión publicada en ≤ 60 s (intervalo del worker de conocimiento); la
elección de opción por IA no agrega más de una llamada al modelo por turno (y ninguna si la persona toca un
botón)

**Constraints**: la IA no redacta texto de flujo; un solo recorrido abierto por conversación; versiones
inmutables; BAJA, toma humana y ventana de 24 h por encima del flujo; sin CRM el bot sigue con lo recibido;
puerto falso en `dev` para todo cliente nuevo; sin pantalla nueva; reglas de interacción R13 de la spec 011

**Scale/Scope**: decenas de campañas activas, ≤ 12 pasos por flujo, miles de conversaciones; 2 tipos de
recorrido

## Constitution Check

*GATE: antes de Phase 0 y de nuevo después de Phase 1.*

| Principio | Cómo se cumple | Estado |
|---|---|---|
| I. Consentimiento | INSCRIBIR reutiliza `operaciones.py`, que ya exige y guarda consentimiento; los envíos proactivos siguen pidiendo autorización por finalidad; el calendario solo **restringe** | ✅ |
| II. Baja irreversible | BAJA cierra el recorrido (`BAJA`) y es el primer filtro del calendario para toda campaña | ✅ |
| III/IV. QR y puerta | No se tocan; `CHECKIN` se lee de `/asistencias` | ✅ |
| V. Autoridad | CRM: campaña, flujo, textos, versiones, inscripción, pago. Bot: ejecución, historial, política de envío (calendario). Integración por feed (`RECORRIDO`), `/registros`, `/asistencias` y sobre `recorrido.cambio`; proyección del CRM sin autoridad. Textos validados contra los datos de la campaña antes de publicar; marcadores llenados con `facts` vigentes | ✅ |
| VI. No romper producción | Migraciones V38 y 019 aditivas; campos nuevos opcionales en `SolicitudEnvio`, `ResultadoEnvio` y registros; campaña sin flujo = comportamiento actual; el proxy del calendario usa `BandejaFalsa` en `dev` y el feed ya tiene su falso; contrato `intake` intacto | ✅ |
| VII. Autonomía acotada | La IA solo clasifica en opciones cerradas o `NINGUNA`; efectos por código; fallo de IA → repetir el paso (respaldo aprobado); publicación y vuelta atrás con actor y motivo | ✅ |
| VIII. Independencia | El bot conserva versiones localmente y atiende sin CRM; acciones que requieren CRM quedan pendientes; nada se pierde | ✅ |
| Stack | UUIDv7; OpenAPI actualizado en el mismo cambio (`openapi-crm.yaml`, `openapi-conversation.yaml`, `openapi-chatbot-integration.yaml`); auditoría de solo inserción; español | ✅ |
| Flujo de trabajo | Conventional Commits sin atribución; `conversation-service/` es del frente de chatbots (revisión de Kuchao); CRM y consola, Andy | ✅ (anotar en el PR) |

**Re-check post-diseño**: sin violaciones; [Complexity Tracking](#complexity-tracking) vacío salvo la nota del
calendario.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/012-flujos-por-campana/
├── plan.md · research.md · data-model.md · quickstart.md · tasks.md
├── checklists/requirements.md
└── contracts/
    ├── recorridos-crm.yaml              # rutas de consola, proyección y proxy (propuesto)
    ├── recorridos-bot.yaml              # calendario, envíos, feed RECORRIDO, sobre (propuesto)
    └── recorrido-definicion.schema.json # forma del flujo
```

### Source Code (repository root)

```text
src/main/resources/db/migration/V38__recorridos_campana.sql
src/main/resources/recorridos/{gratuito,pagado}.json          # plantillas
src/main/java/com/renaser/crm/renaser_crm/
├── recorridos/            # NUEVO: RecorridoFlujo, Versiones, ValidadorRecorrido, Plantillas, ProyeccionRecorridos
├── api/RecorridosAdminController.java                         # NUEVO
├── conversationclient/PublicacionesConversacion.java          # + tipo RECORRIDO
├── conversationclient/RecorridosConversacion.java             # NUEVO: recibe recorrido.cambio
├── api/IntegracionConversacionController.java                 # + POST /recorridos; registros con pago_confirmado
├── api/BandejaController.java                                 # + /api/bandeja/calendario*
└── pagos/…                                                    # lectura de compra_hotmart para pago_confirmado
crm-ui/src/app/
├── features/campanas/conversacion-bot/   # NUEVO componente montado en campanas-evento.ts
├── features/campanas/lista-publicar.ts   # + renglón
├── features/contactos/contacto-ficha.ts  # + recorridos y envíos suprimidos
├── features/settings/                    # + tarjeta Calendario de contacto
└── core/recorridos/                      # NUEVO cliente
conversation-service/
├── migrations/019_recorridos.sql
├── src/renaser_conversacion/dominio/{recorridos.py,calendario.py}   # NUEVOS
├── src/renaser_conversacion/dominio/{politica.py,envios_crm.py,publicaciones.py,contratos.py}
├── src/renaser_conversacion/workers/{turnos.py,recorridos.py(NUEVO),atribuciones.py}
├── src/renaser_conversacion/agentes/coordinador.py              # modo cerrado elegir_opcion
├── src/renaser_conversacion/api/{calendario.py,recorridos.py}   # NUEVOS
├── evals/{rubrica.py,escenarios-recorridos.json}                # NUEVOS
└── tools/escenarios_whatsapp.py                                 # --archivo --rubrica --max
```

**Structure Decision**: se mantiene la estructura actual; el código nuevo se agrupa por concepto
(`recorridos/` en Java, `dominio/recorridos.py` y `dominio/calendario.py` en el bot,
`features/campanas/conversacion-bot/` en la consola). Término de código: **recorrido** (para no confundir con
WhatsApp Flows, `dominio/flujos.py`, ni con `flujo-mensajes.ts`).

## Complexity Tracking

| Decisión | Por qué hace falta | Alternativa más simple descartada porque |
|---|---|---|
| Calendario en el bot y no en `ReglasSupresion` del CRM | Es el único que ve todos los envíos proactivos (CRM y bot) | En el CRM no vería los recordatorios del propio bot y duplicaría la política de envío |
| Copia local de versiones en el bot | Conversaciones en curso con su versión y atención sin CRM (VIII) | Leer solo la última del feed rompe FR-016 |
