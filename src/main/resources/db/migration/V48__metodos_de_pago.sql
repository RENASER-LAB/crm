-- Métodos de pago por cuenta de cobro y por orden (specs/022). Solo aditiva y portable a H2.
--
-- Qué métodos ofrece una cuenta (los que Niubiz tiene activados para ese comercio): lista separada por comas con
-- TARJETA, YAPE y CIP. Las cuentas que ya existen quedan con TARJETA, que es lo que cobraban.
ALTER TABLE cuenta_cobro ADD COLUMN metodos text NOT NULL DEFAULT 'TARJETA';

-- Con qué método eligió pagar la persona, el CIP de PagoEfectivo si lo pidió (así el aviso del CIP encuentra su orden
-- sin tocar la referencia del enlace) y cuántas veces probó un código de Yape. El código de Yape NO se guarda: solo el conteo.
ALTER TABLE orden_pago ADD COLUMN metodo text CHECK (metodo IN ('TARJETA', 'YAPE', 'CIP'));
ALTER TABLE orden_pago ADD COLUMN referencia_cip text;
ALTER TABLE orden_pago ADD COLUMN cip_texto text;
ALTER TABLE orden_pago ADD COLUMN cip_vence_en timestamp with time zone;
ALTER TABLE orden_pago ADD COLUMN intentos_yape integer NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX uq_orden_referencia_cip ON orden_pago (proveedor, referencia_cip);
