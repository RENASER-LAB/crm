-- Alta tras una baja (23 nov 2026). Hasta aquí la baja era irreversible: quien escribió «BAJA» no volvía a
-- recibir nada, ni siquiera cuando él mismo escribía de nuevo pidiendo su entrada o se volvía a registrar en
-- una landing (caso real: el 20 oct escribió BAJA y el 7 y el 23 nov pidió su entrada sin respuesta).
-- Ahora la persona se da de alta sola al volver a escribir con un enlace de campaña `(c:…)` o 24 h después de
-- la baja (workers no cambian: lo decide el ingreso). La baja no se pierde: pasa a `supresion_alta`, y la
-- fila de `supresion` solo se puede borrar si su alta quedó registrada. Sigue sin poder modificarse.
CREATE TABLE supresion_alta (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, interlocutor text NOT NULL,
 motivo_baja text NOT NULL, procedencia_baja text NOT NULL, baja_at timestamptz NOT NULL,
 motivo_alta text NOT NULL CHECK(motivo_alta IN ('ENLACE_CAMPANA','ESCRIBIO_DE_NUEVO')),
 mensaje_id uuid_v7, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX supresion_alta_interlocutor ON supresion_alta(ambito, interlocutor);
DROP TRIGGER supresion_irreversible ON supresion;
CREATE TRIGGER supresion_irreversible BEFORE UPDATE ON supresion
 FOR EACH ROW EXECUTE FUNCTION impedir_retirada_baja();
CREATE FUNCTION exigir_alta_registrada() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NOT EXISTS(SELECT 1 FROM supresion_alta a WHERE a.ambito=OLD.ambito AND a.interlocutor=OLD.interlocutor
               AND a.baja_at=OLD.created_at) THEN
   RAISE EXCEPTION 'Una baja solo se levanta con su alta registrada en supresion_alta';
 END IF;
 RETURN OLD;
END;
$$;
CREATE TRIGGER supresion_solo_con_alta BEFORE DELETE ON supresion
 FOR EACH ROW EXECUTE FUNCTION exigir_alta_registrada();
