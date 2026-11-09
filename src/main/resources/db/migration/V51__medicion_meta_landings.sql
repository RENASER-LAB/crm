-- Etapas y Pixel de Meta en landings publicadas fuera del CRM (specs/Ready/025-etapas-y-pixel-en-landings-externas).
-- No editar una vez aplicada.
--
-- Solo aditiva: dos columnas nulas en campana_version y cuatro tablas nuevas. Sin datos de la persona: lo que
-- informa la landing es dónde está publicada (dominio y ruta, sin query) y qué Pixel tiene activos; lo que se lee
-- de Meta son conteos por hora. crm.campana_etapa se reutiliza tal cual para las versiones subidas.

-- Por versión. Una subida guarda lo que se detectó en su HTML (los Pixel que inicia, los eventos estándar que
-- envía, las secciones y los enlaces de WhatsApp, pago y registro). Un sitio del generador guarda la medición que
-- informó al publicar (su Pixel, si se compiló con el real o el de prueba, el prefijo y las etapas). JSON en texto,
-- como opciones y sitio. Nulas en las versiones de antes: la subida se detecta al pedirla; el sitio dice «vuelve a
-- publicarla desde el generador».
ALTER TABLE campana_version ADD COLUMN deteccion text;
ALTER TABLE campana_version ADD COLUMN medicion text;

-- La medición de una landing subida: el Pixel (del HTML o elegido en el CRM), el prefijo de los eventos y hasta 7
-- etapas en orden. revision sube con cada guardado: medicion.js la devuelve para saber qué configuración usó.
CREATE TABLE campana_medicion (
    variante_id    uuid PRIMARY KEY REFERENCES campana_variante (id),
    pixel_id       text,
    pixel_origen   text NOT NULL,
    prefijo        text NOT NULL,
    etapas         text NOT NULL,
    revision       integer NOT NULL,
    actualizado_en timestamp with time zone NOT NULL
);

-- El prefijo es único entre las landings que usan el mismo Pixel: dos con el mismo nombre de evento se mezclarían
-- en Meta. Sin Pixel (pixel_id nulo) no choca con nada.
CREATE UNIQUE INDEX uq_medicion_pixel_prefijo ON campana_medicion (pixel_id, prefijo);

-- Dónde está publicada una landing subida: lo informa la etapa «entró» de cada visita.
CREATE TABLE campana_publicada (
    variante_id   uuid PRIMARY KEY REFERENCES campana_variante (id),
    dominio       text NOT NULL,
    ruta          text NOT NULL,
    pixeles       text NOT NULL,
    ultima_visita timestamp with time zone NOT NULL
);

-- Lo que registró Meta: cuántas veces llegó cada evento a cada Pixel, por hora. Una hora releída con otro conteo
-- se actualiza (la clave es Pixel + evento + hora).
CREATE TABLE meta_pixel_conteo (
    pixel_id text NOT NULL,
    evento   text NOT NULL,
    hora     timestamp with time zone NOT NULL,
    conteo   bigint NOT NULL,
    leido_en timestamp with time zone NOT NULL,
    CONSTRAINT pk_meta_pixel_conteo PRIMARY KEY (pixel_id, evento, hora)
);

-- El estado de lectura de cada Pixel: cuándo se leyó, con qué resultado y el motivo en llano. Nunca la respuesta
-- cruda de Meta ni el token. leyendo_hasta es el cerrojo: otra lectura del mismo Pixel a la vez se descarta.
CREATE TABLE meta_pixel_lectura (
    pixel_id        text PRIMARY KEY,
    nombre          text,
    primera_lectura timestamp with time zone,
    ultima_lectura  timestamp with time zone,
    ultima_ok       timestamp with time zone,
    leido_hasta     timestamp with time zone,
    resultado       text,
    motivo          text,
    leyendo_hasta   timestamp with time zone
);
