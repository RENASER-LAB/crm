-- Varios dominios para la «Ruta URL» de las landings (deploy/landings-subdominio.md): cada landing elige en cuál
-- se abre, y la misma ruta puede repetirse en dominios distintos. No editar una vez aplicada.
--
-- Solo aditiva salvo la restricción única, que pasa de la ruta sola a (dominio, ruta). NULL en dominio_url = el
-- dominio principal (renaser.campanas.dominio-landings): así quedan las rutas que ya existían. El CRM guarda el
-- dominio explícito al fijar una ruta cuando hay dominios configurados.
ALTER TABLE campana_variante ADD COLUMN dominio_url text;
ALTER TABLE campana_variante DROP CONSTRAINT uq_variante_ruta_url;
ALTER TABLE campana_variante ADD CONSTRAINT uq_variante_dominio_ruta_url UNIQUE (dominio_url, ruta_url);
