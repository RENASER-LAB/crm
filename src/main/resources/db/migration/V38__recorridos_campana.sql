-- Conversación del bot por campaña (specs/012-flujos-por-campana, data-model.md). No editar una vez aplicada.
--
-- Solo aditiva: cuatro tablas nuevas, ninguna columna ni dato existente cambia. Corre también sobre H2 en los
-- tests, así que el JSON va como texto (como V24/V28) y los candados de inmutabilidad (triggers de Postgres) no están
-- aquí sino en la migración Java V38.1 (db.migration.V38_1__RecorridosInmutables), que solo los crea en Postgres.
--
-- El CRM es la autoridad del flujo, de sus textos y de sus versiones; el bot, de la conversación. Por eso
-- recorrido_persona es solo una proyección que el bot informa (sobre recorrido.cambio): nunca decide nada.

-- Un flujo por campaña. borrador = definición en edición; version_vigente_id = la que usa el bot (null: la campaña
-- no tiene conversación propia y el bot responde como siempre).
CREATE TABLE recorrido_flujo (
    id                 uuid PRIMARY KEY,
    campana_id         uuid NOT NULL UNIQUE REFERENCES campana (id),
    tipo               text NOT NULL CHECK (tipo IN ('GRATUITO', 'PAGADO')),
    borrador           text,
    borrador_revision  bigint NOT NULL DEFAULT 0,
    version_vigente_id uuid,
    creado_por         text NOT NULL,
    creado_en          timestamp with time zone NOT NULL,
    actualizado_en     timestamp with time zone NOT NULL
);

-- Versiones publicadas. Inmutables: volver a una anterior solo mueve el puntero version_vigente_id.
CREATE TABLE recorrido_version (
    id            uuid PRIMARY KEY,
    flujo_id      uuid NOT NULL REFERENCES recorrido_flujo (id),
    numero        integer NOT NULL CHECK (numero >= 1),
    definicion    text NOT NULL,
    huella        varchar(64) NOT NULL,
    aprobada_por  text NOT NULL,
    aprobada_en   timestamp with time zone NOT NULL,
    motivo        text CHECK (motivo IS NULL OR char_length(motivo) <= 300),
    CONSTRAINT uq_recorrido_version_numero UNIQUE (flujo_id, numero)
);

ALTER TABLE recorrido_flujo
    ADD CONSTRAINT fk_recorrido_flujo_vigente FOREIGN KEY (version_vigente_id) REFERENCES recorrido_version (id);

-- Rastro de todo lo que se hace con un flujo. Solo inserción.
CREATE TABLE recorrido_auditoria (
    id         uuid PRIMARY KEY,
    flujo_id   uuid NOT NULL REFERENCES recorrido_flujo (id),
    accion     text NOT NULL CHECK (accion IN ('BORRADOR_CREADO', 'BORRADOR_GUARDADO', 'PUBLICADA', 'VUELTA_ATRAS', 'RETIRADA')),
    version_id uuid REFERENCES recorrido_version (id),
    actor      text NOT NULL,
    motivo     text CHECK (motivo IS NULL OR char_length(motivo) <= 300),
    -- Idempotency-Key de la consola: repetir la misma acción con la misma clave no la hace dos veces.
    clave      varchar(64),
    en         timestamp with time zone NOT NULL,
    CONSTRAINT uq_recorrido_auditoria_clave UNIQUE (flujo_id, clave)
);
CREATE INDEX ix_recorrido_auditoria_flujo ON recorrido_auditoria (flujo_id, en);

-- Proyección sin autoridad de la conversación de cada persona en cada campaña, desde el sobre recorrido.cambio.
-- recorrido_id es el del bot. ultimo_evento_id deduplica: un reenvío del mismo sobre no cambia nada. El teléfono
-- permite abrir la ficha (la clave del contacto se resuelve por teléfono); contacto_id queda para cuando exista.
CREATE TABLE recorrido_persona (
    recorrido_id         uuid PRIMARY KEY,
    campana_id           uuid NOT NULL REFERENCES campana (id),
    contacto_id          uuid,
    conversacion_id      uuid NOT NULL,
    telefono_normalizado text,
    version              integer NOT NULL,
    paso                 text NOT NULL,
    estado_canonico      text NOT NULL,
    abierto              boolean NOT NULL,
    motivo_cierre        text,
    actualizado_en       timestamp with time zone NOT NULL,
    -- entity_version del sobre que la dejó así: un sobre más viejo (reenvío fuera de orden) no la pisa.
    entidad_version      bigint NOT NULL DEFAULT 0,
    ultimo_evento_id     uuid NOT NULL UNIQUE
);
CREATE INDEX ix_recorrido_persona_campana_estado ON recorrido_persona (campana_id, estado_canonico);
CREATE INDEX ix_recorrido_persona_telefono ON recorrido_persona (telefono_normalizado);
