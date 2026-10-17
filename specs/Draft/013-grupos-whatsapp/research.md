# Research: Grupos de WhatsApp (spec 013)

## R1. Dónde vive el dato de «ciudad de la persona»

**Decisión**: tabla `observacion` del bot (`campo = 'ciudad'`), más reciente por `created_at`, para el mismo
`ambito` e `interlocutor` (cualquier conversación). Es lo que el bot ya manda al CRM como `observacion.captada`,
así que coincide con «la ficha». Nada se borra: una ciudad nueva es otra fila, y el historial queda con fecha.
**Descartado**: leer la ficha del CRM en cada turno (acopla el turno al CRM, rompe VIII).

## R2. Dónde se publica el catálogo

**Decisión**: una publicación `grupos:catalogo` (`content.type = "GRUPOS"`, `evento_id = SIN_EVENTO`,
sin caducidad), con `facts.grupos = [{id, nombre, enlace, ciudades, fuera_del_peru}]` solo de los activos y con
enlace válido. Se retira (tombstone) si no queda ninguno. El tipo `GRUPOS` se agrega a la lista cerrada del bot y
del contrato. Los hechos de cada `CAMPANA` ganan `grupo_whatsapp_id` y `grupo_origen` (`CAMPANA`|`EVENTO`), solo
si hay un grupo activo efectivo.
**Descartado**: un `GRUPO` por entidad (muchas revisiones; la retirada del último grupo no se distingue de un
catálogo vacío).

## R3. Normalización del enlace

Se aceptan `https://chat.whatsapp.com/<código>`, con o sin `www`, con `http`, con parámetros o ancla. El código
es `[A-Za-z0-9_-]{16,32}`. Se guarda siempre `https://chat.whatsapp.com/<código>` (sin parámetros de
seguimiento). `wa.me`, canales (`whatsapp.com/channel`) y otros dominios se rechazan con un mensaje en llano.

## R4. Normalización de ciudades

`NFD`, quitar marcas, minúsculas, cualquier no-alfanumérico a un espacio, espacios colapsados. Igual en Java
(`Ciudades.normalizar`) y en Python (`grupos.normalizar`), con una prueba de paridad sobre los mismos casos.
Unicidad: dentro de los grupos **activos** una ciudad pertenece a un solo grupo; a lo más un grupo activo es
«fuera del Perú». Se valida en `GestionGrupos` (422 con el nombre del grupo que ya la cubre).

## R5. Desactivar vs. borrar

`DELETE` borra si ninguna campaña ni evento lo usa; si está en uso (columnas `grupo_whatsapp_id`), lo
**desactiva** (la fila queda; el selector la muestra «apagado» y el feed la ignora). Una campaña con un grupo
apagado no tiene grupo efectivo. Reactivar es un `PUT` con `activo = true`. Respuesta: `{resultado: BORRADO |
DESACTIVADO}` para que la consola diga la verdad.

## R6. Asignación sin tocar los DTOs de campaña y evento

`PUT /api/admin/campanas/{id}/grupo-whatsapp` y `PUT /api/admin/eventos/{id}/grupo-whatsapp` con
`{grupoWhatsappId | null}` y su `GET` (propio + efectivo). Así no cambian `CampanaEditar`, `EventoGuardar` ni
sus pruebas, y la consola asigna después de guardar la campaña. Cambiar la asignación genera una revisión de la
campaña en el feed (cambia el hecho) y se audita.

## R7. Orden en la cadena de turnos del bot

```
postulantes → [grupos.responder_pregunta] → recorridos → [grupos.atender] → captación → menú → herramientas → IA
```

- `responder_pregunta`: si el último mensaje que salió fue la pregunta de ciudad o de «¿qué grupo?», y lo recibido
  es su botón o su texto, resuelve y responde. Va antes de los recorridos para que un botón `grupo:…` no lo capture
  otro flujo.
- `atender`: la mudanza («me mudé a…»), «quiero unirme al grupo», «reenvíame el enlace» y la bienvenida de una
  campaña con grupo propio. Va después de los recorridos (la campaña con recorrido lo maneja con
  `UNIRSE_GRUPO`) y antes de la captación.
- La captación y `UNIRSE_GRUPO` piden el enlace al mismo `SelectorGrupo`.

## R8. Estado de las preguntas

Sin tablas de estado: la pregunta es un mensaje fijo con **marca** al final (como `PIDE_CIUDAD` de la
captación) y botones con id `grupo:ciudad:<id|otra|fuera>` o `grupo:elegir:<campana>:<id>`. El paso se
deduce del último mensaje saliente. Si el equipo escribe en medio, el hilo se suelta y sigue lo de siempre.

## R9. Efectos en la transacción del turno

Mandar un enlace anota una fila en `grupo_whatsapp_envio` y elegir una en `grupo_whatsapp_eleccion`. Eso se hace
en `Cola.completar` (junto con la respuesta y las observaciones), por un campo opcional `efecto_grupo` de la
`Propuesta`, para que un turno descartado no deje un envío anotado que no salió.

## R10. Detección de mudanza

Verbos explícitos: «me mudé a», «me fui a vivir a», «ahora vivo en», «ya vivo en», «me trasladé a», «me cambié a».
Un simple «soy de Lima» sin la pregunta de ciudad no cambia nada (puede ser otra cosa). Si la ciudad dicha
normalizada es igual a la recordada, no es mudanza. La mudanza se guarda como observación `ciudad` con la
evidencia del mensaje (el mismo camino que la captación), así llega a la ficha.

## R11. Países fuera del Perú

Lista fija normalizada (América y España, más «extranjero», «otro pais», «fuera del peru») en `grupos.py`. Una
ciudad del grupo «Fuera del Perú» también cuenta. «Perú» solo no es una ciudad y no resuelve nada (se pregunta
la ciudad).

## R12. Interacción de la consola (R13 de la spec 011)

Tarjeta en Ajustes al estilo de `faq-bot.ts`: formulario en línea, errores por campo, confirmación dentro de la
tarjeta, `Idempotency-Key` UUIDv7, revisión esperada. El selector de campaña/evento es un `<select>` nativo
(accesible) más el botón «+ Nuevo grupo» que abre el mismo formulario en línea. Textos: «Grupo de WhatsApp»,
«Usa el del evento», «Sin grupo: el bot usará el general».
