# Plan — 034 Invitaciones a eventos

Reutiliza el camino de la spec 026 (`POST /v1/interes`). No se crea endpoint nuevo en el bot ni agente nuevo.

## Bot (`conversation-service/`)

| Pieza | Dónde | Cambio | Prueba |
|---|---|---|---|
| Evidencia «escribió al número» | `dominio/contratos.py` (`ConsentimientoInteres`) | `origen: Literal["LANDING","ESCRIBIO_AL_NUMERO"]`; con `ESCRIBIO_AL_NUMERO`, `version`, `texto` y `aceptado_en` siguen siendo obligatorios (el CRM manda el texto de la regla A-01 y la fecha del pedido). | unit del contrato |
| Comprobación en el bot | `dominio/interes_envio.py` `_preparar` y `_autorizacion` + `infraestructura/ofertas_interes.py` | Antes de decidir: si el origen es `ESCRIBIO_AL_NUMERO`, busca el último mensaje ENTRANTE de ese interlocutor en esa cuenta. Si no hay, cierra la oferta como RECHAZADO `nunca_escribio`, sin autorización. Si hay, la evidencia guarda `ultima_entrada` y `mensaje_id` del bot (FR-005). | contrato con DB: escribió → PLANTILLA y autorización con evidencia; nunca escribió → RECHAZADO sin fila en `autorizacion_envio` |
| Finalidad por categoría | `workers/plantillas.py` | `fila_de_meta` devuelve también la categoría; en el INSERT, MARKETING → CAMPANA y lo demás → TRAMITE. El ON CONFLICT sigue sin tocar la finalidad (FR-008). | unit y contrato existentes, ampliados |

No hace falta migración del bot: `autorizacion_envio.evidencia` es jsonb.

## CRM (Java, por capas — `docs/21-convenciones-de-carpetas.md`)

Paquete nuevo `invitaciones/` (`dominio/`, `aplicacion/`, `infra/`), que reutiliza el puerto `shared/ports/InteresAlBot`.

| Pieza | Cambio | Prueba |
|---|---|---|
| Migración `V66__invitaciones.sql` | Tabla `crm.invitacion`: `id` (también es el `interes_mensaje_id`), `evento_id`, `telefono_normalizado`, `nombre`, `cuenta_id`, `campana_codigo`, `estado` (PENDIENTE \| ENVIADA \| NO_ENVIADA), `resultado`, `motivo`, `envio_id`, `reintentar_desde`, `respondio` (SI \| NO \| null), `creado_en`, `actualizado_en`. UNIQUE(`evento_id`, `telefono_normalizado`) cumple FR-003. Índice (`estado`, `reintentar_desde`). | IT en H2 |
| `dominio/` | `Publico`: reglas puras de exclusión (FR-001, FR-002). `TextoDeInvitacion`: variables `{{1}}` primer nombre, `{{2}}` evento, `{{3}}` día (reutiliza `TextoDeInteres.primerNombre` y `dia`) y el texto normal, igual al de la plantilla. | unit |
| `aplicacion/PublicoDeInvitacion` | Contactos del bot (`BandejaConversacion.contactos(cursor, cuentaId)` por cada número del evento) menos inscritos, bajas del CRM y ya invitados. Devuelve la cuenta y el total. | unit con fakes |
| `aplicacion/InvitarAlEvento` | Inserta las filas PENDIENTE (ON CONFLICT DO NOTHING). Exige una campaña ACTIVA con código (FR-004 / AC-07). | IT |
| `aplicacion/EnviarInvitaciones` + programador | Cada minuto toma hasta 20 PENDIENTE con `reintentar_desde` vencido y llama a `InteresAlBot.pedir`. Consentimiento: `origen = ESCRIBIO_AL_NUMERO`, texto de la regla A-01, versión `invitacion-v1`. Aplica la `Respuesta`: reprogramable → `reintentar_desde`; NoDisponible → queda PENDIENTE. | unit con fake del bot |
| Respuesta «Sí» / «No» | El bot ya avisa la respuesta de la 026 (`interes.respuesta` → `RegistrarRespuestaDeInteres`). Se agrega que, si el `interes_mensaje_id` es de una invitación, se marca `respondio`. | unit |
| API | `GET /api/eventos/{id}/invitaciones` → `{puedeInvitar, razon, numero, publico, previa, resumen{enviadas, yaConversaban, fuera, dijeronSi, pendientes}}`. `POST /api/eventos/{id}/invitaciones` → 202 con el resumen. Mismo rol que la edición del evento. | IT del controlador y contrato OpenAPI |

## Consola (`crm-ui/`)

- Ruta `eventos/:id/invitar`, `features/eventos/invitar-evento.ts`, servicio `core/eventos/invitaciones-api.ts`.
- Pestaña «Invitar» en las pestañas del evento.
- **Diseño:** una tarjeta de una columna.
  - Cifra grande con el público y, debajo, «por el +51 928…».
  - La burbuja de WhatsApp con el mensaje.
  - El botón principal y `app-dialogo` para confirmar.
- **Después de enviar:** cuatro cifras. La vista consulta cada 5 s mientras queden pendientes.
- **Movimiento (Emil Kowalski):**
  - botón con `:active { transform: scale(0.97) }` y `transition: transform 160ms ease-out`;
  - diálogo con `--ease-out: cubic-bezier(0.23,1,0.32,1)`, 200 ms, desde `scale(0.96)` con `opacity: 0`;
  - `@media (prefers-reduced-motion: reduce)` deja solo la opacidad;
  - hover solo con `(hover: hover) and (pointer: fine)`;
  - nada de `transition: all`.
- Tokens de `styles.scss`. Ningún color fuera de ellos.

## E2E

- `conversation-service/tools/probar_integracion_crm.py invitaciones`: evento gratuito y de pago. Cubre persona que
  escribió → PLANTILLA y luego «Sí» → inscripción; persona que nunca escribió → `nunca_escribio`; dos clics → un
  solo mensaje.
- Playwright: la pestaña con público, el envío y el resumen.
- Bases de ensayo 15434/15435, nunca producción.
