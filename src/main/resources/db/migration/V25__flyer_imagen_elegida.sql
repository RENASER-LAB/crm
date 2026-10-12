-- Flyers: la imagen que usa el flyer, la foto subida o la imagen con IA (specs/005-editor-flyer,
-- FR-130, T043; decisión del dueño del 12/10).
--
-- Una columna nueva, nula, y nada más: solo aditiva. No toca ninguna fila, columna ni restricción de
-- V21 a V24. Nula vale la regla de antes (FR-021 de la 003): la foto si la hay, si no el fondo. Que la
-- elegida exista lo comprueba el servidor, no la base: quitar el fondo la vuelve a nula. No se
-- despliega sin el respaldo previo de la base (T039), como V21 a V24.

ALTER TABLE flyer ADD COLUMN imagen text;
ALTER TABLE flyer ADD CONSTRAINT ck_flyer_imagen CHECK (imagen IS NULL OR imagen IN ('FOTO', 'FONDO'));
