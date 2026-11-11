-- Landings por pasos (specs/Done/033-landings-por-pasos): seis pasos en orden y «Publicada» solo cuando se comprobó
-- que funciona en su dirección. No editar una vez aplicada. Solo aditiva y portable a H2.

-- Una fila por landing que ya pasó por algo de esto. Lo que no está se calcula (pasos 1 a 3 salen de la versión, la
-- revisión y la medición); aquí va solo lo que el CRM no puede deducir: la dirección donde vivirá una landing de
-- Systeme.io, cuándo se aprobó, las tres comprobaciones del paso 6 y la publicación.
CREATE TABLE campana_paso (
    variante_id        uuid PRIMARY KEY REFERENCES campana_variante (id),
    -- Paso 4 de una landing subida: la dirección completa (https://renaser.systeme.io/arequipa-ig) y su dominio.
    direccion          text,
    direccion_dominio  text,
    -- Paso 5: cuándo se aprobó la versión que se comprueba. Las comprobaciones cuentan desde aquí.
    aprobada_en        timestamp with time zone,
    -- Comprobación 1: se abrió en su dirección (una visita «entró» desde ese dominio, o el CRM abrió el link).
    se_abrio_en        timestamp with time zone,
    -- La última visita llegó desde otro dominio que el declarado: para decírselo a la persona.
    otro_dominio       text,
    -- Comprobación 2: Meta recibió «Entró». Por quién: CRM (lo leyó en el Pixel) o la persona que lo marcó.
    meta_entro_en      timestamp with time zone,
    meta_entro_por     text,
    -- Comprobación 3: llegó una inscripción de prueba hecha desde la página.
    prueba_en          timestamp with time zone,
    -- Publicada: las tres comprobaciones en verde. publicada_antes = ya estaba aprobada cuando llegaron los pasos.
    publicada_en       timestamp with time zone,
    publicada_por      text,
    publicada_antes    boolean NOT NULL DEFAULT false,
    actualizado_en     timestamp with time zone NOT NULL
);

-- La marca de prueba que lleva el enlace «Abrir la página para probar»: opaca, de una sola landing y con vencimiento.
-- No es una credencial: solo hace que un registro cuente como prueba de esa landing.
CREATE TABLE campana_marca_prueba (
    marca        text PRIMARY KEY,
    variante_id  uuid NOT NULL REFERENCES campana_variante (id),
    pedida_por   text NOT NULL,
    vence_en     timestamp with time zone NOT NULL,
    creada_en    timestamp with time zone NOT NULL
);

CREATE INDEX ix_marca_prueba_variante ON campana_marca_prueba (variante_id);

-- Las inscripciones de prueba que llegaron. Sin nombre, teléfono ni correo: solo que llegó, cuándo y desde dónde.
CREATE TABLE campana_prueba_recibida (
    id           uuid PRIMARY KEY,
    variante_id  uuid NOT NULL REFERENCES campana_variante (id),
    marca        text NOT NULL,
    dominio      text,
    recibida_en  timestamp with time zone NOT NULL
);

CREATE INDEX ix_prueba_recibida_variante ON campana_prueba_recibida (variante_id);

-- Las landings que ya tenían una versión aprobada antes de los pasos quedan Publicadas, sin comprobaciones.
INSERT INTO campana_paso (variante_id, publicada_en, publicada_por, publicada_antes, actualizado_en)
SELECT id, actualizado_en, 'antes de los pasos', true, actualizado_en
FROM campana_variante
WHERE version_aprobada IS NOT NULL;
