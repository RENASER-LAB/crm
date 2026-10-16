-- Instagram con «Facebook Login» (spec 014, research R4 revisada): UN token permanente de System User sirve a
-- todas las cuentas. De cada cuenta se guarda el token de la Página (cifrado, en credencial_cifrada) y, aquí, el
-- id de la Página: a ella se escribe (POST /{page-id}/messages) y a ella se suscribe la app. Para una cuenta de
-- Instagram, id_externo es el id del usuario de Instagram (el que llega en entry.id del webhook).
-- Para Facebook, id_externo ya es el id de la Página y id_pagina queda igual.
ALTER TABLE red_cuenta ADD COLUMN id_pagina text;
UPDATE red_cuenta SET id_pagina = id_externo WHERE red = 'FACEBOOK';

-- Las cuentas de Instagram conectadas con Instagram Login tienen un token que graph.facebook.com no acepta: hay
-- que reconectarlas con el token de System User. Conservan su fila (y sus reglas); quedan apagadas y avisadas.
UPDATE red_cuenta
   SET estado = 'REQUIERE_RECONEXION', activa = false, webhook_suscrito = false, vence_en = NULL,
       ultimo_error = 'Instagram ahora se conecta con el token de System User: reconecta la cuenta.',
       revision = (SELECT max(revision) FROM red_cuenta) + 1
 WHERE red = 'INSTAGRAM' AND tombstone = false;
