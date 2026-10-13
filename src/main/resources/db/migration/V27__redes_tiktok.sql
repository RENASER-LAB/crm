-- TikTok en Redes sociales (specs/007-redes-tiktok, data-model §1–§4): la conexión con la cuenta del
-- centro, con sus permisos cifrados, y la foto diaria de la cuenta y de sus vídeos recientes.
--
-- V27 (T011, 13/10): NÚMERO PROVISIONAL (research R12). Antes del PR pasa al primer número libre de main
-- en ese momento (T054): hoy main llega a V23, la 005 usa V24 y V25, la 008 tomará V26 (V28 en su rama) y
-- new-chatbot tiene sus V20–V26. No aplicar a una base compartida con otra rama mientras la migración no
-- esté cerrada, y no editar una vez aplicada.
--
-- Solo aditiva: cuatro tablas nuevas; ninguna tabla ni restricción existente cambia. Tipos que también
-- acepta H2, porque los tests corren esto sobre H2.

-- La conexión con una cuenta de TikTok (data-model §1). Como mucho una no desconectada.
--
-- Los permisos de la cuenta van cifrados con AES-256-GCM (research R4), como texto «v1:<base64>», y nunca
-- salen de aquí: ni a una respuesta ni a un registro (SC-004). Desconectar los borra (FR-006).
--
-- «Una sola no desconectada»: PostgreSQL lo haría con un índice único parcial, pero H2 no los tiene. En su
-- lugar, «vigente» vale true mientras no está desconectada y NULL cuando lo está, con UNIQUE (vigente): los
-- NULL no chocan entre sí en ninguno de los dos motores, y el CHECK impide que «vigente» y «estado» digan
-- cosas distintas. Lleva «vigente IS NOT NULL» explícito porque un CHECK que da NULL se da por bueno.
CREATE TABLE redes_tiktok_conexion (
    id                  uuid PRIMARY KEY,
    -- El open_id de TikTok: identifica la cuenta en esta app.
    open_id             text NOT NULL,
    -- username (user.info.profile) y display_name (user.info.basic).
    usuario             text,
    nombre              text,
    -- Los concedidos, separados por comas, tal como los da el canje (scope).
    permisos            text NOT NULL,
    acceso_cifrado      text,
    acceso_vence_en     timestamp with time zone,
    renovacion_cifrada  text,
    renovacion_vence_en timestamp with time zone,
    estado              text NOT NULL,
    -- Por qué hay que reconectar, para la persona; nunca un permiso.
    motivo              text,
    vigente             boolean,
    -- consola:<staffUsuario>
    conectada_por       text NOT NULL,
    conectada_en        timestamp with time zone NOT NULL,
    -- La última renovación buena.
    renovada_en         timestamp with time zone,
    desconectada_por    text,
    desconectada_en     timestamp with time zone,
    CONSTRAINT ck_redes_tiktok_conexion_estado CHECK (estado IN ('ACTIVA', 'RECONECTAR', 'DESCONECTADA')),
    CONSTRAINT ck_redes_tiktok_conexion_permisos_borrados CHECK (
        estado <> 'DESCONECTADA' OR (acceso_cifrado IS NULL AND renovacion_cifrada IS NULL)),
    CONSTRAINT ck_redes_tiktok_conexion_vigente CHECK (
        (estado = 'DESCONECTADA' AND vigente IS NULL)
        OR (estado <> 'DESCONECTADA' AND vigente IS NOT NULL AND vigente = true)),
    CONSTRAINT uq_redes_tiktok_conexion_vigente UNIQUE (vigente)
);

-- Lo que se sabe de cada vídeo que alguna vez salió en la lectura (data-model §2). La portada no se
-- guarda: su URL caduca a las 6 horas [F11].
CREATE TABLE redes_tiktok_video (
    open_id      text NOT NULL,
    video_id     text NOT NULL,
    -- create_time (epoch UTC en segundos).
    publicado_en timestamp with time zone,
    -- title o, si falta, video_description. Hasta 150 caracteres [F11].
    titulo       text,
    duracion_s   integer,
    -- share_url
    enlace       text,
    -- La última vez que salió en una lectura.
    visto_en     timestamp with time zone NOT NULL,
    CONSTRAINT pk_redes_tiktok_video PRIMARY KEY (open_id, video_id)
);

-- La foto diaria de la cuenta (data-model §3), por día de Lima. Repetirla el mismo día la sustituye
-- (FR-007). Sin FK a la conexión: va por open_id, para sobrevivir a desconectar y a cambiar de cuenta. Una
-- cifra que TikTok no dio queda NULL: nunca un 0 inventado (FR-015).
CREATE TABLE redes_tiktok_foto_cuenta (
    open_id    text NOT NULL,
    dia        date NOT NULL,
    seguidores bigint,
    seguidos   bigint,
    me_gusta   bigint,
    videos     bigint,
    -- username y display_name de ese día, para enseñar la copia sin conexión.
    usuario    text,
    nombre     text,
    tomada_en  timestamp with time zone NOT NULL,
    CONSTRAINT pk_redes_tiktok_foto_cuenta PRIMARY KEY (open_id, dia)
);

-- La foto diaria de cada vídeo de la lectura (data-model §4).
CREATE TABLE redes_tiktok_foto_video (
    open_id     text NOT NULL,
    video_id    text NOT NULL,
    dia         date NOT NULL,
    vistas      bigint,
    me_gusta    bigint,
    comentarios bigint,
    compartidos bigint,
    tomada_en   timestamp with time zone NOT NULL,
    CONSTRAINT pk_redes_tiktok_foto_video PRIMARY KEY (open_id, video_id, dia),
    CONSTRAINT fk_redes_tiktok_foto_video_video FOREIGN KEY (open_id, video_id)
        REFERENCES redes_tiktok_video (open_id, video_id)
);
-- Para leer la foto de un día.
CREATE INDEX ix_redes_tiktok_foto_video_dia ON redes_tiktok_foto_video (open_id, dia);
