# Implementation Plan: Exportar a Excel los números que le escribieron al bot

**Branch**: `024-exportar-contactos-bot` | **Date**: 2026-10-29 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/Draft/024-exportar-contactos-bot/spec.md`

## Summary

El equipo descarga desde Conversaciones un `.xlsx` con **Número** y **Nombre** de quienes le escribieron al bot de
WhatsApp, de todos los chats o de un evento. Se reparte así:

- **Bot:** agrega `GET /v1/contactos` (una fila por número, solo WhatsApp, nunca postulantes) y empieza a guardar el nombre
  de perfil de WhatsApp que Meta manda en cada webhook.
- **CRM:** pide la lista al bot y, si se eligió un evento, la cruza con sus inscripciones, atribuciones y recorridos.
  Elige el mejor nombre, escribe el Excel en streaming con fastexcel y deja una fila en `auditoria`.
- **Consola:** suma el botón y el panel, y reutiliza el patrón de descarga de campañas.

## Technical Context

**Language/Version**:
- CRM: Java 25 con Spring Boot 4.1.1.
- Bot: Python 3.12 con FastAPI y psycopg.
- Consola: Angular, según `crm-ui/package.json`.

**Primary Dependencies**: nueva `org.dhatim:fastexcel` 0.19.0 en `pom.xml` (R7). En el bot y la consola no se agrega nada.

**Storage**:
- PostgreSQL del bot: `identidad_canal.evidencia` ya existe, así que no hay migración.
- PostgreSQL del CRM: lectura de `asistente`, `conversacion_atribucion`, `recorrido_persona` y `campana`, más una
  inserción en `auditoria`. Tampoco hay migración.

**Testing**:
- `uv run pytest` (bot, base 15434).
- `./mvnw verify` (CRM, en **H2**, como el CI, y además con 15435).
- `ng test` y Playwright headless (consola).
- E2E HTTP bot↔CRM, con un evento de pago y uno gratuito.

**Target Platform**: Linux en EC2 (docker compose), consola web de escritorio y celular.

**Project Type**: servicio web, con dos backends y un frontend.

**Performance Goals**: 5000 chats exportados en menos de 10 s (AC-10).

**Constraints**:
- No tocar postulantes. La consulta nueva los excluye siempre.
- Nunca usar los puertos 5433, 5434, 8080 ni 4200.
- No se registran datos personales en los logs ni en la auditoría.
- No cambiar recorridos ni mensajes del bot.

**Scale/Scope**: miles de personas por cuenta, 2 columnas, 1 hoja, sin filtros extra.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principio | Cumple | Cómo |
|---|---|---|
| I. Consentimiento previo | ✅ | Solo es una descarga y no envía nada. La spec dice que el archivo no autoriza escribirle a nadie. |
| II. Baja irreversible | ✅ | No envía nada. Quien pidió BAJA aparece porque sí escribió, pero el archivo no habilita envíos. |
| III. QR sin datos | ✅ | No aplica. |
| IV. Puerta sin internet | ✅ | No aplica. |
| V. Autoridad explícita | ✅ | Quién escribió lo dice el bot (`/v1/contactos`) y la relación con el evento la dice el CRM. Se integran por contrato y el bot no lee tablas del CRM. |
| VI. No romper producción | ✅ | `/api/intake` no cambia. No hay migraciones. El campo nuevo de `Entrada` es opcional y un `contacts` inválido no rompe el ingreso. No se despliega un día de evento. |
| VII. Autonomía acotada | ✅ | Sin IA: todo es código determinista. |
| VIII. Independencia del bot | ✅ | El bot sigue igual sin CRM. Si el bot no responde, la consola muestra 503 y no entrega un archivo a medias. |
| Stack: OpenAPI | ✅ | El contrato propuesto está en `contracts/` y se copia a `contracts/openapi-*.yaml` en el mismo cambio. |
| Stack: auditoría | ✅ | Cada descarga queda en `auditoria` (solo inserción). Es una lectura idempotente. |
| Stack: español | ✅ | Código de dominio, textos y docs en español de Perú. |
| Flujo: verify / ng test / pytest | ✅ | Los tres están en el quickstart. |

**Resultado:** pasa sin violaciones. Se revisó de nuevo después del diseño (Fase 1) y sigue igual.

## Project Structure

### Documentation (this feature)

```text
specs/Draft/024-exportar-contactos-bot/
├── spec.md
├── plan.md              # este archivo
├── research.md          # R1–R10
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── conversation-contactos.yaml    # GET /v1/contactos (bot)
│   └── crm-exportar-contactos.yaml    # GET /api/bandeja/contactos/excel (CRM)
├── checklists/requirements.md
└── tasks.md             # lo crea /speckit-tasks
```

### Source Code (repository root)

```text
conversation-service/
├── src/renaser_conversacion/
│   ├── api/webhook.py                  # interpretar(): lee value.contacts → Entrada.nombre_perfil
│   ├── api/contactos.py                # NUEVO: GET /v1/contactos (chat:read)
│   ├── dominio/modelos.py              # Entrada.nombre_perfil opcional
│   ├── dominio/contactos.py            # NUEVO: consulta agrupada por número, cursor, sin postulantes
│   └── infraestructura/postgres.py     # al ingresar, guarda evidencia.nombre si cambió (reutiliza nombre_publico)
└── tests/
    ├── unit/test_webhook_contactos.py
    └── integration/test_contactos.py

src/main/java/com/renaser/crm/renaser_crm/
├── conversationclient/BandejaConversacion.java   # + contactos(cursor): página de /v1/contactos
├── api/ExportarContactosController.java          # NUEVO: GET /api/bandeja/contactos/excel
└── conversaciones/exportar/                       # NUEVO
    ├── ContactosDelEvento.java                    # unión asistente + atribución APLICADO + recorrido (SQL apto para H2)
    ├── ExportadorContactos.java                   # cruce, prioridad de nombre, auditoría
    └── ExcelContactos.java                        # fastexcel: hoja «Contactos», celdas texto, apóstrofo anti-fórmula
src/test/java/.../conversaciones/exportar/          # IT del endpoint con el bot falso + lectura del .xlsx

crm-ui/src/app/
├── core/conversaciones/bandeja-api.ts             # + exportarContactos(eventoId?) → blob | vacío
└── features/conversations/
    ├── conversation-list.ts                       # botón «Exportar a Excel»
    └── exportar-contactos.ts                      # NUEVO: panel (Todos los chats | evento) + Descargar + avisos

contracts/openapi-conversation.yaml, contracts/openapi-crm.yaml   # se copian los contratos propuestos
deploy/crm.caddy                                                  # sin cambios: /api/bandeja* ya protegido
```

**Structure Decision**: se usan los tres proyectos que ya existen (bot, CRM y consola) y no se crea ninguno. El Excel se
genera en el CRM porque ahí están el evento, las inscripciones y el patrón de descarga, y así los números no viajan como
JSON al navegador.

## Fases de implementación (para `/speckit-tasks`)

Hay un commit por pieza terminada.

1. **Bot, nombre de perfil:** `interpretar` y `Entrada.nombre_perfil`; se guarda en `evidencia.nombre`, con tests.
2. **Bot, `/v1/contactos`:** consulta, cursor y scope, con tests, y el contrato copiado a `openapi-conversation.yaml`.
3. **CRM, cliente:** `BandejaConversacion.contactos` más el falso del perfil `dev`.
4. **CRM, exportador:**
   - relación con el evento, prioridad de nombre, fastexcel y auditoría;
   - IT en H2;
   - contrato copiado a `openapi-crm.yaml`.
5. **Consola:** panel, descarga y avisos, con `ng test`.
6. **E2E y rendimiento:** HTTP bot↔CRM con pago y gratis, Playwright y la carga de 5000 personas.

## Complexity Tracking

Sin violaciones de la constitución: no hace falta justificar nada.
