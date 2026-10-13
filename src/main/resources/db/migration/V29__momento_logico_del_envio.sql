-- Hora lógica de un envío programado: la que se planificó (o a la que se movió el día), no la del
-- reintento. Diferir cambia send_at; esta no. De ella salen la clave y las fechas estables de la
-- solicitud al servicio de conversación (T023/T045). Filas previas: NULL, se usa send_at.
ALTER TABLE envio_programado ADD COLUMN momento_logico timestamp with time zone;
