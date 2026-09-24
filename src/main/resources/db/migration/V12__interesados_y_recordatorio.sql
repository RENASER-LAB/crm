-- Interesados: gente que escribio o pregunto por un evento y todavia no esta inscrita.
--
-- Hasta ahora, quien empezaba la inscripcion por WhatsApp y no la terminaba desaparecia a las
-- 24 h con su fila de inscripcion_chat, y quien tocaba un evento en el menu no dejaba rastro.
-- El equipo no podia ver a quien le interesaba que, ni a quien convenia contestar primero.
--
-- La temperatura solo sube (FRIO < TIBIO < CALIENTE): volver a escribir no enfria a nadie.
-- Una fila por telefono y evento; sin evento («hola» sin mas), una fila por telefono.
CREATE TABLE interesado (
    id                   uuid PRIMARY KEY,
    telefono_normalizado text NOT NULL,
    nombre               text,
    evento_id            uuid REFERENCES evento (id),
    -- evento_id o el centinela 00000000-...: con NULL la clave unica no protege nada
    -- (NULL <> NULL) y los indices parciales no existen en H2, donde corre la suite. Mismo
    -- motivo que envio_programado.ticket_id (V6). evento_id queda aparte para la FK.
    evento_clave         uuid NOT NULL,
    origen               text NOT NULL,  -- MENU | INSCRIPCION_A_MEDIAS | CONSULTA
    temperatura          text NOT NULL,  -- FRIO | TIBIO | CALIENTE
    primer_contacto      timestamp with time zone NOT NULL,
    ultimo_contacto      timestamp with time zone NOT NULL,
    convertido_en        timestamp with time zone,
    asistente_id         uuid REFERENCES asistente (id),
    CONSTRAINT uq_interesado_telefono_evento UNIQUE (telefono_normalizado, evento_clave)
);
CREATE INDEX ix_interesado_evento ON interesado (evento_id, ultimo_contacto);

-- El recordatorio de una inscripcion a medias sale una sola vez: aqui queda cuando.
ALTER TABLE inscripcion_chat ADD COLUMN recordado_en timestamp with time zone;
