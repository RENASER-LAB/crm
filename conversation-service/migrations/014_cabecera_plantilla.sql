-- Cabecera de imagen de una plantilla enviada por el CRM (entrada_evento con su QR, PAR-03/PAR-07).
-- Mismo almacén privado que el QR a pedido: bytes con caducidad, nunca URL. No nace de una
-- solicitud de negocio del servicio sino de un envío del CRM, por eso solicitud/ticket/día son
-- opcionales solo para este tipo y el medio queda atado a su envío.
ALTER TABLE medio_saliente DROP CONSTRAINT medio_saliente_tipo_check;
ALTER TABLE medio_saliente ADD CONSTRAINT medio_saliente_tipo_check
 CHECK(tipo IN ('qr_entrada','cabecera_plantilla'));
ALTER TABLE medio_saliente ALTER COLUMN solicitud_id DROP NOT NULL,
 ALTER COLUMN ticket_id DROP NOT NULL, ALTER COLUMN dia_id DROP NOT NULL;
ALTER TABLE medio_saliente ADD COLUMN envio_id uuid_v7 REFERENCES envio(id);
ALTER TABLE medio_saliente ADD CONSTRAINT medio_saliente_origen_check CHECK(
 (tipo='qr_entrada' AND solicitud_id IS NOT NULL AND ticket_id IS NOT NULL AND dia_id IS NOT NULL
  AND envio_id IS NULL)
 OR (tipo='cabecera_plantilla' AND solicitud_id IS NULL AND envio_id IS NOT NULL));
CREATE UNIQUE INDEX medio_saliente_envio_idx ON medio_saliente(envio_id) WHERE envio_id IS NOT NULL;
