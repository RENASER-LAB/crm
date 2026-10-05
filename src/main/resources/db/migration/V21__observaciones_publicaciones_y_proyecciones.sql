-- Observaciones, publicaciones y proyecciones del servicio de conversación (US4: T031, T033, T036).
-- Solo aditiva y apagada por defecto, como V20: sin credenciales de integración nadie llega aquí.
-- Corre también sobre H2 en los tests (sin sintaxis exclusiva de PostgreSQL). JSON como texto.

-- Dato de contacto que el CRM resuelve por teléfono y campo. No sustituye la ficha (asistente,
-- interesado): guarda quién puso el valor vigente (CRM o conversación), desde cuándo vale y su
-- versión. Una corrección del equipo (origen CRM) solo la pisa una observación posterior que
-- declare haber visto esa misma versión.
CREATE TABLE conversacion_dato_contacto (
    ambito               text NOT NULL,
    telefono_normalizado text NOT NULL,
    campo                text NOT NULL CHECK (campo IN ('nombre', 'ciudad', 'interes')),
    valor                text NOT NULL,
    origen               text NOT NULL CHECK (origen IN ('CRM', 'CONVERSACION')),
    vigente_desde        timestamp with time zone NOT NULL,
    event_id             uuid,
    autor                text NOT NULL,
    revision             bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, telefono_normalizado, campo)
);

-- Una fila por evento recibido: deduplicación, propuesta, evidencia y resultado en la misma
-- transacción que el cambio del dato. Conserva también las que quedaron en conflicto.
CREATE TABLE conversacion_observacion (
    ambito               text NOT NULL,
    event_id             uuid NOT NULL,
    account_id           uuid NOT NULL,
    request_hash         varchar(64) NOT NULL,
    observacion_id       uuid NOT NULL,
    entity_version       bigint NOT NULL CHECK (entity_version >= 1),
    telefono_normalizado text NOT NULL,
    -- Id público del contacto (UUIDv3 de IndiceContactos); NULL si el teléfono no está en el CRM.
    crm_contact_id       uuid,
    campo                text NOT NULL,
    valor_propuesto      text NOT NULL,
    evidencia            text NOT NULL,
    evidence_hash        varchar(64) NOT NULL,
    message_id           uuid NOT NULL,
    confianza            double precision NOT NULL,
    version_base_crm     bigint,
    estado               text NOT NULL CHECK (estado IN ('APLICADO', 'RECHAZADO', 'CONFLICTO', 'INTERVENCION')),
    reason               text,
    resultado_json       text NOT NULL,
    creado_en            timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, event_id)
);
CREATE INDEX ix_conversacion_observacion_entidad ON conversacion_observacion (ambito, observacion_id, entity_version);

-- Feed de conocimiento resuelto desde el CRM (eventos y campañas). Cada cambio es una revisión
-- nueva con secuencia creciente por ámbito; una retirada es otra revisión (tombstone).
CREATE TABLE conversacion_publicacion (
    id              uuid PRIMARY KEY,
    ambito          text NOT NULL,
    fuente          text NOT NULL,
    entidad_externa text NOT NULL,
    revision        bigint NOT NULL CHECK (revision >= 1),
    secuencia       bigint NOT NULL CHECK (secuencia >= 1),
    evento_id       uuid NOT NULL,
    retirada        boolean NOT NULL,
    contenido_json  text NOT NULL,
    contenido_hash  varchar(64) NOT NULL,
    aprobada_por    text NOT NULL,
    published_at    timestamp with time zone NOT NULL,
    valid_until     timestamp with time zone,
    CONSTRAINT uq_conversacion_publicacion_revision UNIQUE (ambito, fuente, entidad_externa, revision),
    CONSTRAINT uq_conversacion_publicacion_secuencia UNIQUE (ambito, secuencia)
);

-- Proyección de hechos de la conversación (estado, tareas, notas, etiquetas, señales de interés).
-- Es un reflejo de solo lectura para el CRM: no es la ficha, ni el interés comercial, ni el chat.
CREATE TABLE conversacion_proyeccion (
    ambito               text NOT NULL,
    entity_type          text NOT NULL,
    entity_id            uuid NOT NULL,
    entity_version       bigint NOT NULL CHECK (entity_version >= 1),
    account_id           uuid NOT NULL,
    conversation_id      uuid NOT NULL,
    telefono_normalizado text NOT NULL,
    crm_contact_id       uuid,
    datos_json           text NOT NULL,
    payload_hash         varchar(64) NOT NULL,
    retirada             boolean NOT NULL,
    event_id             uuid NOT NULL,
    revision             bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, entity_type, entity_id)
);
CREATE INDEX ix_conversacion_proyeccion_telefono ON conversacion_proyeccion (ambito, telefono_normalizado);

CREATE TABLE conversacion_proyeccion_evento (
    ambito         text NOT NULL,
    event_id       uuid NOT NULL,
    account_id     uuid NOT NULL,
    request_hash   varchar(64) NOT NULL,
    entity_type    text NOT NULL,
    entity_id      uuid NOT NULL,
    entity_version bigint NOT NULL,
    resultado_json text NOT NULL,
    creado_en      timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, event_id)
);
