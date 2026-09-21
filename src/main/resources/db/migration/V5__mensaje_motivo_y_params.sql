-- El historial de /conversaciones tiene que poder contarse solo, sin abrir psql.
--
-- Le faltaban dos datos que hoy viven unicamente en whatsapp_outbox y que no se
-- pueden traer por join cuando mas falta hacen: un envio rechazado por el gate o
-- fallido en Graph NO tiene provider_message_id, asi que no hay clave por la que
-- unirlo con su mensaje. Sin estas columnas, un fallo de facturacion (131042) es
-- invisible en la conversacion.
--
-- Nullable y sin defecto: no toca ninguna fila existente.

alter table mensaje add column motivo text;
comment on column mensaje.motivo is
    'Por que no salio: motivo del PolicyGate o error de Graph. Nulo si salio bien.';

-- Instantanea de los parametros con los que se mando la plantilla. Se guarda al
-- enviar y no se recalcula: `plantilla` solo conserva nombre, idioma, categoria y
-- estado —el cuerpo no—, asi que reconstruir el texto a posteriori mostraria
-- datos de hoy y no los que recibio la persona.
alter table mensaje add column params text;
comment on column mensaje.params is
    'JSON con los parametros usados en el envio, tal como se mandaron.';
