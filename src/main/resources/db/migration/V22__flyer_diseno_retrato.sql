-- Flyers: el cuarto diseño, el retrato (specs/003-flyers-de-campana, tercer ejemplo del dueño del
-- 07/10, R20 y data-model.md).
--
-- Solo amplía el CHECK del diseño que creó V21: lo quita y lo vuelve a crear con un valor más.
-- Ninguna fila deja de cumplirlo, y no toca datos, columnas ni otras restricciones. Va en el mismo
-- despliegue que V20 y V21, después del respaldo (T051).

ALTER TABLE flyer_version DROP CONSTRAINT ck_flyer_version_diseno;
ALTER TABLE flyer_version ADD CONSTRAINT ck_flyer_version_diseno CHECK (diseno IN ('EDITORIAL', 'DORADO', 'CLARO', 'RETRATO'));
