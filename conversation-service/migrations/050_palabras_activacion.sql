-- Un número que solo habla de eventos (22 dic 2026): el 969 es de Kelin y tiene coexistencia, así que el bot
-- no debe contestarle a sus clientes. Con `palabras_activacion`, el bot solo responde si el mensaje trae una de
-- esas palabras (sin mayúsculas ni tildes), la frase o el código de una campaña, el botón de un mensaje suyo, o
-- si la conversación con el bot sigue abierta. Lo demás queda en silencio para el equipo.
--
-- Solo aditiva: vacío (por defecto) es responder todo, como hasta hoy.
ALTER TABLE cuenta_canal
 ADD COLUMN palabras_activacion text[] NOT NULL DEFAULT '{}'
   CHECK (cardinality(palabras_activacion) <= 50);
