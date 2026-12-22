-- Primera respuesta de cada número (incidente I-008, 22 dic 2026): en el 969 el bot contestaba 1 s después del
-- saludo automático del celular y se leía como un robot.
--
-- `primera_espera_s`: en un chat donde el bot todavía no contestó, espera estos segundos desde el primer mensaje
-- de la persona antes de responder. Lo que ella escriba mientras tanto se contesta junto. 0 = como siempre.
-- `cierre`: un mensaje corto que sale unos segundos después de esa primera respuesta («estamos para ayudarte»).
--
-- Solo aditiva: con los valores por defecto ningún número cambia.
ALTER TABLE cuenta_canal
 ADD COLUMN primera_espera_s integer NOT NULL DEFAULT 0 CHECK (primera_espera_s BETWEEN 0 AND 600),
 ADD COLUMN cierre text CHECK (cierre IS NULL OR char_length(cierre) BETWEEN 1 AND 300);
