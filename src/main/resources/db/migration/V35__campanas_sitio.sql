-- Landings hechas con el generador (specs/010-generador-landings): una versión puede ser un SITIO de varias
-- páginas (landing, versión corta, cuestionario y gracias, con su CSS e imágenes) en vez de un HTML suelto.
-- No editar una vez aplicada.
--
-- Solo aditiva: una columna nueva. Con NULL la versión es un HTML suelto, como hasta ahora. Con valor es un
-- JSON con el prefijo donde viven los archivos en el almacén, las páginas, cuántos archivos son y cuánto pesa
-- el zip subido. bytes sigue siendo el de la página principal (index.html), que es la que se revisa.
ALTER TABLE campana_version ADD COLUMN sitio text;
