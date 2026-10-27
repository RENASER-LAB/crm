-- Confirmación por día (specs/021-entradas-por-dia): «Confirmo» en la entrada de un día marca solo ese día.
--
-- Solo aditiva y portable a H2: una columna nullable. NULL = ese día no se ha confirmado por separado.
ALTER TABLE inscripcion_dia ADD COLUMN confirmado_en timestamp with time zone;
