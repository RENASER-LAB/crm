-- Plantillas de WhatsApp creadas y seguidas desde la consola, como en ManyChat: el CRM las manda a
-- Meta (POST /<WABA>/message_templates), Meta las revisa sola y el estado vuelve por el webhook
-- (message_template_status_update) o por la sincronización.
--
-- Convive con la tabla `plantilla` de V1, que sigue siendo la que lee el gate antes de cada envío.
-- Esta guarda lo que la consola necesita enseñar y editar: el cuerpo, los ejemplos, los botones, el
-- motivo de un rechazo y de dónde salió (CRM o creada directamente en Meta).
--
-- Solo aditiva. JSON como texto, igual que V17, porque los tests corren esto sobre H2.

CREATE TABLE plantilla_whatsapp (
    id             uuid PRIMARY KEY,
    nombre         text NOT NULL,
    idioma         text NOT NULL,
    categoria      text NOT NULL,   -- UTILIDAD | MARKETING | AUTENTICACION
    estado         text NOT NULL,   -- EN_REVISION | APROBADA | RECHAZADA | PAUSADA | DESACTIVADA
    motivo_rechazo text,
    cuerpo         text,
    -- ["María","Congreso IA 2026"]: un ejemplo por variable, en orden
    ejemplos       text NOT NULL DEFAULT '[]',
    -- ["Confirmo","No podré"]: respuestas rápidas
    botones        text NOT NULL DEFAULT '[]',
    -- Formato de la cabecera (IMAGE, TEXT…). La entrada con QR exige IMAGE.
    cabecera       text,
    origen         text NOT NULL,   -- CRM | META
    meta_id        text,
    creado_por     text NOT NULL,
    creado_en      timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_plantilla_whatsapp UNIQUE (nombre, idioma)
);
CREATE INDEX ix_plantilla_whatsapp_estado ON plantilla_whatsapp (estado);

-- La plantilla elegida para cada paso del flujo del evento. NULL = la de siempre (la nota del
-- vault o PlantillasEvento.porDefecto()): nada cambia para los eventos que no elijan.
ALTER TABLE evento ADD COLUMN plantilla_confirmacion text;
ALTER TABLE evento ADD COLUMN plantilla_recordatorio text;
ALTER TABLE evento ADD COLUMN plantilla_ubicacion text;
ALTER TABLE evento ADD COLUMN plantilla_qr text;
ALTER TABLE evento ADD COLUMN plantilla_encuesta text;
