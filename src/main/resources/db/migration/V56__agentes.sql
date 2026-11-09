-- Agentes del CRM, Sprint 1: tareas, contexto, propuesta, validación y decisión (specs/028-agentes-reportes).
-- No editar una vez aplicada.
--
-- Solo aditiva y portable a H2: sin índices parciales ni jsonb; el JSON del contexto va como texto.
-- La tarea es genérica (alcance_tipo + alcance_id): hoy solo EVENTO; PROYECTO y CUENTA llegan con la spec 029 sin
-- cambiar tablas.

-- Una tarea por clave: tipo + alcance + semana. Pedirla otra vez devuelve la misma; «regenerar» agrega una propuesta.
CREATE TABLE agente_tarea (
    id             uuid PRIMARY KEY,
    tipo           text NOT NULL CHECK (tipo IN ('PROYECTO')),
    alcance_tipo   text NOT NULL CHECK (alcance_tipo IN ('EVENTO', 'PROYECTO', 'CUENTA')),
    alcance_id     uuid NOT NULL,
    -- Lunes a domingo, fechas de Lima, ambas incluidas.
    desde          date NOT NULL,
    hasta          date NOT NULL CHECK (hasta >= desde),
    estado         text NOT NULL CHECK (estado IN ('PENDIENTE', 'EN_CURSO', 'LISTA', 'FALLIDA', 'PAUSADA_POR_TOPE')),
    -- Por qué quedó FALLIDA o PAUSADA_POR_TOPE, dicho para personas. Nunca datos personales.
    motivo         text,
    intentos       integer NOT NULL DEFAULT 0,
    -- true desde «Regenerar» hasta que sale una propuesta nueva: entonces no se omite la IA aunque las cifras no hayan cambiado.
    regenerar      boolean NOT NULL DEFAULT false,
    creada_en      timestamp with time zone NOT NULL,
    actualizada_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_agente_tarea UNIQUE (tipo, alcance_tipo, alcance_id, desde)
);
CREATE INDEX ix_agente_tarea_estado ON agente_tarea (estado, creada_en);
CREATE INDEX ix_agente_tarea_alcance ON agente_tarea (alcance_tipo, alcance_id, desde);

-- Las cifras que calculó Spring antes de llamar a la IA y su huella SHA-256: lo único que la IA puede citar.
CREATE TABLE agente_contexto (
    id                    uuid PRIMARY KEY,
    tarea_id              uuid NOT NULL REFERENCES agente_tarea (id),
    -- JSON: nombre, acceso, cifras y desglose.
    contenido             text NOT NULL,
    huella                varchar(64) NOT NULL,
    instrucciones_version text NOT NULL,
    creado_en             timestamp with time zone NOT NULL
);
CREATE INDEX ix_agente_contexto_tarea ON agente_contexto (tarea_id, creado_en);

-- Lo que redactó la IA. Una tarea puede tener varias (regenerar).
CREATE TABLE agente_propuesta (
    id             uuid PRIMARY KEY,
    tarea_id       uuid NOT NULL REFERENCES agente_tarea (id),
    contexto_id    uuid NOT NULL REFERENCES agente_contexto (id),
    texto          text NOT NULL,
    -- SUSCRIPCION, CLAVE_API o NINGUNO (contrato del agente).
    proveedor      text NOT NULL,
    modelo         text,
    esfuerzo       text,
    tokens_entrada integer,
    tokens_salida  integer,
    costo_usd      numeric(12, 6) NOT NULL DEFAULT 0,
    creada_en      timestamp with time zone NOT NULL
);
CREATE INDEX ix_agente_propuesta_tarea ON agente_propuesta (tarea_id, creada_en);
CREATE INDEX ix_agente_propuesta_creada ON agente_propuesta (creada_en);

-- Lo que dijo el Validador (reglas puras, sin IA) de una propuesta.
CREATE TABLE agente_validacion (
    id           uuid PRIMARY KEY,
    propuesta_id uuid NOT NULL REFERENCES agente_propuesta (id),
    resultado    text NOT NULL CHECK (resultado IN ('AUTOMATICO', 'REVISION', 'BLOQUEADO')),
    -- La regla que decidió (CIFRA_NO_CALCULADA, DATO_PERSONAL…); OK si todo pasó.
    regla        text NOT NULL,
    detalle      text,
    creada_en    timestamp with time zone NOT NULL
);
CREATE INDEX ix_agente_validacion_propuesta ON agente_validacion (propuesta_id);

-- Quién dio por buena o descartó una propuesta (el sistema, si fue AUTOMATICO), con la huella del texto final.
CREATE TABLE agente_decision (
    id           uuid PRIMARY KEY,
    propuesta_id uuid NOT NULL REFERENCES agente_propuesta (id),
    quien        text NOT NULL,
    accion       text NOT NULL CHECK (accion IN ('APROBADA', 'DESCARTADA')),
    texto_final  text,
    huella       varchar(64),
    decidida_en  timestamp with time zone NOT NULL
);
CREATE INDEX ix_agente_decision_propuesta ON agente_decision (propuesta_id);
