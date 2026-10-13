-- Ingreso idempotente de sobres externos: dedup, efecto y resultado se confirman juntos.
-- El resultado es inmutable (revisión fija 1); un mismo event_id con otro hash es conflicto.
CREATE TABLE evento_recibido (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, event_id uuid_v7 NOT NULL, tipo text NOT NULL,
 origen text NOT NULL, actor text NOT NULL, envelope_hash text NOT NULL, resultado jsonb NOT NULL,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision=1), created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(ambito,event_id)
);
CREATE TRIGGER evento_recibido_revision BEFORE UPDATE ON evento_recibido
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
-- Una publicación nunca se edita: cambio o retirada son revisiones nuevas de la misma entidad.
ALTER TABLE publicacion ADD COLUMN event_id uuid_v7;
ALTER TABLE publicacion ADD COLUMN entidad_id uuid_v7;
ALTER TABLE publicacion ADD COLUMN actor text;
ALTER TABLE publicacion ADD COLUMN contenido_hash text;
