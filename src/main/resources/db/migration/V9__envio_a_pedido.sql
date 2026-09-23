-- Un envio que la persona pidio (su entrada otra vez) no es iniciativa nuestra.
--
-- En produccion (23 sep) quien pedia su QR por WhatsApp veia el ticket reemitido y la
-- entrada programada, pero el gate la frenaba con TOPE_DIARIO: salia por la agenda y
-- contaba como un mensaje nuestro. Con a_pedido, el gate la trata como una respuesta.
ALTER TABLE envio_programado ADD COLUMN a_pedido boolean NOT NULL DEFAULT false;
