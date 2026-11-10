-- Seguimiento (specs/031, D-15): entre las lecturas pedidas, la que una persona pide con «Analizar» o «Recalcular» va antes que
-- la lectura diaria. No editar una vez aplicada. Solo aditiva y portable a H2.
ALTER TABLE seguimiento_caso ADD COLUMN analisis_manual boolean NOT NULL DEFAULT false;
