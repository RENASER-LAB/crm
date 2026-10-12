-- Flyers de campaña (specs/003-flyers-de-campana, data-model.md).
--
-- Cuatro tablas nuevas y nada más: solo aditiva. Las reglas del modelo de datos van como CHECK,
-- igual que V17, para que la base las garantice aunque falle el código. JSON como texto, porque
-- los tests corren esto sobre H2.
--
-- No se despliega sin el respaldo previo de la base (tarea T051 de la especificación).

-- Cada versión del contenido es inmutable: corregir crea otra fila. Lo único que cambia de una
-- versión es su valoración (veredicto, motivo, valorado_en).
CREATE TABLE flyer_version (
    id                uuid PRIMARY KEY,
    campana_id        uuid NOT NULL REFERENCES campana (id),
    numero            integer NOT NULL CHECK (numero >= 1),
    angulo            text NOT NULL CHECK (angulo IN ('ESPEJO', 'RECUPERA', 'CASO')),
    -- Los campos de FR-002 (antetitulo, titular, bajada…). Sin fechas, horas ni sedes: esas las
    -- calcula el servidor desde la campaña en cada lectura.
    contenido         text NOT NULL,
    -- La dirección de foto (FR-037). Nula en una versión escrita a mano.
    foto_ideal        text,
    origen            text NOT NULL CHECK (origen IN ('IA', 'PERSONA')),
    -- La versión que se corrigió: solo existe en las escritas a mano.
    version_base_id   uuid REFERENCES flyer_version (id),
    sin_caso          boolean NOT NULL DEFAULT false,
    titular_sobra     integer CHECK (titular_sobra >= 0),
    veredicto         text CHECK (veredicto IN ('SIRVE', 'NO_SIRVE')),
    motivo_valoracion text CHECK (char_length(motivo_valoracion) <= 300),
    valorado_en       timestamp with time zone,
    -- Repetir la petición (doble clic, reintento) devuelve esta fila en vez de crear otra.
    id_peticion       uuid NOT NULL,
    creado_en         timestamp with time zone NOT NULL,
    CONSTRAINT uq_flyer_version_numero UNIQUE (campana_id, numero),
    CONSTRAINT uq_flyer_version_peticion UNIQUE (campana_id, id_peticion),
    -- Para que el flyer solo pueda poner en uso una versión de su propia campaña.
    CONSTRAINT uq_flyer_version_campana UNIQUE (campana_id, id),
    CONSTRAINT ck_flyer_version_base CHECK (version_base_id IS NULL OR origen = 'PERSONA')
);

-- Uno por campaña: lo que no cambia de versión a versión.
CREATE TABLE flyer (
    campana_id             uuid PRIMARY KEY REFERENCES campana (id),
    -- Una versión de esta misma campaña (la FK compuesta lo impone). Que no tenga hallazgos
    -- bloqueantes abiertos lo comprueba la aplicación.
    version_en_uso_id      uuid,
    -- JSON con ids de dia_evento. NULL significa todos los días de la campaña (FR-027).
    dias_anunciados        text,
    nombre_ponente         text CHECK (char_length(nombre_ponente) <= 60),
    -- Clave en el almacén: flyers/<campanaId>/<uuid>.<ext>. Privada: nunca una URL pública.
    foto_clave             text,
    -- Decidido por los primeros bytes, no por la extensión.
    foto_tipo              text CHECK (foto_tipo IN ('image/png', 'image/jpeg', 'image/webp')),
    -- Como mucho 7 340 032 (7 MB).
    foto_bytes             integer CHECK (foto_bytes BETWEEN 1 AND 7340032),
    foto_foco              text NOT NULL DEFAULT 'CENTRO' CHECK (foto_foco IN ('IZQUIERDA', 'CENTRO', 'DERECHA')),
    fondo_clave            text,
    fondo_escena           text CHECK (char_length(fondo_escena) <= 500),
    -- Huella de los datos de la campaña en la última descarga: si cambian, se avisa (R11).
    ultima_descarga_huella text,
    ultima_descarga_en     timestamp with time zone,
    creado_en              timestamp with time zone NOT NULL,
    actualizado_en         timestamp with time zone NOT NULL,
    CONSTRAINT fk_flyer_version_en_uso FOREIGN KEY (campana_id, version_en_uso_id)
        REFERENCES flyer_version (campana_id, id),
    -- La foto va entera o no va: clave, tipo y tamaño juntos.
    CONSTRAINT ck_flyer_foto CHECK (
        (foto_clave IS NULL AND foto_tipo IS NULL AND foto_bytes IS NULL)
        OR (foto_clave IS NOT NULL AND foto_tipo IS NOT NULL AND foto_bytes IS NOT NULL))
);

-- Fechas, horas, sedes o contactos de una versión que no cuadran con la campaña. Un hallazgo
-- abierto bloquea poner la versión en uso y descargarla; descartarlo exige un motivo, que queda.
CREATE TABLE flyer_hallazgo (
    id              uuid PRIMARY KEY,
    version_id      uuid NOT NULL REFERENCES flyer_version (id),
    -- Un valor de Hallazgo.Tipo (los de la revisión de campañas, más CONTACTO_EN_IMAGEN).
    tipo            text NOT NULL,
    severidad       text NOT NULL CHECK (severidad IN ('BLOQUEANTE', 'AVISO')),
    origen          text NOT NULL CHECK (origen IN ('DETERMINISTA', 'IA')),
    -- El campo del contenido donde está (titular, bajada, pie…) y el texto que lo provoca.
    campo           text NOT NULL,
    fragmento       text NOT NULL,
    -- Lo que dice la campaña, por ejemplo «sábado 26 de setiembre».
    esperado        text,
    estado          text NOT NULL CHECK (estado IN ('ABIERTO', 'DESCARTADO')),
    motivo_descarte text CHECK (char_length(motivo_descarte) <= 500),
    descartado_por  text,
    descartado_en   timestamp with time zone,
    CONSTRAINT ck_flyer_hallazgo_descarte CHECK (
        estado = 'ABIERTO'
        OR (motivo_descarte IS NOT NULL AND descartado_por IS NOT NULL AND descartado_en IS NOT NULL))
);
CREATE INDEX ix_flyer_hallazgo_version ON flyer_hallazgo (version_id);

-- Lo que costó la IA. Un costo desconocido es NULL, nunca 0 por defecto: un cero inventado es
-- peor que un hueco (FR-031).
CREATE TABLE uso_ia (
    id                   uuid PRIMARY KEY,
    campana_id           uuid NOT NULL REFERENCES campana (id),
    -- La versión que salió de este uso, si es texto.
    version_id           uuid REFERENCES flyer_version (id),
    tipo                 text NOT NULL CHECK (tipo IN ('TEXTO_FLYER', 'FONDO_FLYER')),
    -- Sin el proveedor (deepseek-flash): la clave de su tarifa en renaser.campanas.flyers.precios.
    modelo               text NOT NULL,
    tokens_entrada       integer CHECK (tokens_entrada >= 0),
    -- La parte de la entrada que el proveedor sirvió de su caché: se cobra más barata.
    tokens_entrada_cache integer CHECK (tokens_entrada_cache >= 0),
    tokens_salida        integer CHECK (tokens_salida >= 0),
    costo                numeric(12, 6) CHECK (costo >= 0),
    moneda               text NOT NULL DEFAULT 'USD' CHECK (moneda = 'USD'),
    creado_en            timestamp with time zone NOT NULL,
    CONSTRAINT ck_uso_ia_cache CHECK (
        tokens_entrada_cache IS NULL OR tokens_entrada IS NULL OR tokens_entrada_cache <= tokens_entrada)
);
CREATE INDEX ix_uso_ia_campana ON uso_ia (campana_id);
CREATE INDEX ix_uso_ia_version ON uso_ia (version_id);
