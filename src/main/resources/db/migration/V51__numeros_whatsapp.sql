-- Varios números de WhatsApp en un solo bot (specs/025-varios-numeros-whatsapp). No editar una vez aplicada.
--
-- Solo aditiva y portable a H2. Los números viven en el bot (su cuenta_canal); aquí solo se guarda qué números atiende
-- cada evento, con una copia del nombre y del número visible para armar los enlaces sin llamar al bot. Ojo: la tabla
-- vieja numero_whatsapp de V1 no se usa y no es esta.

CREATE TABLE evento_numero (
    evento_id      uuid NOT NULL REFERENCES evento (id) ON DELETE CASCADE,
    -- La cuenta_canal.id del bot (UUIDv7).
    cuenta_id      uuid NOT NULL,
    numero_visible text NOT NULL,
    nombre         text NOT NULL,
    -- 0 es el número de los enlaces y de las inscripciones por la landing.
    orden          integer NOT NULL CHECK (orden >= 0),
    CONSTRAINT pk_evento_numero PRIMARY KEY (evento_id, cuenta_id)
);

-- Un evento sin filas es un evento del principal: así quedan todos los existentes.

-- La cuenta por la que se inscribió la persona (subject_ref.account_id de INSCRIBIR). Nula si fue por la landing o antes de esta spec.
ALTER TABLE asistente ADD COLUMN cuenta_whatsapp_id uuid;
