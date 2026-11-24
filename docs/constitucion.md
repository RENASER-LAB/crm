<!--
Sync Impact Report
- Version: 3.0.1 → 4.0.0 (MAJOR, 2026-11-24, specs 032 «alta tras baja» y 034 «avisos de EX activados desde
  el portal»): se redefine II. La baja deja de ser irreversible: solo la persona la levanta, escribiendo al bot
  con un enlace de campaña o 24 h después (032), o encendiendo los avisos de WhatsApp en el portal de EX con
  su consentimiento firmado allí (034, alta `PORTAL_EX`). La baja levantada se conserva en `supresion_alta`
  y una BAJA posterior vuelve a cortarlo todo. Los demás principios no cambian.
- Version: 3.0.0 → 3.0.1 (PATCH, 2026-11-11): se retira Spec Kit. La constitución pasa de
  .specify/memory/constitution.md a docs/constitucion.md; el flujo usa specs/plantilla-spec.md y el
  harness. Ningún principio cambia.
- Version: 2.0.1 → 3.0.0 (MAJOR, 2026-10-14, spec 011 «Consola única y fácil de usar»): se redefine VIII.
  Motivo: decisión del dueño del 14/10/2026 de atender con UNA sola consola, la del CRM, y quitar la bandeja
  aparte del bot (su aplicación propia y su puerto). VIII ya no exige «atención humana sin CRM disponible»:
  el bot MUST seguir atendiendo, guardando e historiando sin CRM, y la atención humana se reanuda desde la
  consola cuando el CRM vuelve, sin perder nada (lo que espera a una persona se conserva, vuelve al bot pasado
  su plazo y aparece en la consola al volver). El resto de VIII y los demás principios no cambian.
  Evidencia: specs/Draft/011-consola-unica-facil (research R12, quickstart Q5 / SC-006, checklists/paridad.md 34/34).
  Plantillas: ninguna cambia (.specify/templates/* no citan VIII por su texto). Documentos afectados y ya al
  día: deploy/chatbot-una-base.md, deploy/chatbot-operacion.md, deploy/chatbot-corte-retorno.md (se atiende
  desde la consola; paso de corte para lo tomado en la bandeja aparte). specs/Draft/002-chatbot-independiente/
  queda como histórico: describe la bandeja aparte tal como se construyó entonces.
- 2.0.0 → 2.0.1 (PATCH al fusionar main en new-chatbot el 2026-10-13: trae la 1.0.1 de
  main, que puso Java 25 y el reparto por frentes del 01/10/2026; ningún principio cambia).
- 2.0.0 (2026-10-02), enmienda mayor para el chatbot independiente: I precisa consentimiento por
  finalidad y evidencia disponible; V distingue autoridades de negocio y conversación; VII permite
  atención automática acotada; se añade VIII Independencia comprobada y migración con paridad.
  LangGraph se conserva en rutas heredadas y se excluye del nuevo bot. La nueva separación aplica
  únicamente a los números migrados mediante el procedimiento de corte.
- 1.0.1 (2026-10-07, en main): «Java 21» → «Java 25» y el reparto P1–P4 → el reparto por frentes
  (specs/Draft/003-flyers-de-campana/research.md, R13). La regla de un único dueño por paquete no cambia.
- Documentos que siguen con el dato viejo: README.md (columna «Dueño» con P1–P4),
  docs/20-plan-mejora-crm-y-landings.md y docs/07-speckit.md (registro histórico del 14/09, retirado el 11/11/2026).
- TODO(REPARTO_PAQUETES): no está escrito a qué frente pasa cada paquete fuera de `agent-service/`,
  `whatsapp/` y `conversation-service/` (p. ej. `scheduling/`, `agentclient/`, `crm-ui/`, la landing).
-->
# RENASER CRM Constitution

## Core Principles

### I. Consentimiento previo

Todo envío MUST tener una base de autorización verificable según su finalidad y las reglas del
canal. Responder una consulta iniciada por una persona no concede permiso para campañas futuras
ni para inscribirla. Una inscripción MUST conservar el consentimiento requerido por el trámite:
fecha, texto aceptado, versión y origen; IP solo cuando se obtiene legítimamente en ese canal.
No se inventa la IP del interlocutor de WhatsApp a partir de la IP de Meta.
Un registro sin el consentimiento exigido por su flujo es un bug crítico.

### II. Baja respetada; el alta solo la pide la persona

«BAJA» detiene todo envío futuro y cancela en cascada todo lo que estaba pendiente. Registrarse de
nuevo en una landing, o que un operador o un sistema lo decida, no la levanta. Solo la persona MAY
levantarla, de una de estas formas:

- escribiendo al bot con un enlace de campaña, o 24 h después de la baja (alta `ENLACE_CAMPANA` o
  `ESCRIBIO_DE_NUEVO`);
- encendiendo los avisos de WhatsApp en el portal de EX, con el consentimiento que firma allí: EX lo
  comunica al bot (`POST /v1/ex/vinculaciones` con `ACTIVACION`) o la persona escribe al bot con una
  espera vigente de EX (alta `PORTAL_EX`).

Toda alta MUST conservar la baja que levanta en `supresion_alta` (motivo, procedencia, fecha) y
auditarse; una baja no se borra sin su alta registrada ni se modifica. Tras el alta el número vuelve
a todo (eventos, campañas y postulaciones), y una BAJA posterior lo vuelve a cortar todo.

### III. Cero datos personales en el QR

El token es opaco y va firmado con Ed25519. El nombre y el teléfono se resuelven en el servidor al
validar. Un QR es texto que cualquiera puede leer.

### IV. La puerta funciona sin internet

El escáner valida la firma en el propio dispositivo y encola los escaneos. Depender de la red en
la puerta es un defecto de diseño.

### V. Autoridad explícita de negocio y conversación

El CRM MUST conservar la autoridad de contactos comerciales, eventos, campañas, inscripciones,
asistencias, entradas y agenda de negocio. Fechas, sedes, textos y horarios se configuran fuera
del código. Ninguna landing ni mensaje puede inventar condiciones que su fuente no respalde.
Lo escrito a mano en una landing se valida contra el CRM antes de publicarse.

Para un número migrado, el servicio de conversación MUST ser la autoridad de mensajes, historial,
turnos, observaciones, toma humana y política de envío. Solo existe un despachador activo por
número. El CRM solicita envíos a ese despachador; sus proyecciones no constituyen otra autoridad.
Las publicaciones locales MUST conservar fuente, versión y vigencia. Datos vencidos no se
presentan como confirmación actual. La integración se realiza por contratos, sin acceso directo
del bot a las tablas del CRM.

### VI. No romper producción

- `POST /api/intake` y el texto `Hola, quiero mi entrada (<slug>)` son contrato. Solo se amplían
  con campos opcionales y cada cambio lleva su test de contrato.
- Las migraciones de Flyway son solo aditivas y siempre van después de un respaldo.
- Nada se despliega el día de un evento, salvo arreglos que bloqueen la puerta.
- Cada puerto externo (WhatsAppGateway, TicketSigner, almacenamiento de archivos, agente) tiene
  una implementación falsa activa en el perfil `dev`.

### VII. Autonomía acotada y ejecución verificable

La IA puede redactar respuestas conversacionales y extraer observaciones dentro del alcance
aprobado. Código determinista MUST validar permisos, vigencia, control humano y reglas de canal
antes de producir efectos. La IA no concede autorizaciones ni afirma resultados no confirmados.
Inscribir, confirmar, cancelar o reenviar una entrada requiere petición válida, requisitos del
flujo y confirmación de la autoridad CRM; marcar presencia mantiene su mecanismo de control.

Publicar landings, cambiar conocimiento oficial o iniciar campañas sigue requiriendo la decisión
humana prevista en su flujo. Un fallo de IA MUST derivar o usar un respaldo aprobado; no permite
eludir validaciones deterministas. Las revisiones y descartes conservan actor y motivo.

### VIII. Independencia comprobada y migración con paridad

El nuevo bot MUST iniciar, guardar entradas, mantener historial y seguir atendiendo sin CRM
disponible. La atención humana se hace desde la consola del CRM, que habla con el bot solo por
contrato; si el CRM no responde, nada se pierde: el bot conserva lo que espera a una persona, lo
devuelve al bot pasado su plazo y todo aparece en la consola cuando el CRM vuelve. Fallar una integración no agota los recursos de atención. La independencia
del proceso no se presenta como independencia del servidor si comparten infraestructura.
Los cambios y sus pendientes MUST persistir juntos; recepción y aplicación deduplican y resuelven
conflictos. No se promete entrega exactamente una vez a través de proveedores externos.
Antes del corte MUST probarse la matriz de funciones existentes, reinicios, desconexión del CRM,
recuperación, toma humana y retorno con un único emisor por número.

## Restricciones del stack

- Backend existente: Java 25, Spring Boot 4.1.1, PostgreSQL con Flyway; versiones regidas por
  `pom.xml`. Consola y landing en Angular, según `crm-ui/package.json`.
- Agente heredado: `agent-service` (Python 3.12, FastAPI, LangGraph), conservando sus contratos.
  El nuevo recorrido conversacional usa Python/FastAPI con persistencia propia y no depende de
  LangGraph. PydanticAI es candidato sujeto a prueba de compatibilidad, costo y calidad.
  Las rutas IA que consume el CRM no se eliminan por sustituir el chatbot.
- Mensajería: WhatsApp Cloud API por HTTP directo, sin SDK de terceros.
- Los identificadores nuevos son UUIDv7 (ordenables por tiempo). Los que ya existen como UUIDv4
  se quedan como están.
- Cada endpoint nuevo o modificado se refleja en su OpenAPI de `contracts/` en el mismo cambio:
  CRM, agente heredado o servicio de conversación. Durante diseño se mantiene el contrato
  propuesto en `specs/<feature>/contracts/`, sin presentarlo como implementado.
- Toda operación que toque a un asistente, un evento o una campaña es idempotente y deja rastro en
  una auditoría de solo inserción.
- El código de dominio, los mensajes y la documentación se escriben en español.

## Flujo de trabajo

- Cada paquete tiene un único dueño. Desde el 01/10/2026 el equipo se reparte por frentes: CRM y
  flyers, Andy; chatbots, Kuchao; ManyChat, Edson; landing y videos, N4ND0. `agent-service/` es
  del frente de chatbots, así que lo que lo toque pasa por la revisión de Kuchao; `whatsapp/` es
  de Edson. TODO(REPARTO_PAQUETES): falta escribir a qué frente pasan los demás paquetes.
- Las specs se escriben con la plantilla `specs/plantilla-spec.md` y se implementan con el harness
  (`CLAUDE.md`, `docs/harness-claude-spec.md`); Spec Kit se retiró el 11/11/2026.
- No se publica si falla alguno de estos: `./mvnw verify`, `ng test` o `uv run pytest`.
- Cada commit sigue Conventional Commits y va sin líneas de atribución.
- Al cerrar cada sesión de agent-service se actualiza `docs/bitacora.md`.

## Governance

Esta constitución está por encima de cualquier otra práctica del repo. Para enmendarla hace falta
un PR que la modifique, explique el motivo y suba la versión: MAJOR si quita o redefine un
principio, MINOR si agrega uno o lo amplía, PATCH si solo aclara la redacción. En cada revisión
de una spec se comprueba que respete estos principios. Cualquier violación se justifica en la
spec o no entra.

**Version**: 4.0.0 | **Ratified**: 2026-09-14 | **Last Amended**: 2026-11-24
