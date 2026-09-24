-- Lo que contesta el bot, configurado desde el CRM (sin plantillas de Meta).
--
-- Son mensajes con botones o lista que WhatsApp deja mandar gratis dentro de la ventana de
-- 24 h, siempre como respuesta a alguien que escribio. El equipo los edita en la consola
-- (/bot); el runtime del agente los lee por RespuestasBotSource.
--
-- V11 queda para esto: la rama aparcada flujo-personalizado-wip tendra que pasar a V13 o mas.
--
-- Listas (opciones, disparadores, botones) como JSON en text, igual que V1: sin jsonb (H2).

-- El menu principal. Una sola fila (id = 1): mientras no exista, el bot usa el de por defecto.
CREATE TABLE bot_menu (
    id             integer PRIMARY KEY CHECK (id = 1),
    saludo         text NOT NULL,
    opciones       text NOT NULL,  -- JSON: [{"titulo","accion","destino"}]
    actualizado_en timestamp with time zone NOT NULL
);

-- «Si preguntan por X, responde Y». Sin evento: vale para cualquiera que escriba.
CREATE TABLE bot_respuesta (
    id             uuid PRIMARY KEY,
    evento_id      uuid REFERENCES evento (id),
    titulo         text NOT NULL,
    disparadores   text NOT NULL,  -- JSON: ["precio", "cuanto cuesta"]
    texto          text NOT NULL,
    botones        text NOT NULL,  -- JSON: [{"titulo","accion","destino"}], hasta 3
    activo         boolean NOT NULL DEFAULT true,
    orden          integer NOT NULL DEFAULT 0,
    creado_en      timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL
);
CREATE INDEX ix_bot_respuesta_evento ON bot_respuesta (evento_id, orden);
