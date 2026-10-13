CREATE FUNCTION exigir_revision() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.id<>OLD.id OR NEW.ambito<>OLD.ambito OR NEW.created_at<>OLD.created_at THEN
   RAISE EXCEPTION 'Identidad, ámbito y fecha de creación inmutables';
 END IF;
 IF (to_jsonb(NEW)-'worker_token'-'lease_until') IS DISTINCT FROM
    (to_jsonb(OLD)-'worker_token'-'lease_until') AND NEW.revision<=OLD.revision THEN
   RAISE EXCEPTION 'Cambio de entidad exige revisión creciente';
 END IF;
 IF NEW.revision<OLD.revision THEN RAISE EXCEPTION 'Revisión decreciente'; END IF;
 RETURN NEW;
END;
$$;
DO $$
DECLARE tabla text;
BEGIN
 FOREACH tabla IN ARRAY ARRAY['cuenta_canal','identidad_canal','operador','conversacion','mensaje',
 'inbox','observacion','publicacion','solicitud_negocio','trabajo_integracion','envio','acuse',
 'supresion','tarea_seguimiento','credencial_servicio','ejecucion_ia','medio','tombstone'] LOOP
   EXECUTE format('ALTER TABLE %I ADD CONSTRAINT revision_no_negativa CHECK(revision>=0)',tabla);
   EXECUTE format('CREATE TRIGGER revision_creciente BEFORE UPDATE ON %I
                  FOR EACH ROW EXECUTE FUNCTION exigir_revision()',tabla);
 END LOOP;
END;
$$;
ALTER TABLE cuenta_canal ADD CONSTRAINT cuenta_proveedor_global UNIQUE(proveedor,cuenta_externa);
ALTER TABLE conversacion ADD CONSTRAINT orden_secuencias CHECK(
 procesada_hasta>=0 AND procesada_hasta<=ultima_entrada_secuencia AND ultima_entrada_secuencia<=secuencia);
ALTER TABLE observacion ADD CONSTRAINT campo_captado CHECK(campo IN ('nombre','ciudad','interes'));
ALTER TABLE publicacion ADD CONSTRAINT aprobacion_no_vacia CHECK(length(approved_by)>0);
