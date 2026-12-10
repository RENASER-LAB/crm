-- Invitaciones a un evento para quienes ya le escribieron al número de WhatsApp de la marca (specs/034-invitaciones-eventos).
-- No editar una vez aplicada.
--
-- Una fila por persona y evento: la invitación se hace una sola vez (UNIQUE). El id es también el interes_mensaje_id que se
-- le manda al bot (POST /v1/interes), o sea la Idempotency-Key: un reintento nunca duplica el mensaje.
-- Solo aditiva y portable a H2.
CREATE TABLE invitacion (
    id                   uuid PRIMARY KEY,
    evento_id            uuid NOT NULL REFERENCES evento (id),
    telefono_normalizado text NOT NULL,
    nombre               text NOT NULL,
    -- La cuenta del bot (el número) por la que sale. NULL = el número principal.
    cuenta_id            uuid,
    campana_codigo       text NOT NULL,
    estado               text NOT NULL CHECK (estado IN ('PENDIENTE', 'ENVIADA', 'NO_ENVIADA')),
    -- Lo que contestó el bot (PLANTILLA, MENSAJE, OMITIDO_YA_CONVERSA, SUPRIMIDO o RECHAZADO) y su motivo.
    resultado            text,
    motivo               text,
    envio_id             text,
    -- A partir de cuándo se vuelve a pedir (calendario de contacto). NULL = ya.
    reintentar_desde     timestamp with time zone,
    -- Lo que contestó la persona (SI o NO) y la entity_version del aviso: gana la versión más alta.
    respondio            text CHECK (respondio IN ('SI', 'NO')),
    respuesta_version    bigint,
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL,
    CONSTRAINT uq_invitacion_evento_telefono UNIQUE (evento_id, telefono_normalizado)
);
CREATE INDEX ix_invitacion_pendiente ON invitacion (estado, reintentar_desde);
