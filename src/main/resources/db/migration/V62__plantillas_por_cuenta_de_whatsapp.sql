-- Plantillas de WhatsApp por cuenta de WhatsApp (spec 032, FR-013; números de la spec 025).
--
-- Hasta ahora todas las plantillas eran de la única cuenta de WhatsApp (WABA) del CRM y el nombre bastaba para
-- identificarlas. Un número de otra cuenta (el de Kelin Merma) tiene su propia WABA y puede tener una plantilla con el
-- mismo nombre. `cuenta_id` es la cuenta del número en el bot (`cuenta_canal.id`); NULL = la cuenta por defecto del CRM,
-- que es todo lo que existe hoy: nada cambia para esas filas.
--
-- `cuenta_clave` existe porque un UNIQUE no trata dos NULL como iguales (en Postgres ni en H2): guarda 'defecto' o el id
-- de la cuenta, y el UNIQUE vale por cuenta. Solo aditiva en los datos; las filas de hoy quedan en 'defecto'.

ALTER TABLE plantilla_whatsapp ADD COLUMN cuenta_id uuid;
ALTER TABLE plantilla_whatsapp ADD COLUMN cuenta_clave text NOT NULL DEFAULT 'defecto';
ALTER TABLE plantilla_whatsapp DROP CONSTRAINT uq_plantilla_whatsapp;
ALTER TABLE plantilla_whatsapp ADD CONSTRAINT uq_plantilla_whatsapp_cuenta UNIQUE (cuenta_clave, nombre, idioma);
CREATE INDEX ix_plantilla_whatsapp_cuenta ON plantilla_whatsapp (cuenta_id);
