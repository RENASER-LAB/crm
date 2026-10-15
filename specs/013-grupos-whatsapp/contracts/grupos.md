# Contratos propuestos (spec 013)

El contrato vigente queda en `contracts/openapi-crm.yaml` (CRUD y asignaciones, cliente de la consola
regenerado) y `contracts/openapi-chatbot-integration.yaml` (tipo `GRUPOS`, hechos de campaña) cuando se
implementa; esto es lo acordado en el diseño.

## Consola (CRM) — detrás de la clave del panel, como el resto de `/api/admin/*`

| Método y ruta | Cuerpo | Respuesta |
|---|---|---|
| `GET /api/admin/grupos-whatsapp` | | `GrupoWhatsapp[]` (activos primero; con `enUso: {campanas, eventos}`) |
| `POST /api/admin/grupos-whatsapp` + `Idempotency-Key` (UUIDv7) | `GrupoNuevo {nombre, enlace, ciudades[], fueraDelPeru}` | 201 `GrupoWhatsapp` |
| `PUT /api/admin/grupos-whatsapp/{id}` | `GrupoCambio` = `GrupoNuevo` + `activo` + `expectedRevision` | `GrupoWhatsapp` |
| `DELETE /api/admin/grupos-whatsapp/{id}` | | 200 `{resultado: BORRADO \| DESACTIVADO}` |
| `GET /api/admin/campanas/{id}/grupo-whatsapp` | | `AsignacionGrupo {propioId, efectivo: {grupoId, nombre, origen}?}` |
| `PUT /api/admin/campanas/{id}/grupo-whatsapp` | `{grupoWhatsappId: uuid \| null}` | `AsignacionGrupo` |
| `GET`/`PUT /api/admin/eventos/{id}/grupo-whatsapp` | igual | igual |
| `GET /api/admin/campanas/{id}/preparacion` | | + pieza `grupo` (informativa) con acción `ELEGIR_GRUPO` |

Errores: 422 `ErroresPorCampo` (`nombre`, `enlace`, `ciudades`, `fueraDelPeru`); 409 con `code`
(`revision_obsoleta`, `clave_reutilizada`) y la vigente en `actual`; 404 si no existe.

## Feed (CRM → bot): ver [data-model.md](../data-model.md).
