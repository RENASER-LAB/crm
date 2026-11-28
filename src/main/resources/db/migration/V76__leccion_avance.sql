-- Spec 044, G5, A-03: cómo va cada persona en sus lecciones. La siguiente sale cuando responde la pregunta de la anterior; sin respuesta
-- se le recuerda y luego se sigue. Solo agrega: sin lecciones encendidas nadie escribe aquí. Corre igual en H2 y Postgres.
CREATE TABLE leccion_avance (
    asistente_id  uuid NOT NULL REFERENCES asistente (id),
    orden         integer NOT NULL CHECK (orden BETWEEN 1 AND 30),
    enviada_en    timestamp with time zone NOT NULL,
    respondida_en timestamp with time zone,
    recordada_en  timestamp with time zone,
    PRIMARY KEY (asistente_id, orden));
