-- Archivos que el equipo manda desde el chat (specs/Draft/053-enviar-archivos-en-el-chat). No editar una vez aplicada.
--
-- Solo aditiva y portable a PostgreSQL y a H2. Los bytes viven en el almacén; aquí, de qué chat es cada archivo y hasta
-- dónde llegó. Una fila existe siempre antes que su archivo en el almacén: así ninguno queda sin quien lo borre.
CREATE TABLE chat_archivo (
    -- Lo pone el navegador (UUIDv7): repetir la subida o el envío es el mismo archivo.
    id               uuid PRIMARY KEY,
    -- La conversación del bot. No es clave ajena: vive en otra base.
    conversacion_id  uuid NOT NULL,
    clave            text NOT NULL,
    -- image | video | audio | document, como los nombra WhatsApp
    clase            text NOT NULL,
    nota_de_voz      boolean NOT NULL,
    nombre           text NOT NULL,
    mime             text NOT NULL,
    bytes            bigint NOT NULL,
    ancho            integer,
    alto             integer,
    segundos         integer,
    -- SUBIENDO | LISTO | BORRANDO
    estado           text NOT NULL,
    -- La Idempotency-Key del último envío y el vencimiento de su enlace: con la misma clave, el bot recibe lo mismo.
    envio_clave      text,
    enlace_vence     timestamp with time zone,
    -- Cuándo se le pidió al bot mandarlo. NULL: todavía no se mandó, y a las 24 horas se borra.
    enviado_en       timestamp with time zone,
    creado_en        timestamp with time zone NOT NULL,
    -- La última vez que se le preguntó al bot si el chat sigue, y desde cuándo dice que no.
    revisado_en      timestamp with time zone,
    ausente_desde    timestamp with time zone,
    CONSTRAINT ck_chat_archivo_clase CHECK (clase IN ('image', 'video', 'audio', 'document')),
    CONSTRAINT ck_chat_archivo_estado CHECK (estado IN ('SUBIENDO', 'LISTO', 'BORRANDO')),
    CONSTRAINT ck_chat_archivo_voz CHECK (nota_de_voz = false OR clase = 'audio')
);
CREATE INDEX ix_chat_archivo_conversacion ON chat_archivo (conversacion_id);
CREATE INDEX ix_chat_archivo_limpieza ON chat_archivo (enviado_en, creado_en);
