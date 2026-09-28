-- Pausa del bot: con el bot en pausa nadie recibe respuestas automaticas (menu, respuestas
-- configuradas, inscripcion por el enlace, agente), pero los mensajes se siguen guardando y el
-- equipo contesta desde /conversaciones. La baja, los botones de las plantillas y los envios
-- programados no son respuestas del bot y siguen igual.
--
-- Una sola fila, como bot_menu. Sin fila, el bot esta activo: lo de siempre hasta que alguien lo
-- pause desde /bot.
CREATE TABLE bot_estado (
    id           integer PRIMARY KEY CHECK (id = 1),
    activo       boolean NOT NULL,
    cambiado_por text NOT NULL,
    cambiado_en  timestamp with time zone NOT NULL
);
