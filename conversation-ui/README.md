# Bandeja de atención RENASER

Aplicación Angular independiente del CRM. Usa exclusivamente `/v1` del servicio de conversaciones y la cookie de operador; no consulta Java ni la base de datos del CRM.

```bash
cd conversation-ui
npm ci
npm start
```

Abre `http://127.0.0.1:4201`. El proxy local conecta con `http://127.0.0.1:8010`; el servicio debe estar iniciado con sus migraciones actuales y un operador individual con cuentas y scopes `chat:read`, `chat:assign`, `chat:send`. No se crean usuarios ni se envían mensajes reales desde este proyecto.

```bash
npm run build
npm test
```

La sesión se restaura mediante `GET /v1/sesion`, que devuelve un CSRF nuevo. La cookie permanece HttpOnly; no se guardan credenciales ni mensajes en localStorage. Si se abre otra pestaña y rota el CSRF, recarga la primera antes de efectuar cambios.

Cada cambio usa revisión y UUIDv7 de idempotencia. Ante pérdida de la respuesta se conserva la solicitud original en memoria y se ofrece verificarla con la misma clave. Un resultado de ejecución incierto del canal queda visible y no habilita un reenvío automático. El historial distingue aceptación, entrega y lectura. Los textos de los mensajes se interpolan como texto, sin interpretar HTML.

El envío manual exige una toma efectiva, permiso y evidencia de canal emitida por el servidor; una toma pendiente o ventana vencida bloquea el envío. Después de un cambio de revisión, la pantalla pide actualizar la toma para obtener el estado vigente. Los filtros y la paginación se realizan en la API. La lista no muestra por defecto las conversaciones de postulantes de EX que atiende el bot, salvo las que esperan a una persona (`PENDIENTE_HUMANO` o `TOMADA`); la casilla «Postulantes» muestra solo las de postulantes (`postulantes=solo`). Las métricas no las cuentan.

El paquete y su lockfile son propios; no comparte node_modules ni compilación con `crm-ui`. La compilación produce `dist/conversation-ui/browser`. Para servirla fuera de desarrollo se necesita un proxy del mismo origen para `/v1`, HTTPS y cookies seguras. El trabajo actual se prueba solamente en local.
