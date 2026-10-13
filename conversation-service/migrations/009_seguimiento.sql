-- Seguimiento: la tarea se deduplica por source_operation_id; el comando por Idempotency-Key.
ALTER TABLE tarea_seguimiento ADD COLUMN payload_hash text;
ALTER TABLE tarea_seguimiento ADD COLUMN actor text;
CREATE TABLE comando_seguimiento (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, tarea_id uuid_v7 NOT NULL REFERENCES tarea_seguimiento(id),
 actor text NOT NULL, clave text NOT NULL, payload_hash text NOT NULL, resultado jsonb NOT NULL,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision=1), created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(ambito,clave)
);
CREATE TRIGGER comando_seguimiento_revision BEFORE UPDATE ON comando_seguimiento
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE INDEX tarea_seguimiento_vencimiento_idx ON tarea_seguimiento(ambito,vencimiento,id);
CREATE INDEX tarea_seguimiento_conversacion_idx ON tarea_seguimiento(conversacion_id);
