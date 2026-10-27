-- Dudas frecuentes para postulantes de EX (specs/014-postulantes-hacia-eventos, punto 15). No editar una vez aplicada.
--
-- Solo aditiva. «Para quién» de cada pregunta: GENERAL (la IA general, como hasta ahora) o POSTULANTES (solo la IA de
-- postulantes del bot). Las existentes quedan GENERAL: su contenido en el feed no cambia y no se republican.
ALTER TABLE conocimiento_faq ADD COLUMN publico text NOT NULL DEFAULT 'GENERAL'
    CHECK (publico IN ('GENERAL', 'POSTULANTES'));
