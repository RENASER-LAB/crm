-- Tipo y día de la operación comercial del servicio de conversación, para entregar después sus
-- entradas QR (GET /operaciones/{id}/entradas). Solo aditiva; las filas previas quedan en NULL y no
-- entregan entradas.
ALTER TABLE conversacion_operacion ADD COLUMN tipo text;
ALTER TABLE conversacion_operacion ADD COLUMN dia_id uuid;
