-- Redes sociales (specs/006-redes-sociales): la última copia buena de lo que se leyó de Meta, y las
-- ideas del pipeline de contenido del equipo.
--
-- Número PROVISIONAL: V30 para no chocar con las V20–V22 de los flyers (003), ya aplicadas en las bases
-- de desarrollo, ni con las de la rama new-chatbot. Antes del PR se renombra al primer número libre en
-- main (tarea T036 de la 006). No editar una vez aplicada.
--
-- Solo aditiva: dos tablas nuevas; ninguna tabla ni restricción existente cambia. JSON como texto, igual
-- que V17 y V19, porque los tests corren esto sobre H2.

-- Una fila por clave de caché: «cuentas» o «resumen:<igId>:<días>». Cada respuesta buena de Meta pisa la
-- anterior; se enseña solo si Meta falla (FR-013). Nunca guarda la clave de Meta.
CREATE TABLE redes_copia (
    clave       text PRIMARY KEY,
    datos       text NOT NULL,
    generado_en timestamp with time zone NOT NULL,
    CONSTRAINT ck_redes_copia_clave CHECK (clave = 'cuentas' OR clave LIKE 'resumen:%')
);

-- Una idea del pipeline (FR-016 a FR-023). Quitarla no la borra: rellena quitada_en (FR-019).
CREATE TABLE idea_contenido (
    id              uuid PRIMARY KEY,
    titulo          text NOT NULL,
    formato         text NOT NULL,
    objetivo        text NOT NULL,
    etapa           text NOT NULL DEFAULT 'IDEA',
    guion           text,
    -- La fecha y hora de publicación que eligió una persona; la consola la pinta en la hora de Lima.
    publicar_en     timestamp with time zone,
    evento_id       uuid REFERENCES evento (id),
    -- Si hay campaña, evento_id es el de la campaña: lo comprueba el servicio (EstadoDeCampanas).
    campana_id      uuid REFERENCES campana (id),
    -- Idempotencia de la creación: la misma petición repetida devuelve la misma idea.
    id_peticion     uuid NOT NULL,
    quitada_en      timestamp with time zone,
    quitada_por     text,
    creado_por      text NOT NULL,
    creado_en       timestamp with time zone NOT NULL,
    actualizado_por text NOT NULL,
    actualizado_en  timestamp with time zone NOT NULL,
    CONSTRAINT uq_idea_contenido_peticion UNIQUE (id_peticion),
    CONSTRAINT ck_idea_titulo CHECK (char_length(titulo) BETWEEN 1 AND 200),
    CONSTRAINT ck_idea_formato CHECK (formato IN ('REEL', 'CARRUSEL', 'HISTORIA', 'ANUNCIO')),
    CONSTRAINT ck_idea_objetivo CHECK (objetivo IN ('AGENDA', 'DM_PALABRA_CLAVE', 'REGISTRO', 'VENTA', 'PERFIL')),
    CONSTRAINT ck_idea_etapa CHECK (etapa IN ('IDEA', 'GUION', 'GRABADO', 'PROGRAMADO')),
    CONSTRAINT ck_idea_guion CHECK (guion IS NULL OR char_length(guion) <= 4000),
    CONSTRAINT ck_idea_campana_con_evento CHECK (campana_id IS NULL OR evento_id IS NOT NULL),
    CONSTRAINT ck_idea_quitada CHECK (quitada_en IS NULL OR quitada_por IS NOT NULL),
    CONSTRAINT ck_idea_actores CHECK (char_length(creado_por) <= 60 AND char_length(actualizado_por) <= 60
        AND (quitada_por IS NULL OR char_length(quitada_por) <= 60))
);
CREATE INDEX ix_idea_contenido_etapa ON idea_contenido (quitada_en, etapa);
CREATE INDEX ix_idea_contenido_publicar ON idea_contenido (quitada_en, publicar_en);
