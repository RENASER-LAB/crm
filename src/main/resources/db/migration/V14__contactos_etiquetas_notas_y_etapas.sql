-- Contactos: etiquetas y notas del equipo, y la unica etapa del pipeline que se pone a mano.
--
-- Una persona es un telefono (telefono_normalizado, E.164), igual que supresion_global: hoy
-- asistente e interesado son filas distintas por evento, y lo que el equipo anota de alguien
-- ("vino con su esposa", "pregunta por beca") vale para todos sus eventos. Por eso estas tablas
-- van por telefono y no por asistente_id.
--
-- Solo tablas nuevas: nada existente cambia. Portables a H2 (sin jsonb, sin indices parciales).
-- V13 queda para la rama de flujos del bot, que trabaja en paralelo.

-- «vip», «pregunta por beca», «arequipa». Se guardan normalizadas (minusculas, sin espacios de
-- sobra): la clave primaria es la pareja, asi que la misma etiqueta no se repite en una persona.
CREATE TABLE contacto_etiqueta (
    telefono_normalizado text NOT NULL,
    etiqueta             text NOT NULL,
    creado_en            timestamp with time zone NOT NULL,
    CONSTRAINT pk_contacto_etiqueta PRIMARY KEY (telefono_normalizado, etiqueta),
    CONSTRAINT ck_contacto_etiqueta_largo CHECK (char_length(etiqueta) BETWEEN 1 AND 40)
);
CREATE INDEX ix_contacto_etiqueta_etiqueta ON contacto_etiqueta (etiqueta);

-- Notas libres del equipo sobre la persona. autor es texto: la consola entra con un unico
-- usuario de Caddy y el nombre sale de Ajustes (el mismo que firma el check-in manual).
CREATE TABLE contacto_nota (
    id                   uuid PRIMARY KEY,
    telefono_normalizado text NOT NULL,
    texto                text NOT NULL,
    autor                text,
    creado_en            timestamp with time zone NOT NULL,
    CONSTRAINT ck_contacto_nota_largo CHECK (char_length(texto) BETWEEN 1 AND 2000)
);
CREATE INDEX ix_contacto_nota_telefono ON contacto_nota (telefono_normalizado, creado_en);

-- El pipeline de oportunidades se DERIVA de lo que ya hay (interesado, asistente, supresion).
-- Lo unico que se guarda es la decision humana de darla por perdida en un evento; "volver" es
-- borrar la fila y la etapa vuelve a ser la calculada. Una fila por telefono y evento.
CREATE TABLE oportunidad_etapa (
    telefono_normalizado text NOT NULL,
    evento_id            uuid NOT NULL,  -- sin FK: es tabla de otro modulo (mismo criterio que V4)
    etapa                text NOT NULL,  -- PERDIDO (unico valor por ahora)
    motivo               text,
    autor                text,
    creado_en            timestamp with time zone NOT NULL,
    CONSTRAINT pk_oportunidad_etapa PRIMARY KEY (telefono_normalizado, evento_id),
    CONSTRAINT ck_oportunidad_etapa CHECK (etapa IN ('PERDIDO'))
);
