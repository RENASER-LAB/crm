-- Redes sociales, fichas de publicación y páginas de Facebook (specs/008-fichas-publicacion): la última
-- copia buena de lo que se lee de Meta y no cabe en redes_copia (research R4, data-model.md).
--
-- V28 (T012, 12/10): NÚMERO PROVISIONAL. Antes del PR pasa al primer número libre de main en ese momento
-- (T053): hoy main llega a V23, la 005 usa V24 y V25, la 007 planea V27 y new-chatbot tiene sus V20–V26.
-- No editar una vez aplicada.
--
-- Solo aditiva: una tabla nueva con la misma forma que redes_copia (V20); ni redes_copia ni su CHECK
-- cambian. JSON como texto, igual que V20, porque los tests corren esto sobre H2.

-- Una fila por clave de caché. Cada respuesta buena de Meta pisa la anterior (una ficha con alguna cifra
-- caída no pisa una completa: lo decide CacheRedes) y se enseña solo si Meta falla (FR-007 y FR-034).
-- Nunca guarda la clave de Meta ni la de una página: guarda lo mismo que devuelve la API.
CREATE TABLE redes_copia_detalle (
    clave       text PRIMARY KEY,
    datos       text NOT NULL,
    generado_en timestamp with time zone NOT NULL,
    CONSTRAINT ck_redes_copia_detalle_clave CHECK (
        clave = 'paginas'
        OR clave LIKE 'publicaciones:fb:%'
        OR clave LIKE 'ficha:ig:%'
        OR clave LIKE 'ficha:fb:%'
        OR clave LIKE 'resumen:fb:%')
);
