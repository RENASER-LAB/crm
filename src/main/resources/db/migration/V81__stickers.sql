-- Los stickers del equipo para mandar desde el chat (specs/Draft/055-stickers-en-el-chat). No editar una vez aplicada.
--
-- Solo aditiva y portable a PostgreSQL y a H2. Un sticker mandado es un archivo más de su chat.
ALTER TABLE chat_archivo DROP CONSTRAINT ck_chat_archivo_clase;
ALTER TABLE chat_archivo ADD CONSTRAINT ck_chat_archivo_clase CHECK (clase IN ('image', 'video', 'audio', 'document', 'sticker'));
-- De qué sticker del equipo es la copia: con el mismo id no se pide otro. Sin referencia, porque el del equipo se puede quitar.
ALTER TABLE chat_archivo ADD COLUMN sticker_id uuid;

-- La colección es de todo el equipo. No se guarda de quién vino ni quién lo guardó.
CREATE TABLE sticker (
    id           uuid PRIMARY KEY,
    -- SHA-256 de sus bytes: el mismo sticker no se guarda dos veces. NULL: se está borrando.
    huella       text,
    clave        text NOT NULL,
    bytes        bigint NOT NULL,
    animado      boolean NOT NULL,
    guardado_en  timestamp with time zone NOT NULL,
    -- Cuándo se quitó. Sus bytes siguen un día: se puede deshacer, y sale el que alguien ya había tocado.
    quitado_en   timestamp with time zone,
    CONSTRAINT uq_sticker_huella UNIQUE (huella)
);
