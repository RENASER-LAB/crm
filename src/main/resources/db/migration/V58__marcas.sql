-- Marcas (specs/029-marcas, fase 1): el nivel que queda arriba de todo. Cada marca tiene sus cuentas conectadas de Meta
-- (páginas de Facebook, Instagram, números de WhatsApp y cuentas de anuncios). No editar una vez aplicada.
--
-- Solo aditiva y portable a H2: no se toca ninguna tabla de eventos ni de campañas (eso es la fase 2). A «red_cuenta» solo
-- se le suman columnas que aceptan NULL o tienen valor por defecto.

CREATE TABLE marca (
    id             uuid PRIMARY KEY,
    nombre         text NOT NULL,
    slug           text NOT NULL,
    -- Dos o tres letras y un color (#rrggbb) para la consola.
    iniciales      text NOT NULL,
    color          text NOT NULL,
    -- NULL = activa. Una marca nunca se elimina: se archiva.
    archivada_en   timestamp with time zone,
    creada_en      timestamp with time zone NOT NULL,
    actualizada_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_marca_slug UNIQUE (slug)
);

-- Los números de WhatsApp son del bot (cuenta_canal, spec 025): el CRM solo guarda a qué marca pertenece cada uno.
CREATE TABLE cuenta_marca (
    cuenta_id    uuid PRIMARY KEY,
    marca_id     uuid NOT NULL REFERENCES marca (id),
    asignada_en  timestamp with time zone NOT NULL
);

-- Cuentas de anuncios del portafolio comercial. Nunca se borran: si Meta ya no las da, quedan «sin acceso».
CREATE TABLE cuenta_anuncios (
    id             uuid PRIMARY KEY,
    id_externo     text NOT NULL,
    nombre         text NOT NULL,
    -- Nombre del portafolio dueño cuando la cuenta la comparte otro portafolio.
    dueno          text,
    compartida     boolean NOT NULL DEFAULT false,
    marca_id       uuid REFERENCES marca (id),
    -- ACTIVA | REQUIERE_RECONEXION | SIN_ACCESO
    estado         text NOT NULL DEFAULT 'ACTIVA' CHECK (estado IN ('ACTIVA', 'REQUIERE_RECONEXION', 'SIN_ACCESO')),
    id_portafolio  text,
    creada_en      timestamp with time zone NOT NULL,
    actualizada_en timestamp with time zone NOT NULL,
    CONSTRAINT uq_cuenta_anuncios UNIQUE (id_externo)
);

ALTER TABLE red_cuenta ADD COLUMN marca_id uuid REFERENCES marca (id);
ALTER TABLE red_cuenta ADD COLUMN id_portafolio text;
ALTER TABLE red_cuenta ADD COLUMN compartida boolean NOT NULL DEFAULT false;
ALTER TABLE red_cuenta ADD COLUMN dueno text;

INSERT INTO marca (id, nombre, slug, iniciales, color, creada_en, actualizada_en) VALUES
    ('0192a000-0000-7000-8000-000000000001', 'Paraíso Renaser', 'paraiso-renaser', 'PR', '#0f766e', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('0192a000-0000-7000-8000-000000000002', 'Escuela Renaser', 'escuela-renaser', 'ER', '#1d4ed8', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('0192a000-0000-7000-8000-000000000003', 'Renaser Consulting', 'renaser-consulting', 'RC', '#7c3aed', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
    ('0192a000-0000-7000-8000-000000000004', 'Kelin Merma', 'kelin-merma', 'KM', '#be185d', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
