-- Bot de respaldo por número (23 dic 2026, 969 con coexistencia): la persona (Kelin) responde primero.
-- `espera_humano_s`: cuando el último mensaje de salida del chat no es del bot (o el bot nunca habló), el bot espera
-- esto desde el primer mensaje pendiente de la persona; si Kelin contesta antes, no manda nada. 0 = apagado.
-- `espera_seguimiento_s`: si el último mensaje de salida es del bot (Kelin no entró), las siguientes preguntas
-- esperan solo esto.
-- Solo aditiva: con 0 ningún número cambia.
ALTER TABLE cuenta_canal
 ADD COLUMN espera_humano_s integer NOT NULL DEFAULT 0 CHECK (espera_humano_s BETWEEN 0 AND 7200),
 ADD COLUMN espera_seguimiento_s integer NOT NULL DEFAULT 0 CHECK (espera_seguimiento_s BETWEEN 0 AND 3600);
