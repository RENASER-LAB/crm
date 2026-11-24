# Plan — 036 R5–R9 · Seguimiento a quien no responde

No se crea un módulo nuevo ni una tabla paralela en el CRM. El seguimiento es parte del **recorrido de la campaña**
(spec 012): se versiona y se publica junto con él.

## Modelo (CRM y contrato del bot)

- En la definición del recorrido, `seguimiento`, opcional y **apagado** por defecto:
  `{activo: bool, pasos: [{tras_minutos, tipo: TEXTO|PLANTILLA, variantes: [texto…] | plantilla: nombre}]}`.
  - Hasta 5 pasos con tiempos crecientes, desde 15 min hasta 7 días.
  - TEXTO lleva de 1 a 3 variantes (máximo 3 líneas cada una).
  - PLANTILLA debe ser una plantilla aprobada del número.
  - Variables permitidas: `{nombre}`, `{{evento}}`, `{{fecha}}`, `{{hora}}`.
- `ValidadorRecorrido` lo valida con esas reglas.
- Valores iniciales (A-02): 15 min, 3 h y 20 h como texto, con los textos del ejemplo de la arquitectura; día 2
  `invitacion_evento` y día 4 `ultimo_aviso_evento` como plantilla. Las plantillas del seguimiento deben ser de
  marketing (finalidad CAMPANA): van a quien todavía no se inscribió. `recordatorio_evento` es de trámite, para
  inscritos, y no sirve aquí. Variables: `{{1}}` primer nombre, `{{2}}` evento y `{{3}}` día.
- El campo `recordatorio` de cada paso se mantiene igual: es otra cosa y no se quita.

## Bot (`conversation-service`)

- Migración `033_seguimiento.sql`: tabla `seguimiento_envio`.
  - Columnas: `recorrido_id`, `ancla_mensaje_id` (el último mensaje SALIENTE que lo disparó), `paso` (0..4),
    `programado_en`, `estado` (PENDIENTE | ENVIADO | CANCELADO | OMITIDO), `motivo`, `envio_id`.
  - UNIQUE(`recorrido_id`, `ancla_mensaje_id`, `paso`). Esto cubre R9.
- **Programar:** al registrarse un mensaje SALIENTE del recorrido con el seguimiento activo, y la persona en un
  estado A-03, se cancelan los pendientes de otra ancla y se insertan los 5 pasos (ON CONFLICT DO NOTHING).
- **Detener (R6):** un mensaje ENTRANTE, una baja, un pago confirmado o el paso a CONFIRMACION cancelan los
  pendientes de ese recorrido.
- **Enviar:** un worker cada minuto toma los vencidos con `FOR UPDATE SKIP LOCKED`, los marca ENVIADO **antes** de
  enviar (R9) y los manda por la política común. Así se respetan R7 (ventana de 24 h) y R8 (calendario de contacto).
  - Un TEXTO fuera de la ventana queda OMITIDO; nunca se manda texto libre.
  - Un rechazo por calendario reprograma el paso a la fecha que da el calendario, en lugar de perderlo.
  - Las variantes se eligen de forma estable por persona, como hace el portero.
- **Permiso de la plantilla fuera de 24 h:** el propio bot crea la autorización CAMPANA con la evidencia «escribió al
  número», con el `mensaje_id` del último ENTRANTE en esa cuenta. Es el mismo criterio de la spec 034, pero el bot lo
  comprueba solo, sin depender de que se fusione esa rama.

## Consola

- En «Conversación del bot», una sección «Seguimiento si no responde» con:
  - interruptor;
  - los 5 pasos con su tiempo, sus variantes (o la plantilla) y la vista previa estilo WhatsApp;
  - el aviso «Viene apagado hasta que Kelin confirme los textos».
- En la conversación de la bandeja: en qué paso del seguimiento está la persona y por qué se detuvo.

## Pruebas (las del Encargo, literales)

- **R5:** sin respuesta, salen exactamente 5 envíos en 15 min, 3 h, 20 h, día 2 y día 4, y ninguno más. En el E2E se
  usa un reloj controlado; en el video, tiempos acelerados (P6).
- **R6:** la persona responde después del primero y no recibe el de las 3 h. Lo mismo con un pago, la baja y la
  inscripción.
- **R7:** a las 25 h sin respuesta, un paso de texto no sale; sale la plantilla.
- **R8:** un paso que vence a las 23:00 sale al inicio del horario del día siguiente.
- **R9:** se reinicia el worker a mitad del flujo y no se duplica nada (clave única y marca previa).
- Evento gratuito y de pago. Cambiar un texto en el panel y que el siguiente envío use el nuevo.
