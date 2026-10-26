-- Bienvenida por evento al confirmarse (specs/019-bienvenida-por-evento). No editar una vez aplicada.
--
-- Solo aditiva. Una bienvenida por campaña (la suya) o por evento (la de respaldo), de 1 a 5 mensajes en orden.
-- Portable a H2: sin jsonb ni índices parciales; «una por dueño» con UNIQUE (dueno, dueno_id).

CREATE TABLE bienvenida (
    id             uuid PRIMARY KEY,
    -- CAMPANA: la de esa campaña. EVENTO: la de respaldo de sus campañas (y de quien llegó sin campaña).
    dueno          text NOT NULL CHECK (dueno IN ('CAMPANA', 'EVENTO')),
    dueno_id       uuid NOT NULL,
    -- Antes o después de la entrada con QR: lo elige el equipo.
    orden          text NOT NULL DEFAULT 'ANTES_DE_LA_ENTRADA'
                   CHECK (orden IN ('ANTES_DE_LA_ENTRADA', 'DESPUES_DE_LA_ENTRADA')),
    actualizada_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_bienvenida_dueno UNIQUE (dueno, dueno_id)
);

CREATE TABLE bienvenida_paso (
    bienvenida_id      uuid NOT NULL REFERENCES bienvenida (id) ON DELETE CASCADE,
    posicion           integer NOT NULL CHECK (posicion BETWEEN 1 AND 5),
    tipo               text NOT NULL CHECK (tipo IN ('TEXTO', 'IMAGEN', 'VIDEO', 'DOCUMENTO')),
    texto              text CHECK (texto IS NULL OR char_length(texto) <= 1024),
    -- El archivo vive en el almacén de campañas (disco o S3); aquí, su clave y lo que se valida al enviar.
    archivo_clave      text,
    archivo_nombre     text,
    archivo_mime       text,
    archivo_bytes      bigint,
    -- Plantilla aprobada para cuando la ventana de 24 h está cerrada; NULL = ese paso no sale fuera de la ventana.
    plantilla_respaldo text,
    PRIMARY KEY (bienvenida_id, posicion),
    CHECK ((tipo = 'TEXTO') = (archivo_clave IS NULL))
);
