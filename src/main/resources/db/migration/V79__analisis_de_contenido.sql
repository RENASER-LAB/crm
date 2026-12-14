-- Análisis de videos y flyers publicados (specs/Draft/050-analisis-videos-flyers, plan «Tablas»): lo que se lee de Meta
-- una vez al día (o «Actualizar ahora») y la explicación que da la IA. No editar una vez aplicada.
--
-- Solo aditiva y portable a PostgreSQL y a H2: ninguna tabla existente cambia y no hay índices parciales ni tipos
-- propios de PostgreSQL. Una cifra que Meta no dio queda NULL: nunca un 0 inventado (FR-012). La clave de Meta no se
-- guarda en ninguna de estas tablas.

-- Cada lectura de Meta. «en_curso» vale true mientras corre y NULL cuando termina, con UNIQUE (en_curso): los NULL no
-- chocan entre sí en ninguno de los dos motores (mismo truco que redes_tiktok_conexion.vigente en V33), y así nunca
-- corren dos lecturas a la vez. El CHECK impide que «en_curso» y «estado» digan cosas distintas.
CREATE TABLE analisis_lectura (
    id        uuid PRIMARY KEY,
    inicio    timestamp with time zone NOT NULL,
    fin       timestamp with time zone,
    estado    text NOT NULL,
    -- PROGRAMADA (la hora) | A_PEDIDO («Actualizar ahora»)
    origen    text NOT NULL,
    en_curso  boolean,
    -- Por qué falló entera (FALLIDA), dicho para personas: nunca la clave de Meta ni el texto de una publicación.
    motivo      text,
    -- Lo que se vio de la clave al hacer la lectura (falta, no vale, es temporal o le falta un permiso); nulo si está bien.
    aviso_clave text,
    CONSTRAINT ck_analisis_lectura_estado CHECK (estado IN ('EN_CURSO', 'COMPLETA', 'PARCIAL', 'FALLIDA')),
    CONSTRAINT ck_analisis_lectura_origen CHECK (origen IN ('PROGRAMADA', 'A_PEDIDO')),
    CONSTRAINT ck_analisis_lectura_en_curso CHECK (
        (estado = 'EN_CURSO' AND en_curso IS NOT NULL AND en_curso = true)
        OR (estado <> 'EN_CURSO' AND en_curso IS NULL)),
    CONSTRAINT uq_analisis_lectura_en_curso UNIQUE (en_curso)
);
CREATE INDEX ix_analisis_lectura_inicio ON analisis_lectura (inicio);

-- Una cuenta de Instagram o una página de Facebook. La marca no se copia: sale de red_cuenta.marca_id al responder.
CREATE TABLE analisis_cuenta (
    red                   text NOT NULL,
    cuenta_id             text NOT NULL,
    nombre                text NOT NULL,
    -- La última vez que se leyó entera.
    ultima_completa_en    timestamp with time zone,
    ultimo_fallo_en       timestamp with time zone,
    -- Para personas; nunca la clave ni el texto de una publicación.
    ultimo_fallo_motivo   text,
    CONSTRAINT pk_analisis_cuenta PRIMARY KEY (red, cuenta_id),
    CONSTRAINT ck_analisis_cuenta_red CHECK (red IN ('INSTAGRAM', 'FACEBOOK'))
);

-- Cada publicación de los últimos 12 meses. «visto_en» es la última lectura completa en que salió: si es anterior a
-- la última lectura completa de su cuenta, ya no está en la red.
CREATE TABLE analisis_publicacion (
    red             text NOT NULL,
    cuenta_id       text NOT NULL,
    publicacion_id  text NOT NULL,
    -- VIDEO | FLYER
    formato         text NOT NULL,
    -- REEL | VIDEO | IMAGEN | CARRUSEL
    tipo            text NOT NULL,
    publicada_en    timestamp with time zone NOT NULL,
    -- El texto completo: lo necesita la IA. Nunca va a un registro.
    texto           text,
    enlace          text,
    -- La imagen que ve la IA: URL firmada del CDN de Meta, caduca.
    imagen_url      text,
    visto_en        timestamp with time zone NOT NULL,
    CONSTRAINT pk_analisis_publicacion PRIMARY KEY (red, cuenta_id, publicacion_id),
    CONSTRAINT fk_analisis_publicacion_cuenta FOREIGN KEY (red, cuenta_id) REFERENCES analisis_cuenta (red, cuenta_id),
    CONSTRAINT ck_analisis_publicacion_formato CHECK (formato IN ('VIDEO', 'FLYER')),
    CONSTRAINT ck_analisis_publicacion_tipo CHECK (tipo IN ('REEL', 'VIDEO', 'IMAGEN', 'CARRUSEL'))
);
CREATE INDEX ix_analisis_publicacion_cuenta ON analisis_publicacion (red, cuenta_id, publicada_en);

-- Las cifras de cada publicación en cada día de lectura (FR-010). «alcance» es el alcance en Instagram y los
-- espectadores en Facebook; no se suman entre redes. Repetir la lectura el mismo día sustituye la fila.
CREATE TABLE analisis_foto_publicacion (
    red             text NOT NULL,
    cuenta_id       text NOT NULL,
    publicacion_id  text NOT NULL,
    dia             date NOT NULL,
    alcance         bigint,
    vistas          bigint,
    guardados       bigint,
    compartidos     bigint,
    comentarios     bigint,
    -- Solo Facebook.
    reacciones      bigint,
    -- Solo reels: segundos vistos de media y porcentaje que sale antes de los 3 segundos.
    segundos_vistos double precision,
    salida_3s       double precision,
    tomada_en       timestamp with time zone NOT NULL,
    CONSTRAINT pk_analisis_foto_publicacion PRIMARY KEY (red, cuenta_id, publicacion_id, dia),
    CONSTRAINT fk_analisis_foto_publicacion FOREIGN KEY (red, cuenta_id, publicacion_id)
        REFERENCES analisis_publicacion (red, cuenta_id, publicacion_id)
);

-- Los seguidores de cada cuenta en cada día de lectura. Hacia atrás no hay historial.
CREATE TABLE analisis_foto_cuenta (
    red         text NOT NULL,
    cuenta_id   text NOT NULL,
    dia         date NOT NULL,
    seguidores  bigint,
    tomada_en   timestamp with time zone NOT NULL,
    CONSTRAINT pk_analisis_foto_cuenta PRIMARY KEY (red, cuenta_id, dia),
    CONSTRAINT fk_analisis_foto_cuenta FOREIGN KEY (red, cuenta_id) REFERENCES analisis_cuenta (red, cuenta_id)
);

-- La explicación de la IA (FR-031 a FR-037). La «huella» resume las cifras que se mandaron: pedirla otra vez con las
-- mismas devuelve la guardada. Un texto BLOQUEADO no guarda el texto.
CREATE TABLE analisis_explicacion (
    id                uuid PRIMARY KEY,
    red               text NOT NULL,
    cuenta_id         text NOT NULL,
    formato           text NOT NULL,
    dias              integer NOT NULL,
    estado            text NOT NULL,
    huella            text NOT NULL,
    -- {mejores, peores, acciones, suposiciones} en JSON, solo si está LISTA.
    resultado         text,
    -- Por qué FALLIDA o BLOQUEADA, para personas.
    motivo            text,
    publicaciones     integer NOT NULL,
    imagenes_vistas   integer NOT NULL DEFAULT 0,
    -- Lo que se le mandó a la IA: refs, cifras, imágenes (sin las imágenes). Para armar la respuesta sin releer Meta.
    pedido            text NOT NULL,
    proveedor         text,
    modelo            text,
    creada_en         timestamp with time zone NOT NULL,
    iniciada_en       timestamp with time zone,
    generada_en       timestamp with time zone,
    CONSTRAINT ck_analisis_explicacion_estado CHECK (estado IN ('PENDIENTE', 'EN_CURSO', 'LISTA', 'FALLIDA', 'BLOQUEADA')),
    CONSTRAINT ck_analisis_explicacion_formato CHECK (formato IN ('VIDEO', 'FLYER')),
    CONSTRAINT ck_analisis_explicacion_dias CHECK (dias IN (365, 90, 30))
);
CREATE INDEX ix_analisis_explicacion_cuenta ON analisis_explicacion (red, cuenta_id, formato, dias, creada_en);
CREATE INDEX ix_analisis_explicacion_estado ON analisis_explicacion (estado, creada_en);
