-- El bot escribe primero (spec 045): EX vincula por el portal un número que nunca escribió al bot y el bot
-- crea su identidad y su conversación. `iniciada_por` dice quién la empezó: NULL es la persona (o una
-- conversación anterior a esta spec); 'EX' es el bot, por una vinculación del portal de EX.
-- Aditiva: las conversaciones existentes quedan en NULL.
ALTER TABLE conversacion ADD COLUMN iniciada_por text NULL CHECK(iniciada_por IN ('EX'));
