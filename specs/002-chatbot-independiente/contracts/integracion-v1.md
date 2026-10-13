# Contratos propuestos v1: conversación y CRM

Estado: implementación parcial. Salud, webhook y `/v1/sesion` están implementados y reflejados
en `contracts/openapi-conversation.yaml`. Las demás rutas `/v1` y el adaptador
`/api/integraciones/conversacion/v1` tienen contrato tipado en
`contracts/openapi-chatbot-integration.yaml`, pero siguen siendo rutas previstas (`planned`)
hasta implementar sus historias, salvo las cinco rutas CRM de identidad, registros, asistencias
y operaciones ya verificadas en `evidencia-operaciones-crm.md`. Sus estados están actualizados
como `implemented`. Formalizar el resto del contrato no implementa sus APIs.
Las rutas `/agent/*` existentes no se modificaron en este incremento.

## Reglas comunes

- JSON UTF-8, fechas RFC3339 UTC, IDs de nuevas operaciones UUIDv7; IDs CRM existentes opacos.
- Transporte TLS. Servicios usan `Authorization: Bearer` opaco rotatorio, con scopes y cuentas.
  Operadores usan sesión individual; escrituras desde navegador exigen CSRF. Nunca credenciales
  Meta/CRM ni token de sesión dentro del prompt.
- Ámbito efectivo es intersección de credencial, cuenta y sujeto autorizado; un ID del cuerpo
  nunca otorga acceso por sí mismo. 401 sin credencial, 403 fuera de ámbito, 404 para recurso
  no visible, 409 conflicto de revisión/idempotencia, 422 negocio inválido, 429 límite, 503 temporal.
- Toda escritura repetible lleva `Idempotency-Key` estable. El receptor compara hash canónico
  del contenido: mismo hash devuelve resultado previo; distinto hash devuelve 409.
- 202 significa guardado/pendiente, nunca inscripción ni entrega confirmadas. GET de resultado
  permite conciliar pérdida de respuesta. 200/201 solo prueban el estado declarado en su cuerpo.
- Errores: `{code, message, correlation_id, retryable, details}` sin secretos ni datos ajenos.
- Listados: `limit` entre 1 y 100, cursor opaco de hasta 2048 caracteres;
  respuesta `{items, next_cursor}`. Las lecturas CRM incluyen `account_id`, incluso las consultas
  de resultado por ID; registros/asistencias exigen además `vinculo_id` y `conversation_id`.
- Compatibilidad: campos nuevos opcionales en v1; cambios incompatibles requieren v2 y transición.

## Sobre de integración

Campos obligatorios: `schema_version=1`, `event_id`, `type`, `origin`, `occurred_at`, `ambito`,
`entity_type`, `entity_id`, `entity_version`, `correlation_id`, `payload`, `payload_hash`.
El hash se calcula sobre payload JSON canónico. `entity_version` es entero creciente.
El receptor conserva resultado por event_id. Orden por entidad; detectar huecos y recuperar
mediante cursor/publicación completa. Ignorar ecos con origen y versión ya aplicados.

```json
{
  "schema_version": 1,
  "event_id": "019a42cc-0000-7000-8000-000000000001",
  "type": "observacion.captada",
  "origin": "conversation-service",
  "occurred_at": "2026-10-02T15:00:00Z",
  "ambito": "renaser",
  "entity_type": "identidad",
  "entity_id": "019a42cc-0000-7000-8000-000000000002",
  "entity_version": 1,
  "correlation_id": "019a42cc-0000-7000-8000-000000000003",
  "payload": {"campo": "nombre", "valor": "Persona de prueba", "sujeto": "interlocutor"},
  "payload_hash": "calculado-sobre-payload-canonico"
}
```

Ejemplo ilustrativo del sobre; la captura real requiere evidencia de mensaje e identidad del
canal, enumeradas abajo. El hash de ejemplo no es una firma ni un digest para ejecutar.

## API del servicio de conversación

| Método/ruta | Entrada y permiso | Resultado |
| --- | --- | --- |
| GET `/webhooks/whatsapp` | Challenge/token de verificación Meta, validación estricta | Challenge solo si token coincide; de otro modo 403 |
| POST `/webhooks/whatsapp` | Bytes originales y HMAC Meta, cuenta conocida, límite 1 MiB | 200 solo tras commit durable del lote, duplicados sin efectos; 503 sin persistencia |
| GET `/health/live` | Lectura pública mínima | Vivo, sin credenciales ni detalles internos |
| GET `/health/ready` | Lectura interna | 200 con BD/migraciones propias listas; CRM ausente es degradación, no caída |
| POST `/v1/sesion` | Login/contraseña individual, rate limit | Cookie de sesión segura + token CSRF; 401 inválida |
| DELETE `/v1/sesion` | Sesión + CSRF | Revoca sesión, 204 |
| GET `/v1/conversaciones` | `chat:read`, filtros atención/cuenta/responsable/cursor | Resúmenes con revisión, último mensaje, pendiente y ventana |
| GET `/v1/conversaciones/{id}/mensajes` | `chat:read`, cuenta/sujeto visibles | Mensajes paginados, procedencia y estados |
| POST `/v1/conversaciones/{id}/atencion` | `chat:assign`, revisión esperada, acción TOMAR/DEVOLVER/CERRAR, responsable permitido | Estado/revisión; 202 toma pendiente con envío incierto, 200 aceptada, 409 carrera |
| POST `/v1/conversaciones/{id}/mensajes` | `chat:send`, revisión, idempotencia, texto o plantilla autorizada | 202 + envio_id y estado; no permite saltarse gate |
| POST `/v1/envios` | `channel:send` de CRM, cuenta, origen, autorización, vigencia, contenido, correlación | 202 durable + envio_id; sin doble llamada Meta |
| GET `/v1/envios/{id}` | `channel:read`, origen/cuenta autorizados | Estado de ejecución y entrega separados, provider_id cuando exista |
| POST `/v1/publicaciones` | `knowledge:publish`, sobre con publicación completa | Estado de aplicación, publicación/revisión; anterior o inválida se rechaza |
| POST `/v1/politicas` | `policy:write`, sobre de baja/autorización/eliminación/pausa de cuenta | Aplicación local y versión confirmadas; nunca revoca baja irreversible |
| GET `/v1/cambios` | `integration:read`, cursor/limit/cuenta | Cambios con cursor durable para reconstruir proyección CRM |
| POST `/v1/seguimientos` | `followup:write`, conversación, responsable, vencimiento, evidencia | Tarea idempotente y estado |
| PATCH `/v1/seguimientos/{id}` | `followup:write`, revisión, responsable/estado/vencimiento | Resultado auditado o 409 |
| GET `/v1/seguimientos` | `followup:read`, cuenta/filtros/cursor | Pendientes y vencidos |
| GET `/v1/metricas` | `metrics:read`, período/cuenta | Conteos, demoras, costos conocidos/desconocidos, conversiones confirmadas |

Usuarios individuales/roles se provisionan por herramienta administrativa fuera del chat.
No se permite autoasignarse rol administrador desde UI. Conocimiento del operador se publica
tras aprobación registrada; `knowledge:publish` no se otorga por defecto a quien responde chats.
La pausa de cuenta detiene respuestas automáticas del bot y conserva entradas; no equivale a
baja global ni cancela por sí sola la agenda. La baja sí prevalece para todo origen de envío.

### Solicitud de envío

Obligatorio: `request_id`, `account_id`, `origin`, `subject_ref`, `content`, `authorization_ref`,
`valid_until`, `correlation_id`. Saliente automático añade `conversation_id` y
`expected_revision`. `content` es una unión discriminada: texto, plantilla (nombre/idioma/variables),
imagen privada, ubicación o interactivo; un campo de cada tipo se valida según contrato Meta.
La autorización enviada es una referencia verificable y versionada, no un booleano generado
por IA. El gate local conoce su ámbito, caducidad, baja y estado de ventana/plantilla.

### Publicación

`source`, `external_entity`, `revision`, `published_at`, `valid_until`, `retired`, `content`,
`approved_by`. Eventos/campañas provienen de CRM; FAQ generales del publicador autorizado.
Retirada es tombstone. Una revisión vieja no reintroduce el contenido retirado.

## API del adaptador CRM

| Método/ruta bajo `/api/integraciones/conversacion/v1` | Entrada y permiso | Resultado |
| --- | --- | --- |
| POST `/observaciones` | `crm:capture`, sobre + identidad de canal verificada + mensaje/evidencia + sujeto + campo/valor + versión base opcional | APLICADA/RECHAZADA/CONFLICTO, IDs y versión; dedup transaccional |
| GET `/observaciones/{event_id}` | `crm:capture:read`, mismo ámbito | Resultado recuperable; 404 aún no aplicado |
| POST `/identidades/resolver` | `crm:identity`, cuenta/interlocutor/evidencia y propósito | Vínculo único o NO_VINCULADA/AMBIGUA; no buscar por nombre parecido |
| GET `/registros` | `crm:records:read`, vínculo verificado y evento | Inscripción, días y estado autorizados, as_of; no datos de terceros |
| GET `/asistencias` | `crm:attendance:read`, mismo control | Presencia verificada y fecha; solo lectura |
| POST `/operaciones` | `crm:operations`, operation_id, tipo permitido, sujeto/vínculo, datos, consentimiento, versión y expires_at | APLICADA con IDs o PENDIENTE/RECHAZADA/CONFLICTO/EXPIRADA |
| GET `/operaciones/{operation_id}` | `crm:operations:read`, mismo ámbito/sujeto | Resultado anterior para reconciliar |
| GET `/publicaciones` | `crm:knowledge:read`, cursor/limit | Catálogo aprobado resuelto desde CRM/vault y retiradas |
| POST `/proyecciones` | `crm:projection`, eventos del bot versionados | Aplicación de mensajes/tareas/resúmenes sin nueva autoridad de conversación |

### Operaciones comerciales admitidas

`INSCRIBIR`, `CONFIRMAR_PARTICIPACION`, `CANCELAR_PARTICIPACION`, `ELEGIR_DIAS`, `REENVIAR_QR`.
No existe `MARCAR_ASISTENCIA` para interlocutor ni operación arbitraria/SQL. Cada una exige
petición explícita, identidad suficiente, ámbito y requisitos del flujo comercial.

- INSCRIBIR valida nombre, evento/días habilitados y consentimiento con evidencia/versionado.
- CONFIRMAR/CANCELAR/ELEGIR_DIAS reutilizan máquina de estados, cierre y reglas existentes.
- REENVIAR_QR mantiene política de invalidación del ticket anterior y confirmación al pedir entrada
  para REGISTRADO donde el recorrido actual lo aplica; probar esa transición explícitamente.
- Si la autoridad no confirma, el bot no dice «listo, inscrito». Antes de ejecutar diferidos
  revalidar condiciones y expires_at. Un resultado aplicado no se revierte por repetir la solicitud.
- Todo resultado de operación incluye `request_hash`, digest SHA-256 de la petición JSON
  canónica sin campos nulos; permite detectar contenido cambiado al recuperar un ID anterior.
  `APLICADA` exige IDs CRM y versión comercial; cualquier otro estado los omite. Un HTTP 202
  solo admite `PENDIENTE`; un cuerpo que declare éxito bajo 202 es un error de protocolo.
- Credencial de servicio autentica al bot, no a cualquier usuario como dueño de cualquier contacto.
  El CRM resuelve vínculo desde cuenta/interlocutor verificados, valida propósito y minimiza campos.

## Pruebas de contrato mínimas

1. Sin credencial, ámbito ajeno, revisión vieja y cuerpo alterado con la misma clave.
2. Escritura aplicada + respuesta perdida + consulta/repetición devuelve resultado original.
3. Captura de tercero no cambia ficha; identidad ambigua queda sin vincular.
4. Webhook duplicado de un lote no impide guardar elementos nuevos; fallo BD devuelve 503.
5. Publicación retirada/expirada no se confirma; cursor permite recuperar cambios omitidos.
6. Toma humana contra envío en vuelo devuelve pendiente hasta resultado conciliado.
7. Baja bloquea envíos de todos los orígenes aunque la proyección CRM todavía esté pendiente.
8. Eliminación seguida de evento viejo no restaura el sujeto; consumo de API queda auditado.
