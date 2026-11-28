-- Grupos, clases y testimonios (spec 044, G1 a G3 y G5 a G9). Solo agrega: sin filas ni interruptores, el CRM se comporta como antes.
-- Corre igual en H2 y Postgres (listas como «text ARRAY», sin jsonb, sin regex ni índices parciales). No editar una vez aplicada.

-- Interruptores (D-10): por campaña y por marca. Todo nace apagado.
ALTER TABLE campana ADD COLUMN publicador_asistido boolean NOT NULL DEFAULT false;
ALTER TABLE campana ADD COLUMN lecciones_activas boolean NOT NULL DEFAULT false;
ALTER TABLE marca ADD COLUMN pedir_testimonios boolean NOT NULL DEFAULT false;
-- Minutos del recordatorio y del aviso al jefe del publicador (FR-10): por defecto 30 y 60; el aviso siempre es posterior.
ALTER TABLE marca ADD COLUMN publicador_minutos_recordatorio integer NOT NULL DEFAULT 30
    CHECK (publicador_minutos_recordatorio BETWEEN 1 AND 120);
ALTER TABLE marca ADD COLUMN publicador_minutos_jefe integer NOT NULL DEFAULT 60
    CHECK (publicador_minutos_jefe BETWEEN 1 AND 120);
ALTER TABLE marca ADD CONSTRAINT ck_marca_publicador_minutos CHECK (publicador_minutos_jefe > publicador_minutos_recordatorio);

-- G1/G2 · quién publica en cada grupo: una administradora y un segundo administrador
CREATE TABLE grupo_whatsapp_admin (
    id        uuid PRIMARY KEY,
    grupo_id  uuid NOT NULL REFERENCES grupo_whatsapp (id),
    puesto    smallint NOT NULL CHECK (puesto IN (1, 2)),                       -- 1 administradora, 2 segundo administrador
    nombre    text NOT NULL CHECK (char_length(nombre) BETWEEN 1 AND 80),
    telefono  text NOT NULL CHECK (telefono LIKE '+%' AND char_length(telefono) BETWEEN 9 AND 16),   -- E.164 ya normalizado
    activo    boolean NOT NULL DEFAULT true,
    CONSTRAINT uq_grupo_admin_puesto UNIQUE (grupo_id, puesto));

-- G1 · el calendario de publicaciones por campaña
CREATE TABLE publicacion_grupo (
    id               uuid PRIMARY KEY,
    campana_id       uuid NOT NULL REFERENCES campana (id),
    grupo_id         uuid NOT NULL REFERENCES grupo_whatsapp (id),
    programada_para  timestamp with time zone NOT NULL,
    tipo             text NOT NULL CHECK (tipo IN ('TEXTO', 'IMAGEN', 'AUDIO')),
    redacciones      text ARRAY NOT NULL CHECK (cardinality(redacciones) BETWEEN 1 AND 3),     -- G9: de 1 a 3, cada una ≤ 1024 (se valida al entrar)
    material_id      uuid REFERENCES material (id),                                           -- obligatorio en IMAGEN y AUDIO
    estado           text NOT NULL DEFAULT 'PROGRAMADA'
        CHECK (estado IN ('PROGRAMADA', 'ENTREGADA', 'PUBLICADA', 'CANCELADA', 'SIN_ADMIN', 'FALLIDA')),
    entregada_en     timestamp with time zone, recordada_en timestamp with time zone,
    avisada_jefe_en  timestamp with time zone, publicada_en timestamp with time zone, publicada_por text,
    creada_por       text NOT NULL,
    revision         bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    CONSTRAINT ck_publicacion_material CHECK ((tipo = 'TEXTO') = (material_id IS NULL)));
CREATE INDEX ix_publicacion_vencida ON publicacion_grupo (estado, programada_para);
CREATE INDEX ix_publicacion_campana ON publicacion_grupo (campana_id, programada_para);

-- G1/FR-05 · el calendario que trae cada playbook, relativo a la fecha del evento (se copia con fechas reales)
CREATE TABLE plantilla_publicacion_grupo (
    id                 uuid PRIMARY KEY,
    campana_modelo_id  uuid NOT NULL REFERENCES campana (id),                 -- la campaña modelo del playbook
    grupo_id           uuid REFERENCES grupo_whatsapp (id),                   -- NULL = el grupo de la campaña que se crea
    dias_desde_evento  integer NOT NULL CHECK (dias_desde_evento BETWEEN -30 AND 30),
    hora               time NOT NULL,
    tipo               text NOT NULL CHECK (tipo IN ('TEXTO', 'IMAGEN', 'AUDIO')),
    redacciones        text ARRAY NOT NULL CHECK (cardinality(redacciones) BETWEEN 1 AND 3));

-- G5/G6 · las lecciones de una campaña (y el pedido de resumen, que es un tipo de lección)
CREATE TABLE leccion (
    id                  uuid PRIMARY KEY,
    campana_id          uuid NOT NULL REFERENCES campana (id),
    orden               integer NOT NULL CHECK (orden BETWEEN 1 AND 30),
    dias_despues        integer NOT NULL CHECK (dias_despues BETWEEN 0 AND 120),
    hora                time NOT NULL,
    tipo                text NOT NULL DEFAULT 'LECCION' CHECK (tipo IN ('LECCION', 'PEDIDO_RESUMEN')),
    titulo              text NOT NULL CHECK (char_length(titulo) BETWEEN 1 AND 80),
    redacciones         text ARRAY NOT NULL CHECK (cardinality(redacciones) BETWEEN 1 AND 3),   -- G9
    pregunta            text NOT NULL CHECK (char_length(pregunta) BETWEEN 3 AND 200 AND pregunta LIKE '%?'),   -- FR-18
    material_id         uuid REFERENCES material (id),                                          -- audio, video, PDF o imagen; NULL = solo texto
    plantilla_respaldo  text,
    activa              boolean NOT NULL DEFAULT true,
    creada_en           timestamp with time zone NOT NULL,
    revision            bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    CONSTRAINT uq_leccion_orden UNIQUE (campana_id, orden));

-- FR-21 · lecciones de audio que esperan a que la persona responda para entregarse como mensaje libre
CREATE TABLE leccion_pendiente (
    asistente_id  uuid NOT NULL REFERENCES asistente (id),
    leccion_id    uuid NOT NULL REFERENCES leccion (id),
    desde         timestamp with time zone NOT NULL,
    entregada_en  timestamp with time zone,
    PRIMARY KEY (asistente_id, leccion_id));

-- G8 · el banco de testimonios (nunca guarda teléfono: la persona se identifica por la referencia de su conversación)
CREATE TABLE testimonio (
    id                      uuid PRIMARY KEY,
    marca_id                uuid NOT NULL REFERENCES marca (id),
    campana_id              uuid REFERENCES campana (id),
    programa                text CHECK (programa IS NULL OR char_length(programa) <= 120),
    asistente_id            uuid REFERENCES asistente (id),
    conversacion_ref        text NOT NULL,
    nombre_publico          text CHECK (nombre_publico IS NULL OR char_length(nombre_publico) <= 80),
    permiso                 text CHECK (permiso IS NULL OR permiso IN ('CON_NOMBRE', 'ANONIMO', 'SIN_PERMISO')),
    permiso_evidencia       text,                                                -- JSON {texto, hora, version_pregunta, via}
    permiso_en              timestamp with time zone,
    estado                  text NOT NULL DEFAULT 'RESUMEN'
        CHECK (estado IN ('RESUMEN', 'CON_PERMISO', 'CON_ARCHIVO', 'PUBLICABLE', 'REVOCADO')),
    resumen                 text,
    archivo_clave           text, archivo_mime text,
    archivo_bytes           bigint CHECK (archivo_bytes IS NULL OR archivo_bytes <= 16777216),
    transcripcion           text,
    transcripcion_origen    text CHECK (transcripcion_origen IS NULL OR transcripcion_origen IN ('MANUAL', 'STT')),
    creado_en               timestamp with time zone NOT NULL,
    actualizado_en          timestamp with time zone NOT NULL,
    revoca_en               timestamp with time zone,
    borrar_archivo_antes_de timestamp with time zone,
    revision                bigint NOT NULL DEFAULT 1 CHECK (revision > 0),
    CONSTRAINT ck_testimonio_nombre CHECK (permiso = 'CON_NOMBRE' OR nombre_publico IS NULL),   -- el anónimo nunca lleva nombre
    CONSTRAINT uq_testimonio_conversacion UNIQUE (conversacion_ref, campana_id));
CREATE INDEX ix_testimonio_banco ON testimonio (marca_id, permiso, estado);

-- G9 · la bienvenida admite de 1 a 3 redacciones del texto (la columna «texto» sigue siendo la primera: compatibilidad)
ALTER TABLE bienvenida_paso ADD COLUMN redacciones_extra text ARRAY NOT NULL DEFAULT CAST(ARRAY[] AS text ARRAY)
    CHECK (cardinality(redacciones_extra) <= 2);
