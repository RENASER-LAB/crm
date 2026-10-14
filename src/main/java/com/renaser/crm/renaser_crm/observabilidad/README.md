# observabilidad/ — P1

Métricas del canal sobre Micrometer, que ya viene con Actuator.

Vive en su propio módulo porque la usan `whatsapp` y `scheduling`, y meterla en cualquiera de los
dos habría obligado al otro a depender de sus tripas.

Deliberadamente corto: cuenta lo que hay que poder responder a las 19:00 del día 2.

| Métrica | Etiquetas |
|---|---|
| `whatsapp.inbound` | `resultado`: recibido · duplicado · procesado · firma_invalida |
| `whatsapp.outbound` | `resultado`: enviado · fallido · rechazado · suprimido · diferido · `origen` |
| `scheduling.envio` | `tipo`: tardio |

`agente.invocacion` y `agente.invocacion.duracion` eran del bot de Spring (`/agent/invoke`) y se
quitaron con él (`docs/limpieza-bot-antiguo.md`).

No es una plataforma de observabilidad: los logs estructurados siguen siendo la fuente
principal. Ver `docs/P1-implementacion.md` §6.
