-- Atribuciones de campaña que informa el servicio de conversación (PAR-06): el enlace (c:…) con el
-- que escribió la persona. Solo aditiva y apagada por defecto, como V26/V27: sin credenciales de
-- integración nadie llega aquí. Corre también sobre H2 en los tests. JSON como texto.
--
-- Una fila por event_id: deduplicación y resultado se guardan con el efecto (interesado con su
-- campaña y paso CAMPANA_ENTRADA del recorrido), igual que conversacion_observacion.
CREATE TABLE conversacion_atribucion (
    ambito               text NOT NULL,
    event_id             uuid NOT NULL,
    account_id           uuid NOT NULL,
    request_hash         varchar(64) NOT NULL,
    atribucion_id        uuid NOT NULL,
    telefono_normalizado text NOT NULL,
    codigo               text NOT NULL,
    message_id           uuid NOT NULL,
    -- NULL si el código no corresponde a ninguna campaña ni variante.
    evento_id            uuid,
    campana_id           uuid,
    variante_id          uuid,
    estado               text NOT NULL CHECK (estado IN ('APLICADO', 'RECHAZADO')),
    reason               text,
    resultado_json       text NOT NULL,
    creado_en            timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, event_id)
);
CREATE INDEX ix_conversacion_atribucion_telefono ON conversacion_atribucion (telefono_normalizado);
