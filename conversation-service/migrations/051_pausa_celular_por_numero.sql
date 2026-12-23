-- Pausa del bot cuando el dueño contesta desde el celular, por número (23 dic 2026). En el 969 Kelin atiende
-- desde su WhatsApp: el bot se calla `pausa_celular_min` desde su último mensaje en ese chat (cada mensaje suyo
-- la reinicia). NULL = la pausa general del servicio (`celular_pausa_min`, 12 h), como hasta hoy.
ALTER TABLE cuenta_canal
 ADD COLUMN pausa_celular_min integer CHECK (pausa_celular_min IS NULL OR pausa_celular_min BETWEEN 1 AND 10080);
