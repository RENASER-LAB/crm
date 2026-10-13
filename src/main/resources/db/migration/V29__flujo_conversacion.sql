-- Respuestas de WhatsApp Flows que informa el servicio de conversación (PAR-04): encuesta
-- feedback_evento y seleccion_dias. Solo aditiva y apagada por defecto, como V24/V25/V28: sin
-- credenciales de integración nadie llega aquí. Corre también sobre H2 en los tests.
--
-- Una fila por event_id con su resultado. El efecto (feedback, días) lo aplica el listener del bot
-- heredado; las respuestas no se copian aquí.
CREATE TABLE conversacion_flujo (
    ambito               text NOT NULL,
    event_id             uuid NOT NULL,
    account_id           uuid NOT NULL,
    request_hash         varchar(64) NOT NULL,
    flujo_id             uuid NOT NULL,
    telefono_normalizado text NOT NULL,
    flow_name            text NOT NULL,
    -- El del flow_token, aunque no sea de este teléfono (queda RECHAZADO).
    asistente_id         uuid NOT NULL,
    message_id           uuid NOT NULL,
    estado               text NOT NULL CHECK (estado IN ('APLICADO', 'RECHAZADO')),
    reason               text,
    resultado_json       text NOT NULL,
    creado_en            timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, event_id)
);
CREATE INDEX ix_conversacion_flujo_asistente ON conversacion_flujo (asistente_id);
