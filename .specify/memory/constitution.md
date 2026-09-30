<!--
Sync Impact Report
- Version: plantilla sin llenar → 1.0.0 (primera constitución en .specify/)
- Principios: I–V vienen de docs/07-speckit.md (14/09/2026); VI y VII son nuevos.
- Secciones añadidas: Restricciones del stack, Flujo de trabajo, Governance.
- Secciones retiradas: ninguna.
- TODO: ninguno.
-->
# RENASER CRM Constitution

## Core Principles

### I. Consentimiento previo

Nadie recibe un mensaje sin haberlo aceptado de forma explícita. De cada aceptación se guardan la
hora, la IP, el texto exacto aceptado y la versión de la política. Un registro sin su fila de
consentimiento es un bug crítico, no un caso borde.

### II. Baja irreversible

«BAJA» detiene todo envío futuro para siempre, aunque la persona vuelva a registrarse, y cancela
en cascada todo lo que estaba pendiente.

### III. Cero datos personales en el QR

El token es opaco y va firmado con Ed25519. El nombre y el teléfono se resuelven en el servidor al
validar. Un QR es texto que cualquiera puede leer.

### IV. La puerta funciona sin internet

El escáner valida la firma en el propio dispositivo y encola los escaneos. Depender de la red en
la puerta es un defecto de diseño.

### V. El CRM es la fuente de verdad

Las fechas, horas, sedes, textos y horarios de envío se configuran fuera del código y el CRM es
quien manda. Ninguna landing, campaña ni mensaje MUST mostrar una fecha u hora que el evento del
CRM no respalde. Lo que se escribe a mano en un HTML se valida contra el CRM antes de publicarse.

### VI. No romper producción

- `POST /api/intake` y el texto `Hola, quiero mi entrada (<slug>)` son contrato. Solo se amplían
  con campos opcionales y cada cambio lleva su test de contrato.
- Las migraciones de Flyway son solo aditivas y siempre van después de un respaldo.
- Nada se despliega el día de un evento, salvo arreglos que bloqueen la puerta.
- Cada puerto externo (WhatsAppGateway, TicketSigner, almacenamiento de archivos, agente) tiene
  una implementación falsa activa en el perfil `dev`.

### VII. La IA propone, una persona decide

Ningún agente publica, envía ni cambia datos de producción por su cuenta. Lo que un agente detecta
bloquea la acción hasta que una persona lo corrige o lo descarta, y el descarte queda en la
auditoría con quién lo hizo y por qué. Si el agente no está disponible, la acción se permite con
un aviso visible, pero nunca en silencio.

## Restricciones del stack

- Backend: Java 21, Spring Boot, PostgreSQL con Flyway. Consola y landing en Angular. Agente en
  `agent-service` (Python, LangGraph, DeepSeek) y trazas en LangSmith.
- Mensajería: WhatsApp Cloud API por HTTP directo, sin SDK de terceros.
- Los identificadores nuevos son UUIDv7 (ordenables por tiempo). Los que ya existen como UUIDv4
  se quedan como están.
- Cada endpoint nuevo o modificado se refleja en `contracts/openapi-crm.yaml` o
  `contracts/openapi-agent.yaml` en el mismo cambio.
- Toda operación que toque a un asistente, un evento o una campaña es idempotente y deja rastro en
  una auditoría de solo inserción.
- El código de dominio, los mensajes y la documentación se escriben en español.

## Flujo de trabajo

- Cada paquete tiene un único dueño: P1 canal y agenda, P2 dominio, P3 consola y landing,
  P4 agente.
- Orden de Spec Kit: constitution → specify → plan → tasks → implement, una tarea a la vez y
  revisada.
- No se publica si falla alguno de estos: `./mvnw verify`, `ng test` o `uv run pytest`.
- Cada commit sigue Conventional Commits y va sin líneas de atribución.
- Al cerrar cada sesión de agent-service se actualiza `docs/bitacora.md`.

## Governance

Esta constitución está por encima de cualquier otra práctica del repo. Para enmendarla hace falta
un PR que la modifique, explique el motivo y suba la versión: MAJOR si quita o redefine un
principio, MINOR si agrega uno o lo amplía, PATCH si solo aclara la redacción. En cada revisión
de un plan (`/speckit-plan`) se ejecuta el Constitution Check contra estos principios. Cualquier
violación se justifica en la tabla de complejidad del plan o no entra.

**Version**: 1.0.0 | **Ratified**: 2026-09-14 | **Last Amended**: 2026-09-30
