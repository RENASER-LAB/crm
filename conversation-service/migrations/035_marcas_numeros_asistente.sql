-- Propósito de cuatro valores y asistente por número (spec 038, C1 · C2 · C3). Solo aditiva: lo que ya existe se
-- comporta igual. El valor por defecto de `proposito` sigue siendo 'EVENTOS' (028).

-- La restricción de `proposito` nació en línea en la 028 (`cuenta_canal_proposito_check`). Se busca por su definición
-- y no por el nombre, por si un ambiente la creó con otro.
DO $$
DECLARE nombre text;
BEGIN
 FOR nombre IN
   SELECT c.conname FROM pg_constraint c
   WHERE c.conrelid='cuenta_canal'::regclass AND c.contype='c'
     AND pg_get_constraintdef(c.oid) LIKE '%proposito%' AND pg_get_constraintdef(c.oid) LIKE '%MARCA%'
 LOOP
   EXECUTE format('ALTER TABLE cuenta_canal DROP CONSTRAINT %I', nombre);
 END LOOP;
END;
$$;
-- MARCA pasa a VENTAS con la misma guía. El trigger revision_creciente (002) exige subir la revisión.
UPDATE cuenta_canal SET proposito='VENTAS', revision=revision+1 WHERE proposito='MARCA';
ALTER TABLE cuenta_canal ADD CONSTRAINT cuenta_canal_proposito_check
 CHECK (proposito IN ('VENTAS','EVENTOS','SEGUIMIENTO','SOPORTE'));

ALTER TABLE cuenta_canal ADD COLUMN asistente_nombre text
 CHECK (asistente_nombre IS NULL OR char_length(asistente_nombre) BETWEEN 1 AND 40);
ALTER TABLE cuenta_canal ADD COLUMN asistente_tono text
 CHECK (asistente_tono IS NULL OR char_length(asistente_tono) BETWEEN 1 AND 60);
-- Referencia al archivo del almacén del CRM: {clave, nombre, mime, bytes}. El bot no guarda bytes.
ALTER TABLE cuenta_canal ADD COLUMN asistente_foto jsonb
 CHECK (asistente_foto IS NULL OR jsonb_typeof(asistente_foto)='object');
-- [{id, etiqueta, clave, nombre, mime, bytes}], hasta 5.
ALTER TABLE cuenta_canal ADD COLUMN asistente_notas_voz jsonb NOT NULL DEFAULT '[]'::jsonb
 CHECK (jsonb_typeof(asistente_notas_voz)='array' AND jsonb_array_length(asistente_notas_voz) <= 5);
