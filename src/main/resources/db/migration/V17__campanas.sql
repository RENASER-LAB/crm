-- Campañas: evento → campaña (día opcional) → variante → versión del HTML.
-- (specs/001-campanas-landing-html/data-model.md, v2)
--
-- El HTML vive en S3. Aquí va solo lo necesario para encontrarlo (clave_objeto) y comprobarlo
-- (sha256, bytes). Los ids nuevos son UUIDv7 generados en Java. Los JSON van como texto, igual
-- que en V11 y V14, porque los tests corren esta migración sobre H2.
--
-- Solo aditiva: las tablas existentes ganan columnas nullable y nada cambia de comportamiento.

CREATE TABLE campana (
    id             uuid PRIMARY KEY,
    evento_id      uuid NOT NULL REFERENCES evento (id),
    -- La campaña de un día (RENASER WEEK: una por día). NULL = todo el evento.
    dia_evento_id  uuid REFERENCES dia_evento (id),
    nombre         text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 120),
    -- Mismo espacio que campana_variante.codigo: (c:<codigo>) nunca es ambiguo.
    codigo         text NOT NULL UNIQUE,
    estado         text NOT NULL CHECK (estado IN ('ACTIVA', 'ARCHIVADA')),
    -- Ruta del bot propia. Apagada: la campaña usa la ruta del evento.
    ruta_activa    boolean NOT NULL DEFAULT false,
    saludo_wa      text,
    creado_por     text NOT NULL,
    creado_en      timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_campana_nombre UNIQUE (evento_id, nombre)
);
CREATE INDEX ix_campana_evento ON campana (evento_id);

CREATE TABLE campana_variante (
    id               uuid PRIMARY KEY,
    campana_id       uuid NOT NULL REFERENCES campana (id),
    nombre           text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 80),
    codigo           text NOT NULL UNIQUE,
    estado           text NOT NULL CHECK (estado IN ('ACTIVA', 'ARCHIVADA')),
    version_vigente  integer,
    -- La que se descarga como HTML final.
    version_aprobada integer,
    -- [{"etiqueta":"…","diaEventoId":"…","confirmado":true,"confianza":1.0}]
    mapeo            text NOT NULL DEFAULT '[]',
    -- Foto del mapeo en el momento de aprobar: el HTML final de la aprobada no cambia aunque luego
    -- se reconfirme el mapeo para una versión más nueva.
    mapeo_aprobado   text,
    saludo_wa        text,
    duplicada_de     uuid REFERENCES campana_variante (id),
    creado_por       text NOT NULL,
    creado_en        timestamp with time zone NOT NULL,
    actualizado_en   timestamp with time zone NOT NULL,
    CONSTRAINT uq_variante_nombre UNIQUE (campana_id, nombre)
);
CREATE INDEX ix_variante_campana ON campana_variante (campana_id);

CREATE TABLE campana_version (
    id           uuid PRIMARY KEY,
    variante_id  uuid NOT NULL REFERENCES campana_variante (id),
    numero       integer NOT NULL,
    clave_objeto text NOT NULL,
    sha256       char(64) NOT NULL,
    bytes        integer NOT NULL CHECK (bytes > 0 AND bytes <= 5242880),
    -- Etiquetas del <select id="session"> tal y como salen en el HTML.
    opciones     text NOT NULL DEFAULT '[]',
    subido_por   text NOT NULL,
    subido_en    timestamp with time zone NOT NULL,
    CONSTRAINT uq_version_numero UNIQUE (variante_id, numero)
);
CREATE INDEX ix_version_variante ON campana_version (variante_id);

CREATE TABLE campana_revision (
    id              uuid PRIMARY KEY,
    version_id      uuid NOT NULL REFERENCES campana_version (id),
    estado          text NOT NULL CHECK (estado IN ('EN_CURSO', 'SIN_HALLAZGOS', 'CON_HALLAZGOS', 'NO_DISPONIBLE')),
    -- sha256 de sede, dirección, zona y días del evento al revisar. Si ya no coincide, la
    -- revisión se muestra DESACTUALIZADA (se calcula al leer).
    huella_evento   char(64) NOT NULL,
    motor           text NOT NULL,
    mapeo_propuesto text,
    error           text,
    iniciada_en     timestamp with time zone NOT NULL,
    terminada_en    timestamp with time zone
);
CREATE INDEX ix_revision_version ON campana_revision (version_id);

CREATE TABLE campana_hallazgo (
    id              uuid PRIMARY KEY,
    revision_id     uuid NOT NULL REFERENCES campana_revision (id),
    tipo            text NOT NULL,
    severidad       text NOT NULL CHECK (severidad IN ('BLOQUEANTE', 'AVISO')),
    origen          text NOT NULL CHECK (origen IN ('DETERMINISTA', 'IA')),
    fragmento       text NOT NULL,
    esperado        text NOT NULL,
    sugerencia      text NOT NULL,
    estado          text NOT NULL CHECK (estado IN ('ABIERTO', 'DESCARTADO', 'RESUELTO')),
    motivo_descarte text,
    descartado_por  text,
    descartado_en   timestamp with time zone,
    -- Un descarte sin motivo ni autor es saltarse la revisión, no descartar.
    CONSTRAINT ck_hallazgo_descarte CHECK (
        estado <> 'DESCARTADO'
        OR (motivo_descarte IS NOT NULL AND descartado_por IS NOT NULL AND descartado_en IS NOT NULL))
);
CREATE INDEX ix_hallazgo_revision ON campana_hallazgo (revision_id);

CREATE TABLE campana_atribucion (
    id              uuid PRIMARY KEY,
    asistente_id    uuid NOT NULL REFERENCES asistente (id),
    campana_id      uuid NOT NULL REFERENCES campana (id),
    -- NULL: llegó por el enlace general de la campaña, sin variante.
    variante_id     uuid REFERENCES campana_variante (id),
    version_numero  integer,
    canal           text NOT NULL CHECK (canal IN ('LANDING', 'WHATSAPP')),
    primera         boolean NOT NULL,
    desde_archivada boolean NOT NULL,
    utm             text NOT NULL DEFAULT '{}',
    creado_en       timestamp with time zone NOT NULL,
    CONSTRAINT uq_atribucion UNIQUE (asistente_id, campana_id, variante_id)
);
CREATE INDEX ix_atribucion_asistente ON campana_atribucion (asistente_id);
CREATE INDEX ix_atribucion_campana ON campana_atribucion (campana_id);

-- Ruta del bot por campaña: las mismas respuestas encadenadas de V11/V13, con dueño campaña. Una
-- respuesta de campaña lleva también el evento_id de su campaña (los botones INSCRIBIRME,
-- UBICACION y HORARIO lo usan). Las consultas por evento filtran campana_id IS NULL.
ALTER TABLE bot_respuesta ADD COLUMN campana_id uuid REFERENCES campana (id);
CREATE INDEX ix_bot_respuesta_campana ON bot_respuesta (campana_id);

-- De dónde viene cada quien: sin FK, como el resto de bot_recorrido (la historia sobrevive).
ALTER TABLE bot_recorrido ADD COLUMN campana_id uuid;
ALTER TABLE bot_recorrido ADD COLUMN variante_id uuid;
ALTER TABLE interesado ADD COLUMN campana_id uuid;
ALTER TABLE interesado ADD COLUMN variante_id uuid;

-- La inscripción por chat que empezó en una campaña termina atribuida y en su día.
ALTER TABLE inscripcion_chat ADD COLUMN campana_id uuid;
ALTER TABLE inscripcion_chat ADD COLUMN variante_id uuid;
ALTER TABLE inscripcion_chat ADD COLUMN dia_evento_id uuid;
