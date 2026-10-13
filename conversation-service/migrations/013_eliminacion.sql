-- T051: el tombstone guarda cuándo se eliminó (eventos anteriores no restauran nada) y qué
-- sistemas ya confirmaron la propagación. El sujeto es un hash: no conserva el teléfono.
ALTER TABLE tombstone ADD COLUMN eliminado_at timestamptz NOT NULL DEFAULT now();
ALTER TABLE tombstone ADD COLUMN propagado jsonb NOT NULL DEFAULT '{}'::jsonb;
ALTER TABLE tombstone ADD CONSTRAINT tombstone_sujeto_hash CHECK(sujeto ~ '^[a-f0-9]{64}$');
CREATE INDEX tombstone_pendiente_idx ON tombstone(ambito) WHERE sistemas_pendientes<>'[]'::jsonb;
