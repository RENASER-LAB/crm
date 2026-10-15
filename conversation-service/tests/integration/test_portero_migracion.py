import psycopg
import pytest

from renaser_conversacion.dominio.modelos import nuevo_id

TABLAS = (
    "portero_cuenta",
    "portero_regla",
    "portero_evento",
    "portero_interaccion",
    "portero_envio",
    "portero_cupo",
    "portero_vinculo_token",
    "portero_embudo_dia",
    "portero_sobre",
)


def test_021_es_aditiva_y_envio_de_whatsapp_sigue_igual(almacen):
    with almacen.conexion() as c:
        cols = {
            r["column_name"]: r["is_nullable"]
            for r in c.execute(
                "SELECT column_name, is_nullable FROM information_schema.columns "
                "WHERE table_schema=current_schema() AND table_name='envio'"
            ).fetchall()
        }
        # Los dos campos nuevos son opcionales: ningún insert de WhatsApp los menciona.
        assert cols["destino_remoto"] == "YES" and cols["contexto"] == "YES"
        for t in TABLAS:
            assert c.execute("SELECT to_regclass(%s) AS r", (t,)).fetchone()["r"] is not None


def test_una_sola_respuesta_privada_por_comentario(almacen):
    cuenta, r1, r2 = str(nuevo_id()), str(nuevo_id()), str(nuevo_id())
    with almacen.conexion() as c:
        c.execute("INSERT INTO portero_cuenta(id,red,id_externo) VALUES(%s,'instagram','ig-1')", (cuenta,))
        for r in (r1, r2):
            c.execute(
                "INSERT INTO portero_regla(id,cuenta_id,alcance,disparador) VALUES(%s,%s,'TODAS','X')",
                (r, cuenta),
            )
        ins = (
            "INSERT INTO portero_interaccion(id,cuenta_id,regla_id,persona_externa,tipo,id_externo,"
            "resultado,pierna_privada) VALUES(%s,%s,%s,'p','COMENTARIO','c1','COINCIDIO',%s)"
        )
        c.execute(ins, (str(nuevo_id()), cuenta, r1, "PENDIENTE"))
        # Una segunda regla puede registrar que la saltó, pero no una segunda privada.
        c.execute(ins, (str(nuevo_id()), cuenta, r2, "SALTADA"))
        with pytest.raises(psycopg.errors.UniqueViolation):
            c.execute(ins, (str(nuevo_id()), cuenta, str(r1), "PENDIENTE"))
