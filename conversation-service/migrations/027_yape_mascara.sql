-- El código de Yape se oculta en CUALQUIER mensaje con seis dígitos mientras dure la ventana de un pago por Yape: desde que el bot lo
-- pide hasta 15 minutos después del último intento. La fila de espera sigue existiendo cerrada (abierta = false) para marcar esa ventana;
-- `secreto` ahora se guarda CIFRADO (AES-GCM) y `expira_en` se corre al último intento.
ALTER TABLE pago_yape_espera ADD COLUMN abierta boolean NOT NULL DEFAULT true;
