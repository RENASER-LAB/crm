-- Interesados de la landing: quien dejó nombre y celular, marcó la casilla y no terminó de registrarse
-- (specs/026-interesados-landing). No editar una vez aplicada.
--
-- Solo aditiva y portable a H2: sin índices parciales ni jsonb; las listas van como texto JSON. Ojo con los nombres: la
-- tabla «interesado» de V12 son las personas que escribieron al bot y no es esta; la de la landing es «interesado_landing».

-- Un mensaje que el CRM le pide al bot para una persona, por un número de WhatsApp. Se escribe antes de llamar al bot
-- (PENDIENTE) para que un reintento use el mismo id como Idempotency-Key y nunca salgan dos.
CREATE TABLE interes_mensaje (
    id                   uuid PRIMARY KEY,
    telefono_normalizado text NOT NULL,
    nombre               text NOT NULL,
    -- La cuenta del bot que lo envía (la del número del evento, orden 0). NULL = el número principal.
    cuenta_id            uuid,
    -- [«uuid del evento», …] en el orden en que se nombran.
    eventos              text NOT NULL,
    -- interes_evento o interes_evento_dia.
    plantilla            text NOT NULL,
    -- La petición tal como se le manda al bot (JSON), para que un reintento sea idéntico.
    solicitud            text NOT NULL,
    estado               text NOT NULL CHECK (estado IN ('PENDIENTE', 'ENVIADO', 'OMITIDO', 'SUPRIMIDO', 'RECHAZADO', 'VENCIDO')),
    -- Lo que contestó el bot: PLANTILLA, MENSAJE, OMITIDO_YA_CONVERSA, SUPRIMIDO o RECHAZADO.
    resultado            text,
    motivo               text,
    envio_id             text,
    -- Lo último que contestó la persona (SI o NO) y la entity_version del aviso: gana la versión más alta.
    respuesta            text,
    respuesta_version    bigint,
    intentos             integer NOT NULL DEFAULT 0,
    -- A partir de cuándo toca enviarlo; el reintento cuenta 2 horas desde aquí.
    debido_en            timestamp with time zone NOT NULL,
    proximo_intento_en   timestamp with time zone NOT NULL,
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL
);
CREATE INDEX ix_interes_mensaje_telefono ON interes_mensaje (telefono_normalizado, creado_en);
CREATE INDEX ix_interes_mensaje_pendiente ON interes_mensaje (estado, proximo_intento_en);

-- Una fila por celular y evento. Volver a llenar la landing solo actualiza nombre, etapa y última actividad.
CREATE TABLE interesado_landing (
    id                   uuid PRIMARY KEY,
    telefono_normalizado text NOT NULL,
    evento_id            uuid NOT NULL REFERENCES evento (id),
    nombre               text NOT NULL,
    -- La más avanzada que alcanzó; nunca baja. REGISTRADO no existe aquí: es tener un asistente (INSCRITO).
    etapa                text NOT NULL CHECK (etapa IN ('DATOS', 'DIA')),
    dia                  date,
    -- Identifica la visita (la guarda la landing en sessionStorage) para retirar lo suyo al desmarcar la casilla.
    clave                text NOT NULL,
    -- Código de la campaña o variante de la landing (origen.campana).
    campana_codigo       text,
    consentimiento_version text NOT NULL,
    consentimiento_texto text NOT NULL,
    consentimiento_en    timestamp with time zone NOT NULL,
    consentimiento_ip    text,
    origen               text NOT NULL DEFAULT 'LANDING',
    utm_source           text,
    utm_campaign         text,
    utm_content          text,
    ctwa_clid            text,
    estado               text NOT NULL CHECK (estado IN ('ESPERANDO', 'OFRECIDO', 'INSCRITO', 'DESCARTADO', 'RETIRADO', 'SUPRIMIDO', 'VENCIDO')),
    motivo               text,
    ultima_actividad     timestamp with time zone NOT NULL,
    -- El mensaje en que se ofreció (o en que va a salir).
    interes_mensaje_id   uuid REFERENCES interes_mensaje (id),
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL,
    CONSTRAINT uq_interesado_landing UNIQUE (telefono_normalizado, evento_id)
);
CREATE INDEX ix_interesado_landing_clave ON interesado_landing (clave);
CREATE INDEX ix_interesado_landing_estado ON interesado_landing (estado, ultima_actividad);
CREATE INDEX ix_interesado_landing_mensaje ON interesado_landing (interes_mensaje_id);

-- Respuestas de la persona que informa el bot (interes.respuesta): una fila por event_id, para deduplicar y devolver lo
-- mismo si el bot repite el aviso. Igual que conversacion_atribucion (V31).
CREATE TABLE interes_respuesta_evento (
    ambito             text NOT NULL,
    event_id           uuid NOT NULL,
    account_id         uuid NOT NULL,
    request_hash       varchar(64) NOT NULL,
    interes_mensaje_id uuid NOT NULL,
    respuesta          text NOT NULL CHECK (respuesta IN ('SI', 'NO')),
    estado             text NOT NULL CHECK (estado IN ('APLICADO', 'IGNORADO')),
    resultado_json     text NOT NULL,
    creado_en          timestamp with time zone NOT NULL,
    PRIMARY KEY (ambito, event_id)
);
