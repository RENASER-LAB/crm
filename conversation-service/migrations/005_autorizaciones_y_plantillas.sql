CREATE TABLE autorizacion_envio (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 interlocutor text NOT NULL, finalidad text NOT NULL CHECK(finalidad IN ('SERVICIO','TRAMITE','CAMPANA')),
 estado text NOT NULL DEFAULT 'VIGENTE' CHECK(estado IN ('VIGENTE','REVOCADA')),
 evidencia jsonb NOT NULL CHECK(evidencia<>'{}'::jsonb), valid_until timestamptz NOT NULL,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito), UNIQUE(id,ambito)
);
CREATE TABLE plantilla_autorizada (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL,
 nombre text NOT NULL, idioma text NOT NULL,
 estado text NOT NULL CHECK(estado IN ('APROBADA','EN_REVISION','RECHAZADA','PAUSADA','RETIRADA')),
 finalidad text NOT NULL CHECK(finalidad IN ('SERVICIO','TRAMITE','CAMPANA')),
 variables text[] NOT NULL, fuente text NOT NULL, valid_until timestamptz NOT NULL,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(cuenta_id,ambito) REFERENCES cuenta_canal(id,ambito), UNIQUE(ambito,cuenta_id,nombre,idioma)
);
CREATE TRIGGER autorizacion_revision BEFORE UPDATE ON autorizacion_envio
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE TRIGGER plantilla_revision BEFORE UPDATE ON plantilla_autorizada
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE FUNCTION impedir_retirada_baja() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'La baja es irreversible'; END;
$$;
CREATE TRIGGER supresion_irreversible BEFORE UPDATE OR DELETE ON supresion
 FOR EACH ROW EXECUTE FUNCTION impedir_retirada_baja();
ALTER TABLE envio ADD COLUMN operador_envio uuid_v7;
ALTER TABLE envio ADD FOREIGN KEY(operador_envio,ambito) REFERENCES operador(id,ambito);
