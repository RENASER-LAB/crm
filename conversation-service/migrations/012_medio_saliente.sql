-- Medios salientes privados: imagen QR de una entrada emitida por el CRM.
-- Nunca se guarda una URL pública; el envío referencia este id y el canal recibe los bytes
-- solo al despachar. La caducidad limita cuánto tiempo se conserva una credencial de acceso.
CREATE TABLE medio_saliente (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, conversacion_id uuid_v7 NOT NULL,
 solicitud_id uuid_v7 NOT NULL REFERENCES solicitud_negocio(id),
 tipo text NOT NULL CHECK(tipo='qr_entrada'), mime text NOT NULL CHECK(mime='image/png'),
 ticket_id uuid NOT NULL, dia_id uuid NOT NULL,
 contenido bytea CHECK(contenido IS NULL OR octet_length(contenido) BETWEEN 1 AND 524288),
 sha256 text NOT NULL CHECK(sha256 ~ '^[a-f0-9]{64}$'),
 expires_at timestamptz NOT NULL, eliminado_at timestamptz,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,ambito) REFERENCES conversacion(id,ambito),
 UNIQUE(solicitud_id,dia_id),
 CHECK((contenido IS NULL)=(eliminado_at IS NOT NULL)),
 CHECK(expires_at>created_at)
);
CREATE TRIGGER revision_creciente BEFORE UPDATE ON medio_saliente
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE INDEX medio_saliente_caducidad_idx ON medio_saliente(expires_at) WHERE eliminado_at IS NULL;
