---
slug: renaser-week
nombre: RENASER WEEK
sede: Arequipa
lat: -16.409
lng: -71.537
dias:
  - { fecha: 2026-09-16, inicio: "18:00", fin: "21:00" }
  - { fecha: 2026-09-17, inicio: "18:00", fin: "21:00" }
  - { fecha: 2026-09-18, inicio: "18:00", fin: "21:00" }
  - { fecha: 2026-09-19, inicio: "18:00", fin: "21:00" }
cierre_registro_min: 60
recordatorios_min: [1440, 120]
qr_min: 1440
encuesta_post_min: 120
tope_mensajes_dia: 4
plantillas:
  confirmacion: confirmacion_registro
  recordatorio: recordatorio_evento
  ubicacion: ubicacion_evento
  qr: qr_acceso
  encuesta: encuesta_post_evento
---
Sesiones Estratégicas Presenciales. Cuatro conversaciones, una por día:
Riqueza con Propósito (mié 16), Relaciones sin perder tu poder (jue 17),
Dirige tu Vida (vie 18) y Poder Creador (sáb 19).

> **Horas y dirección sin confirmar.** Ninguna de las dos landings dice a qué
> hora empieza una sesión ni en qué local de Arequipa. Los valores de arriba
> están puestos para poder probar el ciclo completo en local y **no se pueden
> usar en el evento real**: el `fin` de cada día es lo que fija cuándo caduca
> el ticket, y `cierre_registro_min` decide a partir de cuándo el formulario
> deja de aceptar inscripciones. `sede`, `lat` y `lng` apuntan al centro de
> Arequipa, no al local.
>
> Antes de abrir el registro de verdad hacen falta: dirección exacta y hora de
> inicio y fin de cada uno de los cuatro días.
