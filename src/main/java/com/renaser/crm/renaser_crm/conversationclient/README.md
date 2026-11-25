# conversationclient

El cliente del bot de WhatsApp (`conversation-service`): el CRM le habla por HTTP y por el feed de SQL.

- `web/` (spec 027, antes en `api/`): `NumerosWhatsAppController` (`/api/admin/numeros-whatsapp`) e
  `IntegracionConversacionController` con sus errores (`IntegracionConversacionErrores`).
- `web/FlujosController` (spec 039, R4): puente hacia los flujos del recorrido que calcula y ejecuta el bot
  (`/api/admin/campanas/{id}/recorrido/flujos/{flujo}/simulacion|ejecuciones` y `/recorrido/personas`). Vuelve a armar cada
  respuesta en `camelCase`, el teléfono llega enmascarado y la credencial nunca sale; «ejecutar» queda auditado.

## Agente con IA (spec 041)

- `IntegracionAgenteController`: `personas/perfil`, `calificacion`, `etapa` y `entrada` (scope `crm:agente:write`; lo resuelve el módulo `agente` por el puerto `AgenteParaElBot`).
- `FactsDeMarca`: `facts.agente`, `agente_solo_tras_evento` (solo si es `false`) y los documentos `doc:<id>`; una marca sin agente publica lo de antes.
- `NumerosWhatsAppController`: `agenteIa`, `agenteEsperaS` (3 a 15), `agenteTopeDia` (1 a 100) y `agenteInstrucciones` (hasta 3000); pide `RENASER_AGENTE_ENCENDER_PERMITIDO=true`, salvo para apagar.
- `HistorialDePersona`: mezcla las acciones del agente (`GET /v1/agente/acciones`) por hora; `EstadoDelAgente` + `EstadoAgenteController`: `GET /api/admin/agente/estado`, sin secretos y sin 5xx.
