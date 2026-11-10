-- Marcas, fase 2 (specs/029-marcas): el evento es de una marca y una variante de campaña puede anunciarse desde una cuenta
-- de Meta de cualquier marca. No editar una vez aplicada.
--
-- Aditiva y portable a H2. Los eventos que ya existen pasan a Paraíso Renaser (la marca de V58) en esta misma migración y
-- recién después la columna pasa a obligatoria, así que ningún evento queda sin marca ni cambia lo demás (inscripciones,
-- conversaciones, pagos, landings publicadas).

ALTER TABLE evento ADD COLUMN marca_id uuid REFERENCES marca (id);
UPDATE evento SET marca_id = '0192a000-0000-7000-8000-000000000001' WHERE marca_id IS NULL;
ALTER TABLE evento ALTER COLUMN marca_id SET NOT NULL;
-- Un evento que no dice su marca (un cliente de antes, un script de ensayo) es de Paraíso Renaser, como los que ya existían.
ALTER TABLE evento ALTER COLUMN marca_id SET DEFAULT '0192a000-0000-7000-8000-000000000001';
CREATE INDEX ix_evento_marca ON evento (marca_id);

-- Desde qué cuenta se anuncia esta variante (regla 15). NULL = la de siempre: el enlace general o una cuenta sin registrar.
ALTER TABLE campana_variante ADD COLUMN red_cuenta_id uuid REFERENCES red_cuenta (id);
CREATE INDEX ix_variante_red_cuenta ON campana_variante (red_cuenta_id);
