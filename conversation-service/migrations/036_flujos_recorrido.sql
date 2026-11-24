-- Flujos simples del recorrido (spec 039, R4). Solo aditiva: las filas del seguimiento de la 036 (spec) quedan
-- con `flujo='seguimiento'` y su comportamiento no cambia.
--
-- `seguimiento_envio` pasa a ser la agenda de todo lo que el bot programa sobre un recorrido:
--   flujo     'seguimiento' (el de siempre) o el id del flujo de la definición del recorrido.
--   base_en   arranque del flujo; «respondió» es un mensaje ENTRANTE posterior a este instante.
--   prueba    la fila nació de «Ejecutar con una persona del recorrido» en el panel.
-- Un flujo tiene hasta 10 pasos (0..9) y la condición no envía nada: queda EVALUADO con la rama elegida.
ALTER TABLE seguimiento_envio ADD COLUMN flujo text NOT NULL DEFAULT 'seguimiento'
 CHECK (char_length(flujo) BETWEEN 1 AND 32);
ALTER TABLE seguimiento_envio ADD COLUMN base_en timestamptz;
ALTER TABLE seguimiento_envio ADD COLUMN prueba boolean NOT NULL DEFAULT false;

-- Los CHECK y la UNIQUE nacieron sin nombre en la 033: se buscan por su definición y se recrean.
DO $$
DECLARE nombre text;
BEGIN
 FOR nombre IN
   SELECT c.conname FROM pg_constraint c
   WHERE c.conrelid='seguimiento_envio'::regclass
     AND ((c.contype='c' AND (pg_get_constraintdef(c.oid) LIKE '%paso <= 4%'
                           OR pg_get_constraintdef(c.oid) LIKE '%PENDIENTE%'))
       OR (c.contype='u' AND pg_get_constraintdef(c.oid) LIKE '%ancla_mensaje_id%'))
 LOOP
   EXECUTE format('ALTER TABLE seguimiento_envio DROP CONSTRAINT %I', nombre);
 END LOOP;
END;
$$;
ALTER TABLE seguimiento_envio ADD CONSTRAINT seguimiento_envio_paso_check CHECK (paso BETWEEN 0 AND 9);
ALTER TABLE seguimiento_envio ADD CONSTRAINT seguimiento_envio_estado_check
 CHECK (estado IN ('PENDIENTE','ENVIADO','CANCELADO','OMITIDO','EVALUADO'));
ALTER TABLE seguimiento_envio ADD CONSTRAINT seguimiento_envio_paso_unico
 UNIQUE (recorrido_id, ancla_mensaje_id, flujo, paso);
CREATE INDEX seguimiento_envio_flujo_idx ON seguimiento_envio(flujo, estado);
