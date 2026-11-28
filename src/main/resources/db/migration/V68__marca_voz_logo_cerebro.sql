-- Voz y logo de la marca y segundo cerebro por marca (spec 038, C1). No editar una vez aplicada.
--
-- Solo columnas nuevas y nulas, portable a H2: nada de lo que ya existe cambia. Las marcas sembradas quedan sin voz ni logo
-- y las preguntas frecuentes existentes quedan generales (marca_id nulo), con el mismo contenido que publican hoy al bot.

ALTER TABLE marca ADD COLUMN voz text CHECK (voz IS NULL OR char_length(voz) <= 2000);
ALTER TABLE marca ADD COLUMN logo_clave  text;
ALTER TABLE marca ADD COLUMN logo_nombre text;
ALTER TABLE marca ADD COLUMN logo_mime   text;
ALTER TABLE marca ADD COLUMN logo_bytes  bigint;

-- El segundo cerebro de una marca son sus preguntas frecuentes: NULL = general, como hoy.
ALTER TABLE conocimiento_faq ADD COLUMN marca_id uuid REFERENCES marca (id);
CREATE INDEX ix_conocimiento_faq_marca ON conocimiento_faq (marca_id);
