-- Un QR reemitido no salia nunca.
--
-- La clave unica era (asistente, dia, plantilla, offset). Al reemitir un ticket, su
-- envio lleva el mismo offset que el del ticket anterior, chocaba y se descartaba
-- como "ya estaba": si el primero ya habia salido, el nuevo no salia; si seguia
-- pendiente, salia con el ticket INVALIDADO y la persona se quedaba en la puerta.
--
-- Ahora el ticket forma parte de la clave. Cada reemision deja su propia fila (el
-- historial de envios no se reescribe) y el mismo TicketEmitido procesado dos veces
-- sigue sin crear dos envios.
--
-- Centinela y no NULL, como dia_evento_id (V4): con NULL la clave no protege nada
-- (NULL <> NULL) y los indices parciales no existen en H2, donde corre la suite.

UPDATE envio_programado SET ticket_id = '00000000-0000-0000-0000-000000000000' WHERE ticket_id IS NULL;
ALTER TABLE envio_programado ALTER COLUMN ticket_id SET NOT NULL;

ALTER TABLE envio_programado DROP CONSTRAINT uq_envio_asistente_dia_plantilla_offset;
ALTER TABLE envio_programado
    ADD CONSTRAINT uq_envio_asistente_dia_plantilla_offset_ticket
    UNIQUE (asistente_id, dia_evento_id, plantilla, offset_min, ticket_id);
