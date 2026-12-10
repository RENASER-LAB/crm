-- Copia de lectura de «quién es cliente» por número (spec 040, C8). La empuja el CRM; el bot nunca decide quién
-- es cliente. Solo aditiva: ninguna tabla ni columna existente cambia, y sin filas el bot trata a todos como hasta hoy.
--
--   programa     texto libre que puso el equipo (1 a 120); una persona puede tener varios por número.
--   comprado_en  fecha de compra, si el equipo la dio.
--   saludado_en  última vez que se le mandó el texto de cliente (una vez por ventana de 24 h); el CRM no lo toca
--                y reconciliar un número lo conserva.
CREATE TABLE cliente_cuenta (
 ambito text NOT NULL, cuenta_id uuid_v7 NOT NULL, interlocutor text NOT NULL,
 programa text NOT NULL CHECK (char_length(programa) BETWEEN 1 AND 120), comprado_en date,
 saludado_en timestamptz,
 actualizado_en timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (cuenta_id, interlocutor, programa),
 FOREIGN KEY (cuenta_id, ambito) REFERENCES cuenta_canal(id, ambito));
CREATE INDEX cliente_cuenta_persona_idx ON cliente_cuenta (ambito, interlocutor);
