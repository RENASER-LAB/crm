-- Cupos por campaña con reserva temporal y lista de espera (specs/023-cupos-y-reserva). No editar una vez aplicada.
--
-- Solo aditiva y portable a H2: sin índices parciales ni jsonb. El cupo de una persona en una campaña es UNA fila que
-- cambia de estado (RESERVADO -> OCUPADO -> LIBERADO), así «quién ya reservó antes» queda registrado sin otra tabla.

-- Cuánto dura la reserva según cómo paga la persona. NULL = el valor por defecto de application.yaml.
ALTER TABLE campana ADD COLUMN reserva_link_min integer
    CONSTRAINT ck_campana_reserva_link CHECK (reserva_link_min IS NULL OR reserva_link_min BETWEEN 1 AND 1440);
ALTER TABLE campana ADD COLUMN reserva_cip_min integer
    CONSTRAINT ck_campana_reserva_cip CHECK (reserva_cip_min IS NULL OR reserva_cip_min BETWEEN 1 AND 1440);

CREATE TABLE cupo (
    id             uuid PRIMARY KEY,
    campana_id     uuid NOT NULL REFERENCES campana (id),
    asistente_id   uuid NOT NULL REFERENCES asistente (id),
    estado         text NOT NULL CHECK (estado IN ('RESERVADO', 'OCUPADO', 'LIBERADO')),
    -- LINK (Yape o tarjeta) o CIP (PagoEfectivo); NULL en los cupos de un evento gratuito.
    medio          text CHECK (medio IN ('LINK', 'CIP')),
    creado_en      timestamp with time zone NOT NULL,
    -- Solo en RESERVADO: cuándo se suelta si no paga.
    vence_en       timestamp with time zone,
    actualizado_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_cupo_persona UNIQUE (campana_id, asistente_id)
);
CREATE INDEX ix_cupo_campana ON cupo (campana_id, estado, vence_en);

CREATE TABLE lista_espera (
    id             uuid PRIMARY KEY,
    campana_id     uuid NOT NULL REFERENCES campana (id),
    asistente_id   uuid NOT NULL REFERENCES asistente (id),
    estado         text NOT NULL CHECK (estado IN ('ESPERANDO', 'ATENDIDA', 'RETIRADA')),
    -- 1 = ya había reservado o pagado antes (se le vence el tiempo o se le devuelve el pago): pasa delante.
    prioridad      smallint NOT NULL DEFAULT 0,
    desde          timestamp with time zone NOT NULL,
    actualizada_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_espera_persona UNIQUE (campana_id, asistente_id)
);
CREATE INDEX ix_lista_espera_cola ON lista_espera (campana_id, estado, prioridad, desde);

-- Devoluciones de pagos que llegaron sin cupo (red de seguridad). Una por orden; la tarea las reintenta hasta lograrlas.
CREATE TABLE devolucion (
    id          uuid PRIMARY KEY,
    orden_id    uuid NOT NULL UNIQUE REFERENCES orden_pago (id),
    motivo      text NOT NULL,
    -- EQUIPO: la pasarela no devuelve por API ese método (CIP, tarjeta sin transactionId): lo hace una persona.
    estado      text NOT NULL CHECK (estado IN ('PENDIENTE', 'HECHA', 'EQUIPO')),
    intentos    integer NOT NULL DEFAULT 0,
    avisada     boolean NOT NULL DEFAULT false,
    creada_en   timestamp with time zone NOT NULL,
    hecha_en    timestamp with time zone
);
