"""T013: el motor de recorridos. Pasos aprobados, botones, acciones y estados."""

import pytest
from recorridos_util import CODIGO_A, Mundo, botones, con_texto, gratuita, pagada

from renaser_conversacion.agentes.coordinador import Coordinador
from renaser_conversacion.dominio import recorridos
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.settings import Settings

GRUPO = "https://chat.whatsapp.com/PruebaLocal1234567890"


@pytest.fixture
def mundo(almacen, cuenta):
    almacen.settings.grupo_whatsapp_url = GRUPO
    return Mundo(almacen, cuenta, coordinador=Coordinador(Settings(_env_file=None, environment="test")))


def eventos(almacen, tipo="recorrido.cambio"):
    with almacen.conexion() as conn:
        return conn.execute(
            "SELECT * FROM trabajo_integracion WHERE tipo=%s ORDER BY secuencia, created_at", (tipo,)
        ).fetchall()


async def test_el_codigo_abre_el_recorrido_con_el_primer_paso_aprobado(mundo):
    campana = mundo.campana(definicion=gratuita())
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert propuesta.motivo.startswith(f"recorrido:{campana}:1:bienvenida")
    assert propuesta.respuesta == (
        f"¡Hola! Gracias por escribir sobre Taller de liderazgo del "
        f"{recorridos._fechas_texto([mundo.fecha])} en Hotel Ficticio, Av. Ejército 101."
    )
    assert botones(propuesta) == [
        (f"paso:{campana}:1:bienvenida:o1", "Quiero inscribirme"),
        (f"paso:{campana}:1:bienvenida:o2", "Más detalles"),
        (f"paso:{campana}:1:bienvenida:o3", "Hablar con alguien"),
    ]
    [r] = mundo.recorridos()
    assert (r["campana_id"], r["version"], r["paso"], r["estado_canonico"], r["abierto"]) == (
        campana,
        1,
        "bienvenida",
        "INTERES",
        True,
    )


async def test_los_ids_de_boton_caben_en_el_limite_de_meta(mundo):
    campana = mundo.campana(definicion=gratuita())
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert all(len(i) <= 256 for i, _ in botones(propuesta))
    assert recorridos.leer_boton(botones(propuesta)[0][0]) == ("paso", campana, 1, "bienvenida", "o1")


async def test_un_boton_lleva_al_paso_siguiente_y_el_estado_solo_avanza(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    assert propuesta.respuesta.startswith("Será ") and "a las 09:00" in propuesta.respuesta
    [r] = mundo.recorridos()
    assert (r["paso"], r["estado_canonico"]) == ("detalles", "INTERES")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:detalles:o3")  # «Volver»
    assert propuesta.motivo.endswith(":bienvenida")
    assert mundo.recorridos()[0]["paso"] == "bienvenida"


async def test_un_dato_del_evento_se_responde_con_el_dato_publicado_y_los_mismos_botones(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:detalles:o2")
    assert propuesta.respuesta == "🧭 Cómo llegar: Frente al parque, segundo piso."
    assert [i for i, _ in botones(propuesta)][0].startswith(f"paso:{campana}:1:detalles:")
    assert mundo.recorridos()[0]["paso"] == "detalles"


async def test_la_persona_escribe_y_el_modo_cerrado_elige_la_opcion_sin_redactar_nada(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    propuesta = await mundo.decir("quiero ver cómo llegar")  # coincide con una sola opción
    assert propuesta.respuesta == "🧭 Cómo llegar: Frente al parque, segundo piso."
    propuesta = await mundo.decir("Volver")  # coincidencia única: opción «Volver»
    assert propuesta.motivo.endswith(":bienvenida")


async def test_texto_que_ninguna_opcion_cubre_pasa_de_largo_y_deja_el_paso(mundo):
    mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert await mundo.decir("¿hay estacionamiento cerca?") is None
    assert mundo.recorridos()[0]["paso"] == "bienvenida"


async def test_sin_modelo_ni_coordinador_el_texto_libre_pasa_de_largo(almacen, cuenta):
    mundo = Mundo(almacen, cuenta)
    mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert await mundo.decir("quiero anotarme") is None


async def test_campana_sin_recorrido_publicado_no_cambia_nada(mundo, almacen):
    mundo.campana(definicion=None)
    assert await mundo.decir(f"Hola (c:{CODIGO_A})") is None
    assert mundo.recorridos() == []
    assert eventos(almacen) == []


async def test_derivar_pasa_a_una_persona_y_el_recorrido_sigue_abierto(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o3")
    assert propuesta.derivar and mundo.recorridos()[0]["abierto"]


async def test_terminar_cierra_el_recorrido_con_su_motivo(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    # El paso final solo se alcanza por un hecho: se coloca ahí como lo haría el worker de hechos.
    with mundo.almacen.conexion() as conn:
        conn.execute("UPDATE recorrido SET paso='gracias',revision=revision+1")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:gracias:o1")
    [r] = mundo.recorridos()
    assert (r["abierto"], r["motivo_cierre"]) == (False, "TERMINADO")
    assert "Con gusto" in propuesta.respuesta


async def test_a_un_paso_que_solo_se_alcanza_por_hecho_no_se_llega_con_un_boton(mundo):
    definicion = gratuita()
    definicion["pasos"][1]["opciones"][2]["accion"]["paso"] = "gracias"  # «Volver» apuntaría al final
    campana = mundo.campana(definicion=definicion)
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:detalles:o3")
    assert propuesta.motivo.endswith(":detalles")  # se repite el paso, no salta
    assert mundo.recorridos()[0]["paso"] == "detalles"


async def test_un_dato_que_falta_no_se_envia_ni_se_inventa_y_pasa_a_una_persona(mundo):
    mundo.campana(definicion=con_texto(gratuita(), "bienvenida", "El precio es {{precio}}."))
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_A})")  # campaña gratuita: no hay precio publicado
    assert propuesta.derivar and "{{" not in propuesta.respuesta and "precio" not in propuesta.respuesta


async def test_un_marcador_desconocido_tampoco_sale(mundo):
    mundo.campana(definicion=con_texto(gratuita(), "bienvenida", "Hola {{nombre_secreto}}"))
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert propuesta.derivar and "{{" not in propuesta.respuesta


async def test_un_texto_que_con_los_datos_pasa_de_1024_no_se_recorta(mundo):
    mundo.campana(definicion=con_texto(gratuita(), "bienvenida", "{{como_llegar}} " * 60))
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert propuesta.derivar


async def test_un_boton_viejo_repite_el_paso_actual_sin_cambiar_el_estado(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")  # del paso anterior
    assert propuesta.motivo.endswith(":detalles")
    assert mundo.recorridos()[0]["paso"] == "detalles"


async def test_un_boton_de_otro_flujo_no_toca_el_recorrido(mundo):
    mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert await mundo.decir(boton="menu:eventos") is None
    assert mundo.recorridos()[0]["paso"] == "bienvenida"


async def test_inscribir_delega_en_las_herramientas_solo_con_el_evento_de_la_campana(almacen, cuenta):
    vistas = []

    class Herramientas:
        async def atender_turno(self, turno):
            vistas.append(turno)
            return Propuesta(respuesta="Inscripción: Taller de liderazgo", motivo="oferta_consentimiento")

    mundo = Mundo(almacen, cuenta, herramientas=Herramientas())
    campana = mundo.campana(definicion=gratuita())
    mundo.campana("bcde3456", ciudad="Lima")  # otro evento publicado que no es de esta campaña
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")
    assert propuesta.motivo == "oferta_consentimiento"
    [turno] = vistas
    assert turno["intencion"] == "inscribir"
    assert [p["contenido"]["facts"]["evento_id"] for p in turno["publicaciones"]] == [
        str(mundo.eventos[CODIGO_A])
    ]
    [r] = mundo.recorridos()
    assert r["estado_canonico"] == "INTERES"  # la inscripción solo la fija un hecho del CRM


async def test_inscribir_sin_crm_no_promete_nada(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")
    assert "inscrit" not in propuesta.respuesta.lower().replace("no te inscribas", "")
    assert mundo.recorridos()[0]["estado_canonico"] == "INTERES"


async def test_unirse_al_grupo_sin_grupo_en_la_campana_no_manda_enlace_ni_cambia_el_estado(mundo):
    # 23 nov 2026: campaña sin grupo = no se entrega ninguno (ni el general); el recorrido no se mueve.
    definicion = gratuita()
    definicion["pasos"][1]["opciones"][1] = {
        "id": "o2",
        "texto": "Unirme al grupo",
        "accion": {"tipo": "UNIRSE_GRUPO"},
    }
    campana = mundo.campana(definicion=definicion)
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:detalles:o2")
    assert GRUPO not in (propuesta.respuesta or "")
    assert mundo.recorridos()[0]["estado_canonico"] == "INTERES"


async def test_pagado_el_enlace_de_pago_lleva_a_checkout_y_nunca_a_pago_confirmado(mundo):
    campana = mundo.campana(
        definicion=pagada(),
        acceso="PAGO",
        precio="150.00",
        moneda="PEN",
        enlace_pago="https://pay.hotmart.com/X1",
    )
    propuesta = await mundo.decir(f"Hola (c:{CODIGO_A})")
    assert propuesta.respuesta == "Hola, te cuento de Taller de liderazgo."
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")
    assert propuesta.respuesta == "La inversión es S/ 150."
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:condiciones:o1")
    assert propuesta.respuesta == "Aquí está tu enlace: https://pay.hotmart.com/X1"
    [r] = mundo.recorridos()
    assert (r["paso"], r["estado_canonico"]) == ("checkout", "CHECKOUT")


async def test_pagado_sin_enlace_publicado_pasa_a_una_persona(mundo):
    campana = mundo.campana(definicion=pagada(), acceso="PAGO", precio="150")
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o1")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:condiciones:o1")
    assert propuesta.derivar
    assert mundo.recorridos()[0]["estado_canonico"] == "CONDICIONES"


def test_el_estado_solo_avanza_y_no_salta_un_estado_duro():
    f = recorridos.estado_por_paso
    assert f("GRATUITO", "INTERES", "INTERES") == "INTERES"
    assert f("GRATUITO", "INTERES", "EXPERIENCIA") == "INTERES"  # antes tiene que ocurrir la inscripción
    assert f("GRATUITO", "INTERES", "INSCRIPCION") == "INTERES"  # un estado duro no lo pone un paso
    assert f("PAGADO", "INTERES", "CONDICIONES") == "CONDICIONES"
    assert f("PAGADO", "CONDICIONES", "CHECKOUT") == "CHECKOUT"
    assert f("PAGADO", "CHECKOUT", "CONDICIONES") == "CHECKOUT"  # no retrocede
    assert f("PAGADO", "CHECKOUT", "PREPARACION") == "CHECKOUT"  # falta el pago confirmado
    assert f("PAGADO", "PAGO_CONFIRMADO", "PREPARACION") == "PREPARACION"


async def test_cada_cambio_deja_un_evento_y_un_sobre_ordenado_para_el_crm(mundo, almacen):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    await mundo.decir(boton=f"paso:{campana}:1:detalles:o2")
    with almacen.conexion() as conn:
        historial = conn.execute(
            "SELECT secuencia,tipo,de,a,accion FROM recorrido_evento ORDER BY secuencia"
        ).fetchall()
    assert [(h["secuencia"], h["tipo"], h["a"]) for h in historial] == [
        (1, "ABIERTO", "bienvenida"),
        (2, "PASO", "detalles"),
        (3, "ACCION", "detalles"),
    ]
    sobres = eventos(almacen)
    assert [s["secuencia"] for s in sobres] == [1, 2, 3]
    assert {s["entity_type"] for s in sobres} == {"recorrido"} and len({s["entidad_id"] for s in sobres}) == 1
    ultimo = sobres[-1]["payload"]
    assert (ultimo["paso"], ultimo["estado_canonico"], ultimo["abierto"], ultimo["campana_id"]) == (
        "detalles",
        "INTERES",
        True,
        str(campana),
    )
    assert set(ultimo) == {
        "subject_ref", "recorrido_id", "campana_id", "version", "paso", "estado_canonico", "abierto",
    }  # fmt: skip


async def test_un_turno_reintentado_no_repite_la_transicion(mundo):
    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    primera = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2", completar=False)
    assert primera.motivo.endswith(":detalles")
    turno = mundo.turno
    # El worker se cayó antes de confirmar: el mismo turno se atiende otra vez.
    segunda = await mundo.motor.atender(turno)
    assert segunda.motivo.endswith(":detalles")
    assert mundo.recorridos()[0]["paso"] == "detalles"
    with mundo.almacen.conexion() as conn:
        n = conn.execute("SELECT count(*) AS n FROM recorrido_evento").fetchone()["n"]
    assert n == 2  # ABIERTO y un solo PASO


async def test_q10_con_la_conversacion_tomada_por_una_persona_el_flujo_no_avanza_y_retoma_al_devolverla(
    mundo,
):
    from renaser_conversacion.dominio.modelos import Entrada, ahora

    campana = mundo.campana(definicion=gratuita())
    await mundo.decir(f"Hola (c:{CODIGO_A})")
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o3")  # «Hablar con alguien»
    assert propuesta.derivar
    paso_antes = mundo.recorridos()[0]["paso"]
    boton = {"id": f"paso:{campana}:1:bienvenida:o2", "title": "x"}
    mundo.almacen.ingresar(
        [
            Entrada(
                cuenta_externa=mundo.cuenta["cuenta_externa"],
                provider_message_id="w-toma",
                remitente="51999999001",
                tipo="interactive",
                texto="",
                timestamp=ahora().replace(microsecond=0),
                contenido={"interactive": {"type": "button_reply", "button_reply": boton}},
            )
        ]
    )
    assert mundo.cola.tomar() is None  # tomada: el bot no procesa nada
    assert mundo.recorridos()[0]["paso"] == paso_antes
    mundo.devolver()
    propuesta = await mundo.decir(boton=f"paso:{campana}:1:bienvenida:o2")
    assert propuesta.motivo.endswith(":detalles")  # retoma al devolverla
