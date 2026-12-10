-- Difusión con plantilla (specs/Draft/046-difusion-con-plantilla): importar una lista de números con su «acepto» y mandarles,
-- por tandas, una plantilla aprobada por Meta. No editar una vez aplicada.
--
-- Solo aditiva y portable a H2: sin jsonb ni índices parciales; los objetos van como texto JSON, igual que en V63 y V54.

-- Una lista importada desde un Excel o un CSV, de una marca. «aceptaron» es el conteo del informe al importar.
CREATE TABLE lista_importada (
    id         uuid PRIMARY KEY,
    marca_id   uuid NOT NULL REFERENCES marca (id),
    nombre     text NOT NULL,
    archivo    text NOT NULL,
    filas      integer NOT NULL,
    aceptaron  integer NOT NULL,
    creado_por text NOT NULL,
    creado_en  timestamp with time zone NOT NULL
);
CREATE INDEX ix_lista_importada_marca ON lista_importada (marca_id, creado_en);

-- Las personas de la lista, con la evidencia de su permiso (archivo = la lista, fila, quién y cuándo importó). Las filas con
-- «no» se guardan pero nunca entran a un público. Importar no crea contactos ni conversaciones.
CREATE TABLE persona_importada (
    lista_id             uuid NOT NULL REFERENCES lista_importada (id),
    telefono_normalizado text NOT NULL,
    nombre               text NOT NULL,
    acepto               boolean NOT NULL,
    fila                 integer NOT NULL,
    -- Lo que vino en la columna fecha_aceptacion, si vino (aaaa-mm-dd cuando se entendió).
    fecha_aceptacion     text,
    CONSTRAINT pk_persona_importada PRIMARY KEY (lista_id, telefono_normalizado)
);

-- Una difusión: la plantilla, sus variables, el público (fuentes) y el número de salida. El estado no se guarda: está en
-- curso mientras queda algún envío pendiente. La clave de idempotencia hace que confirmar dos veces no duplique nada.
CREATE TABLE difusion (
    id               uuid PRIMARY KEY,
    marca_id         uuid NOT NULL REFERENCES marca (id),
    -- La cuenta del bot (el número) por la que sale. NULL = el número principal.
    cuenta_id        uuid,
    plantilla        text NOT NULL,
    idioma           text NOT NULL,
    -- {"1":"{nombre}","2":"texto"} y lo que se usa cuando falta el nombre.
    variables        text NOT NULL,
    respaldo_nombre  text,
    -- {"listas":["uuid"],"inscritosAnteriores":true}
    fuentes          text NOT NULL,
    -- Solo para la plantilla invitacion_evento: el evento y la campaña por la que se invita. El envío sale por /v1/interes
    -- para que «Sí, inscribirme» inscriba en esa campaña. NULL en cualquier otra plantilla.
    evento_id        uuid REFERENCES evento (id),
    campana_codigo   text,
    clave            text NOT NULL,
    creado_por       text NOT NULL,
    creado_en        timestamp with time zone NOT NULL,
    CONSTRAINT uq_difusion_clave UNIQUE (clave)
);
CREATE INDEX ix_difusion_marca ON difusion (marca_id, creado_en);

-- Un envío por persona y difusión (UNIQUE): su id es la Idempotency-Key que se le manda al bot, así que un reintento nunca
-- duplica el mensaje. El permiso (texto, versión, cuándo y evidencia) se congela aquí para que el reintento pese igual.
CREATE TABLE difusion_envio (
    id                   uuid PRIMARY KEY,
    difusion_id          uuid NOT NULL REFERENCES difusion (id),
    telefono_normalizado text NOT NULL,
    nombre               text NOT NULL,
    -- IMPORTADO_ACEPTO | INSCRITO_EVENTO
    origen               text NOT NULL CHECK (origen IN ('IMPORTADO_ACEPTO', 'INSCRITO_EVENTO')),
    evidencia            text NOT NULL,
    permiso_texto        text NOT NULL,
    permiso_version      text NOT NULL,
    permiso_aceptado_en  timestamp with time zone NOT NULL,
    estado               text NOT NULL CHECK (estado IN ('PENDIENTE', 'ENVIADO', 'NO_ENVIADO')),
    -- Lo que contestó el bot (PLANTILLA, MENSAJE, SUPRIMIDO o RECHAZADO) y su motivo.
    resultado            text,
    motivo               text,
    envio_id             text,
    -- A partir de cuándo se vuelve a pedir (calendario de contacto). NULL = ya.
    reintentar_desde     timestamp with time zone,
    -- Lo que contestó la persona (SI o NO) al botón de la plantilla y la entity_version del aviso: gana la más alta. Solo
    -- hay botón ligado en una invitación a un evento (evento_id de la difusión); si no, queda NULL.
    respondio            text CHECK (respondio IN ('SI', 'NO')),
    respuesta_version    bigint,
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL,
    CONSTRAINT uq_difusion_envio_telefono UNIQUE (difusion_id, telefono_normalizado)
);
CREATE INDEX ix_difusion_envio_pendiente ON difusion_envio (estado, reintentar_desde);
