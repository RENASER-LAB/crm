# conversationclient

El cliente del bot de WhatsApp (`conversation-service`): el CRM le habla por HTTP y por el feed de SQL.

- `web/` (spec 027, antes en `api/`): `NumerosWhatsAppController` (`/api/admin/numeros-whatsapp`) e
  `IntegracionConversacionController` con sus errores (`IntegracionConversacionErrores`).
- `web/FlujosController` (spec 039, R4): puente hacia los flujos del recorrido que calcula y ejecuta el bot
  (`/api/admin/campanas/{id}/recorrido/flujos/{flujo}/simulacion|ejecuciones` y `/recorrido/personas`). Vuelve a armar cada
  respuesta en `camelCase`, el teléfono llega enmascarado y la credencial nunca sale; «ejecutar» queda auditado.
