# citas — agendas de citas uno a uno (spec 040, C7)

Una **agenda** es de una marca: responsable, duración, tramos semanales, bloqueos, un número del bot (de la marca), zona horaria y las cinco
plantillas de sus avisos. Nace inactiva y **no se activa** si le falta el número o alguna plantilla aprobada en ese número.

| Pieza | Qué hace |
|---|---|
| `dominio/GrillaDeHorarios` | los horarios libres; pura, sin reloj propio |
| `dominio/PlanDeAvisos` | qué avisos nacen al agendar y cuáles `no_aplica` |
| `aplicacion/AgendarCita`, `ReagendarCita`, `CancelarCita` | citas sin choques (`uq_cita_horario`), `Idempotency-Key`, etapa «Cita» |
| `aplicacion/AgendasDelBot` | lo que el bot pide: horarios, agendar, reagendar (la agenda debe ser de la marca del número) |
| `infraestructura/EnvioDeAvisos` | entrega los avisos vencidos al bot (origen `AGENDA`); **no pasa por el gate del CRM**, que solo conoce asistentes |

**Avisos.** Salen por `RutaDeSalida.delegar` al bot, que decide baja, ventana de 24 h, horario de contacto y plantilla aprobada. Verificado en el bot: para
`AGENDA` la autorización de trámite la acredita la credencial del CRM, así que una persona que no es asistente sí recibe sus avisos. El gate del CRM
(`PolicyGateImpl`) rechaza `ASISTENTE_DESCONOCIDO` para quien no es asistente: por eso `MensajeriaSaliente` no se usa aquí.

**Cobro de la cita** (`cobro`: `SIN_COBRO`, `PAGAR_ANTES_DE_ELEGIR`, `RESERVAR_Y_PAGAR`, más `precio`): modelado en datos y API; el cobro en sí **no se ejecuta todavía**.

## Google Calendar (opcional, apagado por defecto)

La agenda propia es la base. Con Google conectado, la disponibilidad descuenta lo ocupado del calendario del responsable (`freeBusy`) y agendar, reagendar o
cancelar crean y borran su evento. **Un fallo de Google nunca impide agendar.** El permiso del responsable se guarda cifrado (AES-GCM) y nunca sale por la API.

Variables del servidor (nada de esto está en el código):

| Variable | Para qué |
|---|---|
| `RENASER_GOOGLE_MODO` | `apagado` (por defecto), `real` o `fake` (demo y pruebas) |
| `RENASER_GOOGLE_CLIENT_ID`, `RENASER_GOOGLE_CLIENT_SECRET` | credenciales OAuth de la aplicación de Google |
| `RENASER_GOOGLE_REDIRECT_URI` | `https://<api-base>/api/admin/google/callback`, la misma que se registra en Google |
| `RENASER_GOOGLE_CLAVE_CIFRADO` | 32 bytes en base64 (`openssl rand -base64 32`); sin ella la clave es temporal y al reiniciar hay que reconectar |

Alcances que pide: `calendar.events`, `calendar.freebusy` y `calendar.readonly`. Rutas: `GET|POST|DELETE /api/admin/agendas/{id}/google` y
`GET /api/admin/google/callback`. Falta probarlo contra Google real (las pruebas usan `CalendarioFalso`).
