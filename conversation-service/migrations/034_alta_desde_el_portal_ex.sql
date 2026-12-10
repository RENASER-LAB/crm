-- Alta desde el portal de EX (spec 034, 24 nov 2026). Quien escribió BAJA puede volver encendiendo los avisos de
-- WhatsApp en el portal de EX, con el consentimiento que firma allí: EX llama a `POST /v1/ex/vinculaciones` con
-- motivo ACTIVACION, o la persona escribe al bot con una espera vigente de EX. Las dos quedan como alta
-- `PORTAL_EX`. Solo se amplía el CHECK de la 032: la baja sigue conservándose en `supresion_alta` y los triggers
-- no cambian.
ALTER TABLE supresion_alta DROP CONSTRAINT supresion_alta_motivo_alta_check;
ALTER TABLE supresion_alta ADD CONSTRAINT supresion_alta_motivo_alta_check
 CHECK(motivo_alta IN ('ENLACE_CAMPANA','ESCRIBIO_DE_NUEVO','PORTAL_EX'));
