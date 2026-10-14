-- Consola única y fácil (specs/011-consola-unica-facil, data-model.md). No editar una vez aplicada.
--
-- Solo aditiva: columnas nuevas nulas o con valor por defecto y tablas nuevas; ninguna columna,
-- restricción ni dato existente cambia. Una sola migración para toda la spec, para que dos frentes no se
-- peleen el número. Tipos que también acepta H2, porque los tests corren esto sobre H2: por eso las listas
-- van como «text ARRAY» (no «text[]») y el «único mientras está en marcha» de borrador_ia es una columna
-- que llena la aplicación, no un índice parcial ni una columna generada (H2 no tiene ninguno de los dos
-- con la sintaxis de PostgreSQL).

-- ---------------------------------------------------------------- evento: lo que no cambia entre fechas

-- Quién dirige y su rol se escriben una vez en el evento y lo heredan sus campañas. Un evento antiguo sin
-- dato se muestra igual: el dato se pide solo al crear una campaña nueva.
ALTER TABLE evento ADD COLUMN quien_dirige text
    CONSTRAINT ck_evento_quien_dirige CHECK (quien_dirige IS NULL OR char_length(quien_dirige) BETWEEN 2 AND 120);
ALTER TABLE evento ADD COLUMN quien_dirige_rol text
    CONSTRAINT ck_evento_quien_dirige_rol CHECK (quien_dirige_rol IS NULL OR char_length(quien_dirige_rol) <= 80);

-- ---------------------------------------------------------------- campaña: cuándo, dónde y cuánto

ALTER TABLE campana ADD COLUMN ciudad text
    CONSTRAINT ck_campana_ciudad CHECK (ciudad IS NULL OR char_length(ciudad) <= 80);
-- NULL = «sin límite».
ALTER TABLE campana ADD COLUMN cupos integer
    CONSTRAINT ck_campana_cupos CHECK (cupos IS NULL OR cupos BETWEEN 1 AND 100000);
ALTER TABLE campana ADD COLUMN modalidad text NOT NULL DEFAULT 'PRESENCIAL'
    CONSTRAINT ck_campana_modalidad CHECK (modalidad IN ('PRESENCIAL', 'VIRTUAL', 'MIXTA'));
ALTER TABLE campana ADD COLUMN acceso text NOT NULL DEFAULT 'GRATIS'
    CONSTRAINT ck_campana_acceso CHECK (acceso IN ('GRATIS', 'PAGO'));
ALTER TABLE campana ADD COLUMN precio numeric(10, 2)
    CONSTRAINT ck_campana_precio CHECK (precio IS NULL OR precio > 0);
-- ISO 4217 (PEN por defecto si hay precio).
ALTER TABLE campana ADD COLUMN moneda text
    CONSTRAINT ck_campana_moneda CHECK (moneda IS NULL OR char_length(moneda) = 3);
ALTER TABLE campana ADD COLUMN enlace_pago text;
-- Lo publica el feed del bot como dato de la campaña.
ALTER TABLE campana ADD COLUMN como_llegar text
    CONSTRAINT ck_campana_como_llegar CHECK (como_llegar IS NULL OR char_length(como_llegar) <= 1000);
-- Solo si cambia para esta campaña; NULL = el del evento.
ALTER TABLE campana ADD COLUMN quien_dirige text
    CONSTRAINT ck_campana_quien_dirige CHECK (quien_dirige IS NULL OR char_length(quien_dirige) BETWEEN 2 AND 120);
-- NULL = 30 minutos antes del inicio.
ALTER TABLE campana ADD COLUMN hora_registro time;
-- Concurrencia optimista: el guardado manda expectedVersion y la consola recibe 409 si otra persona se adelantó.
ALTER TABLE campana ADD COLUMN version bigint NOT NULL DEFAULT 0;
-- Una campaña de pago siempre dice cuánto cuesta y dónde se paga.
ALTER TABLE campana ADD CONSTRAINT ck_campana_pago
    CHECK (acceso <> 'PAGO' OR (precio IS NOT NULL AND precio > 0 AND enlace_pago IS NOT NULL));

-- ---------------------------------------------------------------- borradores con IA

-- Lo que la IA prepara al crear una campaña o una landing: el borrador de la landing y el del flyer, con su
-- avance en palabras. LISTO no publica nada: la landing pasa por la revisión y la aprobación de siempre.
CREATE TABLE borrador_ia (
    id              uuid PRIMARY KEY,
    campana_id      uuid NOT NULL REFERENCES campana (id),
    -- Solo en los de tipo LANDING: la landing donde se sube lo que prepare el generador.
    variante_id     uuid REFERENCES campana_variante (id),
    tipo            text NOT NULL CHECK (tipo IN ('LANDING', 'FLYER')),
    -- EN_COLA → PREPARANDO → LISTO | FALLIDO; FALLIDO → EN_COLA al reintentar.
    estado          text NOT NULL CHECK (estado IN ('EN_COLA', 'PREPARANDO', 'LISTO', 'FALLIDO')),
    -- En llano: «Diseñando las páginas», «Revisando que todo funcione».
    etapa           text,
    -- Por qué falló, en llano.
    motivo          text,
    -- El trabajo en el generador de landings o el idPeticion del flyer.
    trabajo_externo text,
    -- Reintentos manuales (máximo 3; lo controla la aplicación).
    intentos        integer NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    -- «<campaña>:<landing o ->:<tipo>» mientras está EN_COLA o PREPARANDO; NULL al terminar. Así hay un solo
    -- borrador en marcha por campaña, landing y tipo (varios NULL no chocan en una UNIQUE).
    en_marcha       text,
    creado_en       timestamp with time zone NOT NULL,
    actualizado_en  timestamp with time zone NOT NULL,
    CONSTRAINT uq_borrador_ia_en_marcha UNIQUE (en_marcha),
    CONSTRAINT ck_borrador_ia_en_marcha CHECK (
        (estado IN ('EN_COLA', 'PREPARANDO') AND en_marcha IS NOT NULL)
        OR (estado IN ('LISTO', 'FALLIDO') AND en_marcha IS NULL)),
    CONSTRAINT ck_borrador_ia_variante CHECK (
        (tipo = 'LANDING' AND variante_id IS NOT NULL) OR (tipo = 'FLYER' AND variante_id IS NULL))
);
CREATE INDEX ix_borrador_ia_campana ON borrador_ia (campana_id);

-- ---------------------------------------------------------------- clave de alta

-- El Idempotency-Key del alta en una pantalla: un reintento (doble clic, pestaña cerrada a mitad) devuelve
-- el mismo evento, campaña y landing en vez de crear otros. Sin FK: es la constancia de lo que se creó.
CREATE TABLE alta_idempotencia (
    clave       uuid PRIMARY KEY,
    -- sha256 del cuerpo: la misma clave con otro cuerpo es un 409 (clave_reutilizada).
    huella      text NOT NULL,
    evento_id   uuid NOT NULL,
    campana_id  uuid NOT NULL,
    variante_id uuid NOT NULL,
    creado_en   timestamp with time zone NOT NULL
);

-- ---------------------------------------------------------------- lo que el bot sabe en general

-- Preguntas frecuentes que no son de un evento («¿dónde quedan?»). Se publican en el feed del bot como
-- faq:<id>; retirar es un tombstone (retirada = true), no un borrado.
CREATE TABLE conocimiento_faq (
    id           uuid PRIMARY KEY,
    pregunta     text NOT NULL CHECK (char_length(pregunta) BETWEEN 5 AND 300),
    -- Las palabras o frases con que la gente lo pregunta (cada una de 2 a 60 caracteres, lo controla la aplicación).
    palabras     text ARRAY NOT NULL CHECK (cardinality(palabras) BETWEEN 1 AND 100),
    respuesta    text NOT NULL CHECK (char_length(respuesta) BETWEEN 5 AND 2000),
    -- Sube en cada cambio; el feed publica la última.
    revision     bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    retirada     boolean NOT NULL DEFAULT false,
    -- Quién aprobó (hoy «consola») y cuándo: principio VII.
    aprobada_por text,
    aprobada_en  timestamp with time zone,
    -- source + external_entity de la FAQ que se publicó antes desde la bandeja aparte, si se importó.
    importada_de text
);
