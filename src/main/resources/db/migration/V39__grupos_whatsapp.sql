-- Grupos de WhatsApp por zona, campaña y evento (specs/013-grupos-whatsapp, data-model.md). No editar una vez aplicada.
--
-- Solo aditiva: una tabla nueva y dos columnas nulas. Ninguna columna ni dato existente cambia, y NO se
-- siembra ningún grupo: los reales se crean desde la consola (Ajustes → Grupos de WhatsApp). Tipos que también
-- acepta H2 (los tests corren esto sobre H2): las listas van como «text ARRAY».
--
-- El CRM es la autoridad de los grupos; el bot los recibe por el feed de publicaciones (grupos:catalogo y el
-- grupo efectivo en los hechos de cada campaña). La auditoría de cada cambio va a la tabla común «auditoria».

CREATE TABLE grupo_whatsapp (
    id             uuid PRIMARY KEY,
    nombre         text NOT NULL CHECK (char_length(nombre) BETWEEN 2 AND 80),
    -- Siempre https://chat.whatsapp.com/<código>, sin parámetros de seguimiento.
    enlace         text NOT NULL CHECK (char_length(enlace) <= 200),
    -- Las ciudades que cubre, normalizadas (sin tildes, minúsculas, un solo espacio) para comparar...
    ciudades       text ARRAY NOT NULL,
    -- ...y como las escribió el equipo, para mostrarlas.
    ciudades_texto text ARRAY NOT NULL,
    fuera_del_peru boolean NOT NULL DEFAULT false,
    activo         boolean NOT NULL DEFAULT true,
    -- Sube en cada cambio; el feed publica el catálogo vigente.
    revision       bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    creado_por     text NOT NULL,
    creado_en      timestamp with time zone NOT NULL,
    actualizado_en timestamp with time zone NOT NULL
);

-- El grupo por defecto del evento y el propio de la campaña (manda sobre el del evento). NULL = ninguno.
ALTER TABLE evento ADD COLUMN grupo_whatsapp_id uuid
    CONSTRAINT fk_evento_grupo_whatsapp REFERENCES grupo_whatsapp (id);
ALTER TABLE campana ADD COLUMN grupo_whatsapp_id uuid
    CONSTRAINT fk_campana_grupo_whatsapp REFERENCES grupo_whatsapp (id);
