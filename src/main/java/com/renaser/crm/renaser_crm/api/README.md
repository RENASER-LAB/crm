# api — P2

Controllers REST de `contracts/openapi-crm.yaml` (consumen P3 y la landing).

| Endpoint | Notas |
|---|---|
| `POST /api/intake` | `201` nuevo · `200` ya existía · `422 {code}` · `400` validación |
| `GET /api/asistentes` | filtros `eventoId,q,estado,page,size`; teléfono **enmascarado** |
| `GET /api/asistentes/{id}` | detalle + envíos (lectura de `envio_programado`, P1) + escaneos |
| `POST /api/asistentes/{id}/reenviar-qr` | `202`; invalida el ticket anterior y emite otro |
| `GET /api/checkin/clave-publica` | `{alg, publicKey}` para la verificación local del escáner |
| `POST /api/checkin/scan` · `/scan/lote` · `/manual` | **siempre 200**, resultado en el cuerpo |
| `GET /api/eventos` · `GET /api/eventos/{id}/metricas` | panel |
| `GET /api/conversaciones` · `GET /api/conversaciones/{id}` | bandeja de WhatsApp de la consola |
| `POST /api/conversaciones/{id}/mensajes` | `{texto}` 1–4096; sale por `MensajeriaSaliente` con origen `CONSOLA`; **siempre 200** con `{estado, motivo}` (motivo legible si no salió) |

`ManejadorDeErrores` traduce los errores de dominio: `422` con `{code, message}` para el intake,
`400` para teléfono o cuerpo inválido, `404` para lo que no existe.

## Qué ya no está aquí (spec 027)

Cada controlador va al `web/` del módulo dueño del dato (`docs/21-convenciones-de-carpetas.md`). Las URLs no cambiaron.

| Controlador | Ahora en |
|---|---|
| `KpisController`, `KpisService`, `KpisLector` | `attendee/web` |
| `CheckinController` | `ticketing/web` |
| `EventoController`, `MetricasService` | `ticketing/web` |
| `IntakeController` | `intake/web` |
| `NumerosWhatsAppController`, `IntegracionConversacionController` | `conversationclient/web` |

## Qué sigue aquí y por qué

- **Transversales:** `ManejadorDeErrores`, `CorsConfig`, `SpaFallbackConfig`, `DocumentacionController`.
- **Cluster de conversaciones y contactos** (`BandejaController`, `ConversacionesController`, `ContactosAdminController`,
  `OportunidadesAdminController`, `EtapaOportunidad`, `RecorridosAdminController`, `InteresadosAdminController`,
  `PanelAdminController`, `WhatsAppLector`, `ContactosService`, `ConversacionConsultaService`...): se usan entre sí y
  mover uno solo crearía un ciclo entre módulos. Hay que moverlos juntos en la próxima tanda.
- `AsistenteController`, `EventosAdminController`, `ResumenIaController` y sus servicios, por la misma razón.
