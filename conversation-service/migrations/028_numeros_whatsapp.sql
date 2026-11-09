-- Varios números de WhatsApp en un solo bot, con coexistencia (spec 025). Solo aditiva: con un único número
-- todo se comporta como antes.
--
-- Cada número es una `cuenta_canal`. Aquí se le agrega lo que la consola necesita para administrarlo: nombre,
-- número visible (para los enlaces wa.me de la redirección), propósito, bienvenida y guía propias, si es el
-- principal, su estado y, si el número viene del registro integrado de Meta, su cuenta de WhatsApp (WABA) y
-- su token cifrado (AES-GCM, nunca sale por la API).
ALTER TABLE cuenta_canal ADD COLUMN nombre text CHECK (nombre IS NULL OR char_length(nombre) <= 60);
ALTER TABLE cuenta_canal ADD COLUMN numero_visible text
 CHECK (numero_visible IS NULL OR numero_visible ~ '^[1-9][0-9]{7,14}$');
ALTER TABLE cuenta_canal ADD COLUMN proposito text NOT NULL DEFAULT 'EVENTOS'
 CHECK (proposito IN ('EVENTOS','MARCA'));
ALTER TABLE cuenta_canal ADD COLUMN bienvenida text CHECK (bienvenida IS NULL OR char_length(bienvenida) <= 600);
ALTER TABLE cuenta_canal ADD COLUMN guia text CHECK (guia IS NULL OR char_length(guia) <= 4000);
ALTER TABLE cuenta_canal ADD COLUMN principal boolean NOT NULL DEFAULT false;
ALTER TABLE cuenta_canal ADD COLUMN estado text NOT NULL DEFAULT 'ACTIVO'
 CHECK (estado IN ('POR_CONECTAR','ACTIVO','PAUSADO','DESCONECTADO'));
ALTER TABLE cuenta_canal ADD COLUMN waba_id text;
ALTER TABLE cuenta_canal ADD COLUMN coexistencia boolean NOT NULL DEFAULT false;
ALTER TABLE cuenta_canal ADD COLUMN token_cifrado bytea;
ALTER TABLE cuenta_canal ADD COLUMN ultimo_aviso timestamptz;

-- Un solo principal por ámbito y proveedor: es el número de Renaser, dueño de las preguntas frecuentes generales.
CREATE UNIQUE INDEX cuenta_canal_principal ON cuenta_canal(ambito, proveedor) WHERE principal;
-- Los avisos `account_update` llegan con la WABA, no con el número.
CREATE INDEX cuenta_canal_waba ON cuenta_canal(waba_id) WHERE waba_id IS NOT NULL;

-- La única cuenta de WhatsApp que ya atiende (fase NUEVO) queda como principal. Su `numero_visible` queda vacío
-- y lo completa la consola; mientras tanto los enlaces usan la configuración del CRM. Sube la revisión: el trigger
-- `revision_creciente` (002) rechaza cualquier cambio de `cuenta_canal` que no la suba.
UPDATE cuenta_canal SET principal = true, estado = 'ACTIVO', revision = revision + 1
WHERE proveedor = 'whatsapp' AND fase = 'NUEVO'
AND (SELECT count(*) FROM cuenta_canal x WHERE x.proveedor = 'whatsapp' AND x.fase = 'NUEVO') = 1;

-- Coexistencia: un eco del dueño (lo que escribe desde su celular) pausa al bot en esa conversación hasta esta
-- hora. La cola de turnos la salta mientras `celular_hasta > now()`; «devolver al bot» la limpia.
ALTER TABLE conversacion ADD COLUMN celular_hasta timestamptz;
