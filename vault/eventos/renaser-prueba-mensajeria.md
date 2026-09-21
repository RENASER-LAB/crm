---
slug: renaser-prueba-mensajeria
nombre: PRUEBA INTERNA · No te registres
sede: Arequipa
lat: -16.409
lng: -71.537
dias:
  - { fecha: 2026-09-22, inicio: "19:00", fin: "21:00" }
# Mismos valores que una sesion real: esta nota existe para probar el canal tal
# como se comporta en produccion, no una version simplificada que no prueba nada.
cierre_registro_min: -180
recordatorios_min: [1440, 120]
qr_min: 1440
encuesta_post_min: 120
tope_mensajes_dia: 8
plantillas:
  confirmacion: confirmacion_registro
  recordatorio: recordatorio_evento
  ubicacion: ubicacion_evento
  qr: entrada_evento
  encuesta: encuesta_post_evento
---
Sesion de prueba para verificar la mensajeria de punta a punta.

**No es un evento real.** Existe porque las cuatro sesiones de RENASER WEEK ya
pasaron y, con el registro cerrado, no habia forma de reproducir el recorrido
completo: registro en `/pase`, entrada QR, boton de WhatsApp, respuesta del bot
y seguimiento programado.

La fecha esta puesta a proposito para **manana**: con `qr_min: 1440` y el primer
recordatorio tambien a 1440, ambos caen hoy y se pueden observar el mismo dia en
que se crea. El segundo recordatorio entra 2 h antes del inicio.

**Sale en `/pase` como cualquier otra sesion**, asi que el nombre avisa. Hay que
borrar el evento y sus dias de la base en cuanto termine la prueba.

> `encuesta_post_evento` todavia no existe en Meta: ese envio quedara
> `RECHAZADO` con motivo `PLANTILLA_NO_APROBADA`, y es lo esperado hasta que la
> plantilla se cree y la aprueben.
