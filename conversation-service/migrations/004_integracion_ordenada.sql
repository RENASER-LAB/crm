-- El orden pertenece a una entidad/origen; no lo decide el orden de llegada HTTP.
ALTER TABLE trabajo_integracion ADD COLUMN entity_type text NOT NULL DEFAULT 'observacion';
ALTER TABLE trabajo_integracion ADD COLUMN correlation_id uuid_v7;
ALTER TABLE trabajo_integracion ADD COLUMN occurred_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE trabajo_integracion ADD COLUMN envelope_hash text;
ALTER TABLE trabajo_integracion ADD CONSTRAINT version_positiva CHECK(secuencia>0);
CREATE UNIQUE INDEX trabajo_version_unica ON trabajo_integracion(ambito,origen,entity_type,entidad_id,secuencia);
CREATE INDEX trabajo_entidad_orden ON trabajo_integracion(ambito,origen,entity_type,entidad_id,secuencia,estado);
-- No hay eventos heredados reales en este servicio nuevo. El fallback v7 conserva correlación de fixture.
UPDATE trabajo_integracion SET correlation_id=event_id,revision=revision+1 WHERE correlation_id IS NULL;
ALTER TABLE trabajo_integracion ALTER COLUMN correlation_id SET NOT NULL;
