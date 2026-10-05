ALTER TABLE solicitud_negocio ADD COLUMN worker_token uuid;
ALTER TABLE solicitud_negocio ADD COLUMN lease_until timestamptz;
ALTER TABLE solicitud_negocio ADD COLUMN intentos integer NOT NULL DEFAULT 0;
ALTER TABLE solicitud_negocio ADD COLUMN next_at timestamptz NOT NULL DEFAULT now();
CREATE INDEX solicitud_negocio_pendiente ON solicitud_negocio(next_at) WHERE estado='PENDIENTE';
