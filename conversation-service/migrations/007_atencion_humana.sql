CREATE TABLE comando_atencion (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 conversacion_id uuid_v7 NOT NULL, actor uuid_v7 NOT NULL, clave text NOT NULL,
 payload_hash text NOT NULL, resultado jsonb,
 revision bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(conversacion_id,cuenta_id,ambito) REFERENCES conversacion(id,cuenta_id,ambito),
 UNIQUE(ambito,clave)
);
CREATE TRIGGER comando_atencion_revision BEFORE UPDATE ON comando_atencion
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
