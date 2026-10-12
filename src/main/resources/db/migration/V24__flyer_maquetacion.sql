-- Flyers: la maquetación de cada versión en cada formato (specs/005-editor-flyer, data-model.md,
-- research R1, R4 y R5).
--
-- Una tabla nueva y nada más: solo aditiva. No toca ninguna tabla, columna ni restricción de V21,
-- V22 y V23; flyer_version sigue igual de inmutable. JSON como texto, porque los tests corren esto
-- sobre H2. No se despliega sin el respaldo previo de la base, como V21 a V23.

-- Lo que la persona movió, agrandó o pintó respecto del diseño, en una versión y un formato. Es lo
-- único de una versión que cambia (FR-124). Nace con el primer guardado o la primera descarga.
CREATE TABLE flyer_maquetacion (
    id                  uuid PRIMARY KEY,
    campana_id          uuid NOT NULL,
    version_id          uuid NOT NULL,
    formato             text NOT NULL,
    -- Solo los bloques cambiados, con solo sus campos cambiados (R1). '{}' si no hay ninguno.
    bloques             text NOT NULL DEFAULT '{}',
    -- #rrggbb; nulo deja el fondo del diseño.
    fondo               text,
    -- sha256 de bloques y fondo normalizados: un guardado con la misma no sube la revisión (FR-126).
    huella              text NOT NULL,
    -- Concurrencia optimista (R4): sube de uno en uno con cada guardado que cambia algo.
    revision            integer NOT NULL DEFAULT 0,
    actualizado_en      timestamp with time zone NOT NULL,
    actualizado_por     text NOT NULL,
    -- La última descarga de esta versión en este formato, y la revisión que tenía (R5, FR-123).
    descargada_en       timestamp with time zone,
    descargada_revision integer,
    creado_en           timestamp with time zone NOT NULL,
    -- Como fk_flyer_version_en_uso: una versión nunca recibe la maquetación de otra campaña.
    CONSTRAINT fk_flyer_maquetacion_version FOREIGN KEY (campana_id, version_id)
        REFERENCES flyer_version (campana_id, id),
    CONSTRAINT ck_flyer_maquetacion_formato CHECK (formato IN ('VERTICAL', 'CUADRADO', 'HISTORIA')),
    -- Una por formato: dos primeros guardados a la vez chocan aquí y el segundo recibe un 409 (R4).
    CONSTRAINT uq_flyer_maquetacion_formato UNIQUE (version_id, formato),
    CONSTRAINT ck_flyer_maquetacion_revision CHECK (revision >= 0),
    CONSTRAINT ck_flyer_maquetacion_descarga CHECK (descargada_revision IS NULL OR descargada_revision <= revision),
    CONSTRAINT ck_flyer_maquetacion_actor CHECK (char_length(actualizado_por) <= 60)
);
