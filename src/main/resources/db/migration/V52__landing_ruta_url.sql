-- «Ruta URL» de cada landing, como en Systeme.io: https://<subdominio de las landings>/<ruta>
-- (renaser.campanas.dominio-landings, deploy/landings-subdominio.md). No editar una vez aplicada.
--
-- Solo aditiva. NULL = sin ruta propia: la landing sigue solo en /l/<código>/, como hasta ahora. Se guarda ya
-- normalizada (minúsculas, números y guiones) y no se repite entre landings: una archivada la suelta al archivarse.
ALTER TABLE campana_variante ADD COLUMN ruta_url text;
ALTER TABLE campana_variante ADD CONSTRAINT uq_variante_ruta_url UNIQUE (ruta_url);
ALTER TABLE campana_variante ADD CONSTRAINT ck_variante_ruta_url
    CHECK (ruta_url IS NULL OR char_length(ruta_url) BETWEEN 2 AND 80);
