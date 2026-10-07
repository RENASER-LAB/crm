-- Flyers: tres diseños y chat con el agente (specs/003-flyers-de-campana, ampliación del 07/10,
-- R19 y data-model.md).
--
-- Solo aditiva: columnas nuevas, con valor por defecto o nulas, y una tabla nueva. No cambia
-- ninguna restricción de V20. Va en el mismo despliegue que V20, después del respaldo (T051).

-- El diseño de cada versión (FR-038). Las que ya existen eran todas editoriales.
ALTER TABLE flyer_version ADD COLUMN diseno text NOT NULL DEFAULT 'EDITORIAL';
ALTER TABLE flyer_version ADD CONSTRAINT ck_flyer_version_diseno CHECK (diseno IN ('EDITORIAL', 'DORADO', 'CLARO'));
-- La escribió el agente desde el chat (FR-012). Su base no va en version_base_id, que V20 reserva a
-- las escritas a mano (ck_flyer_version_base): queda en el mensaje que la pidió.
ALTER TABLE flyer_version ADD COLUMN desde_chat boolean NOT NULL DEFAULT false;

-- Los datos del diseño dorado (FR-039). Los escribe el equipo; la IA nunca.
ALTER TABLE flyer ADD COLUMN rol_ponente text;
ALTER TABLE flyer ADD CONSTRAINT ck_flyer_rol_ponente CHECK (char_length(rol_ponente) <= 60);
ALTER TABLE flyer ADD COLUMN cupos integer;
ALTER TABLE flyer ADD CONSTRAINT ck_flyer_cupos CHECK (cupos >= 1);
ALTER TABLE flyer ADD COLUMN modalidad text;
ALTER TABLE flyer ADD CONSTRAINT ck_flyer_modalidad CHECK (modalidad IN ('PRESENCIAL', 'VIRTUAL'));

-- La conversación del chat de una campaña (FR-042). Solo inserción: un mensaje no se edita.
CREATE TABLE flyer_mensaje (
    id                uuid PRIMARY KEY,
    campana_id        uuid NOT NULL REFERENCES campana (id),
    autor             text NOT NULL CHECK (autor IN ('PERSONA', 'AGENTE')),
    texto             text NOT NULL CHECK (char_length(texto) BETWEEN 1 AND 1000),
    -- Solo en las respuestas del agente: qué hizo con lo que se le pidió.
    tipo              text CHECK (tipo IN ('CAMBIO', 'RESPUESTA', 'NO_PERMITIDO')),
    -- La versión que se veía al pedir, y la que creó el cambio, si hubo.
    version_base_id   uuid NOT NULL REFERENCES flyer_version (id),
    version_creada_id uuid REFERENCES flyer_version (id),
    -- En los de la persona: repetir el envío devuelve lo guardado en vez de pedirlo otra vez (FR-033).
    id_peticion       uuid,
    -- En los de la persona: el nombre de Ajustes o «consola», como en los descartes.
    actor             text CHECK (char_length(actor) <= 60),
    -- En los del agente: el mensaje de la persona al que responde. Uno solo por mensaje, para que
    -- repetir un envío devuelva la misma pareja.
    en_respuesta_a    uuid REFERENCES flyer_mensaje (id),
    creado_en         timestamp with time zone NOT NULL,
    CONSTRAINT uq_flyer_mensaje_peticion UNIQUE (campana_id, id_peticion),
    CONSTRAINT uq_flyer_mensaje_respuesta UNIQUE (en_respuesta_a),
    -- La persona escribe hasta 500 caracteres y firma; el agente responde hasta 1000, con su tipo.
    CONSTRAINT ck_flyer_mensaje_autor CHECK (
        (autor = 'PERSONA' AND tipo IS NULL AND version_creada_id IS NULL AND id_peticion IS NOT NULL
            AND actor IS NOT NULL AND en_respuesta_a IS NULL AND char_length(texto) <= 500)
        OR (autor = 'AGENTE' AND tipo IS NOT NULL AND id_peticion IS NULL AND actor IS NULL
            AND en_respuesta_a IS NOT NULL)),
    -- Solo un cambio crea una versión.
    CONSTRAINT ck_flyer_mensaje_version CHECK (version_creada_id IS NULL OR tipo = 'CAMBIO')
);
CREATE INDEX ix_flyer_mensaje_campana ON flyer_mensaje (campana_id, creado_en);
