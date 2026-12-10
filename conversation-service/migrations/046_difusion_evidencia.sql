-- Difusión con plantilla (spec 046): el permiso de cada persona queda siempre guardado en su envío.
-- Con una plantilla de finalidad CAMPANA ya lo cita la autorización de campaña; con una de finalidad TRAMITE (en
-- producción todas las filas lo son, también las de MARKETING) la política no admite una autorización CAMPANA, así
-- que la evidencia (origen, texto, versión, aceptado_en, evidencia, categoría y difusion_envio_id) vive aquí.
-- Idempotente: IF NOT EXISTS deja volver a aplicarla sin error. Aditiva: las filas anteriores quedan en NULL.
ALTER TABLE difusion_envio ADD COLUMN IF NOT EXISTS evidencia jsonb
 CHECK(evidencia IS NULL OR jsonb_typeof(evidencia)='object');
