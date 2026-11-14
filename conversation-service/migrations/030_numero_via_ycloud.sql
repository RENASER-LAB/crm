-- Intermediario de cada número de WhatsApp: `meta` (Cloud API directa, como hasta hoy) o `ycloud` (YCloud, proveedor
-- de tecnología de Meta, con coexistencia). Solo aditiva: todos los números existentes quedan en `meta`.
--
-- `proveedor` sigue significando la red (whatsapp, instagram, messenger); `via` dice por dónde sale y entra el
-- tráfico de WhatsApp. Un número `ycloud` guarda en `cuenta_externa` su número en E.164 sin «+» (YCloud no usa
-- phone_number_id); su clave de API y el secreto del webhook viven en el entorno del bot, no en la base.
ALTER TABLE cuenta_canal ADD COLUMN via text NOT NULL DEFAULT 'meta' CHECK (via IN ('meta','ycloud'));
