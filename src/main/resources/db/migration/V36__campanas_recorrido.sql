-- Recorrido en la landing: las etapas del embudo que manda una landing del generador servida en /l/<código>/
-- (entró, vio los precios, empezó el formulario…). Es lo que va antes de «registros» en el embudo de la campaña.
-- No editar una vez aplicada.
--
-- Solo aditiva: una tabla nueva. Sin datos de la persona: «visita» es un id al azar que el navegador guarda
-- mientras dura la pestaña (sessionStorage), sin IP, sin cookie y sin enlace con el registro. Una fila por
-- visita, variante y etapa (la unicidad hace idempotente el reenvío).
CREATE TABLE campana_etapa (
    id            uuid PRIMARY KEY,
    variante_id   uuid NOT NULL REFERENCES campana_variante (id),
    version       integer NOT NULL,
    visita        uuid NOT NULL,
    evento        text NOT NULL,
    nombre        text NOT NULL,
    orden         smallint NOT NULL,
    disparador    text NOT NULL,
    utm_source    text,
    utm_medium    text,
    utm_campaign  text,
    utm_content   text,
    creado_en     timestamp with time zone NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_etapa_visita UNIQUE (variante_id, visita, evento)
);

CREATE INDEX ix_etapa_variante_version ON campana_etapa (variante_id, version);
