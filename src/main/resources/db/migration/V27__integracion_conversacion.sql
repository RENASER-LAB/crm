-- Adaptador aditivo, apagado por defecto. Se ensaya únicamente en bases ficticias.
ALTER TABLE asistente ADD COLUMN version_conversacion bigint NOT NULL DEFAULT 1;

-- Cerrojo por ámbito: detalle de coordinación con clave natural, sin entidad de negocio.
CREATE TABLE conversacion_cerrojo (
    ambito text PRIMARY KEY,
    creado_en timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE conversacion_operacion (
    id uuid NOT NULL,
    ambito text NOT NULL,
    account_id uuid NOT NULL,
    request_hash varchar(64) NOT NULL,
    resultado_json text NOT NULL,
    revision bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    creado_en timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, id)
);

-- El CRM no tiene una tabla única de contacto: esta referencia agrupa las inscripciones
-- existentes del mismo teléfono sin sustituir sus fichas ni sus identificadores.
CREATE TABLE conversacion_contacto (
    id uuid PRIMARY KEY,
    ambito text NOT NULL,
    telefono_normalizado text NOT NULL,
    revision bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    creado_en timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL,
    UNIQUE (ambito, telefono_normalizado)
);

CREATE TABLE conversacion_vinculo (
    id uuid PRIMARY KEY,
    ambito text NOT NULL,
    account_id uuid NOT NULL,
    conversation_id uuid NOT NULL,
    contacto_id uuid NOT NULL REFERENCES conversacion_contacto(id),
    proposito text NOT NULL,
    evidence_json text NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    revision bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    creado_en timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL,
    UNIQUE (ambito, account_id, conversation_id, contacto_id, proposito)
);
