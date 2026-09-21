---
slug: renaser-relaciones-17
nombre: Relaciones sin perder tu poder · Jue 17
sede: Arequipa
lat: -16.409
lng: -71.537
dias:
  - { fecha: 2026-09-17, inicio: "18:00", fin: "23:59" }
# En negativo: el registro sigue abierto hasta 3 h DESPUÉS del inicio. Con la
# campaña de Meta corriendo el mismo día, cerrar una hora antes de empezar deja
# fuera a quien se apunta por la tarde. Ver docs/14-despliegue.md §5.
cierre_registro_min: -180
recordatorios_min: [1440, 120]
qr_min: 1440
encuesta_post_min: 120
# Sube de 4 a 8 el 21/09/2026. Con 4, la secuencia se cortaba sola el dia del
# evento: el recordatorio de 2 h, la ubicacion y la entrada caen la misma
# jornada, y cualquier respuesta del bot gastaba el cuarto. La auditoria de
# produccion tenia 8 envios perdidos con motivo TOPE_DIARIO.
tope_mensajes_dia: 8
plantillas:
  confirmacion: confirmacion_registro
  recordatorio: recordatorio_evento
  ubicacion: ubicacion_evento
  qr: entrada_evento
  encuesta: encuesta_post_evento
---
¿Qué sigo creando cuando el otro no cambia?

Sesión de RENASER WEEK, Arequipa. Cada día es un evento propio en el CRM para
que la consola, las métricas y la puerta hablen de una sola sesión y no de
cuatro mezcladas.

> **Hora y dirección sin confirmar.** El `fin` fija cuándo caduca el QR y la
> sede es lo que se le dice al asistente. Los valores de arriba están puestos
> para poder operar; hacen falta los reales antes de abrir el registro.
