# agente — agente conversacional con IA por marca (spec 041)

El agente vive en el bot; aquí está lo que el CRM decide y recuerda. Todo nace **apagado**: una marca sin versión de instrucciones no tiene agente y publica
exactamente lo de antes, y ningún número lo tiene encendido hasta que alguien lo prende a propósito. No hay ningún texto de marca en el código: las instrucciones y los
textos nacen vacíos (el bot usa sus textos neutros) y los escribe el equipo.

| Qué | Dónde |
|---|---|
| Instrucciones y 5 textos con versiones (volver atrás crea una versión copia) | `marca_agente_version`, `marca.agente_version`; `GestionAgente`, `AgenteController` |
| Documentos del segundo cerebro (`CEREBRO` y `OBJECION`, hasta 200 activos por marca, `revision` sube con cada cambio) | `conocimiento_doc`; `GestionDocumentos`, `DocumentosController` |
| Lo que el agente aprendió de cada persona (temperatura, negocio, dolor, notas) | `lead_calificacion`; `AgenteDelBot`, con el filtro de datos delicados `DatosDelicados` |
| Hechos de la persona (asistió, cita, pago, entrada del evento), solo lectura por SQL | `HechosDeLaPersonaJdbc` |

Rutas de la consola (`/api/admin`): `GET|PUT /marcas/{id}/agente`, `POST /marcas/{id}/agente/versiones/{n}/restaurar`, `GET|POST /marcas/{id}/documentos`,
`PUT|DELETE /marcas/{id}/documentos/{doc}`, `GET /agente/estado`, los campos `agente*` del `PATCH /numeros-whatsapp/{id}` y `agenteSoloTrasEvento` de las agendas.

Rutas del bot (`/api/integraciones/conversacion/v1/personas/`, scope `crm:agente:write`): `perfil`, `calificacion`, `etapa` (solo `CITA`, solo con una cita `AGENDADA` en una agenda
ligada al evento) y `entrada`. Siempre sobre la persona del `subject_ref` y la marca de la cuenta.

Feed: `facts.agente` de `marca:<id>` solo si la marca tiene versión, y los documentos activos de esas marcas como `doc:<id>` (tipo `DOCUMENTO`).

## Despliegue

- La credencial de servicio del bot necesita el scope `crm:agente:write` (además de los que ya tiene).
- `RENASER_AGENTE_ENCENDER_PERMITIDO=true` para poder **encender** el agente o cambiar sus ajustes desde el panel. Por defecto es `false`: encender un agente de IA que atiende
  clientes se decide a propósito en el servidor. Apagarlo siempre se puede.
- El estado del servicio de modelos usa `AGENT_BASE_URL` (`renaser.agente.base-url`), como las demás ayudas de IA.
