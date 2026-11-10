-- Archivar eventos (spec 030): un evento archivado no se ofrece, no admite inscripciones y no se edita, pero conserva
-- todo lo suyo. NULL = activo. Aditiva: los eventos que ya existen quedan activos. No editar una vez aplicada.
ALTER TABLE evento ADD COLUMN archivado_en timestamp with time zone;
