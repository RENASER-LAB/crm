-- Difusión con plantilla (spec 047): el bot guarda el nombre con que el CRM le pidió escribir a cada persona, para
-- preguntarle «¿Te inscribo como {nombre}?» cuando toca un botón de la difusión en vez de pedirle el nombre.
-- Idempotente: IF NOT EXISTS deja volver a aplicarla sin error. Aditiva: las filas anteriores quedan en NULL.
ALTER TABLE difusion_envio ADD COLUMN IF NOT EXISTS nombre text
 CHECK(nombre IS NULL OR char_length(nombre) BETWEEN 1 AND 120);
