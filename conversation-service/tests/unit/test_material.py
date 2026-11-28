"""B-03 (spec 040, C6): la palabra clave elige la pieza; el envío lo arma el código con piezas aprobadas."""

from uuid import uuid4

import httpx
import pytest
from pydantic import SecretStr

from renaser_conversacion.dominio import material
from renaser_conversacion.dominio.material import Material, coincidencias
from renaser_conversacion.dominio.modelos import ErrorDominio
from renaser_conversacion.dominio.politica import ADAPTADOR_CONTENIDO
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.crm_material import CrmMaterial, EnlaceDeMaterial

ENLACE = "https://crm.example.pe/archivos/bienvenida?clave=k&mime=application%2Fpdf&exp=1&firma=ab"
CUENTA = uuid4()


def pieza(nombre, tipo="PDF", palabras=("ficha",), id=None, descripcion=None):
    return {
        "id": str(id or uuid4()),
        "tipo": tipo,
        "nombre": nombre,
        "descripcion": descripcion,
        "palabras": list(palabras),
        "mime": "application/pdf",
        "bytes": 1000,
    }


def turno(texto, piezas, fila=None, **marca):
    contenido = {"text": {"body": texto}}
    if fila:
        contenido = {"interactive": {"type": "list_reply", "list_reply": {"id": fila, "title": "x"}}}
    entrada = {"tipo": "interactive" if fila else "text", "texto": texto, "contenido": contenido}
    facts = ({"material": piezas} if piezas is not None else {}) | marca
    return {"cuenta_id": CUENTA, "entradas": [entrada], "marca": facts}


class CrmFalso:
    def __init__(self, respuesta=ENLACE, error=None):
        self.respuesta, self.error, self.pedidos = respuesta, error, []

    async def enlace(self, cuenta_id, material_id):
        self.pedidos.append((cuenta_id, material_id))
        if self.error:
            raise self.error
        return None if self.respuesta is None else EnlaceDeMaterial(enlace=self.respuesta)


# ---- coincidencia ----------------------------------------------------------------------------------------
@pytest.mark.parametrize(
    ("texto", "palabras", "coincide"),
    [
        ("me pasas la FICHA del lote", ["ficha"], True),
        ("Ficha técnica, por favor", ["ficha tecnica"], True),
        ("la ficha tecnica del lote", ["ficha técnica"], True),
        ("fichas del lote", ["ficha"], False),  # palabra completa: no «fichas»
        ("deficha", ["ficha"], False),
        ("quiero el BROCHURE!", ["brochure"], True),
        ("la técnica de la ficha", ["ficha tecnica"], False),  # la frase va junta y en orden
        ("   ", ["ficha"], False),
        ("hola", [], False),
    ],
)
def test_coincide_por_palabra_completa_sin_tildes_ni_mayusculas(texto, palabras, coincide):
    assert bool(coincidencias(texto, [pieza("A", palabras=palabras)])) is coincide


def test_ordena_por_aciertos_y_luego_por_nombre():
    a, b, c = (
        pieza("Beta", palabras=["lote"]),
        pieza("Alfa", palabras=["lote"]),
        pieza("Gama", palabras=["lote", "ficha"]),
    )
    halladas = coincidencias("la ficha del lote", [a, b, c])
    assert [h.pieza["nombre"] for h in halladas] == ["Gama", "Alfa", "Beta"]
    assert [h.aciertos for h in halladas] == [2, 1, 1]


# ---- decisión ---------------------------------------------------------------------------------------------
@pytest.mark.asyncio
async def test_sin_biblioteca_o_sin_coincidencia_no_hace_nada_ni_consulta():
    crm = CrmFalso()
    m = Material(crm)
    assert await m.atender(turno("ficha", None)) is None
    assert await m.atender(turno("ficha", [])) is None
    assert await m.atender(turno("hola", [pieza("Ficha")])) is None
    assert await Material(None).atender(turno("ficha", [pieza("Ficha")])) is None
    assert crm.pedidos == []


@pytest.mark.asyncio
async def test_una_coincidencia_envia_el_pdf_con_su_nombre_y_el_enlace_pedido_ahora():
    crm = CrmFalso()
    p = pieza("Ficha del lote")
    propuesta = await Material(crm).atender(turno("me pasas la ficha", [p]))
    assert crm.pedidos == [(CUENTA, p["id"])]
    contenido = ADAPTADOR_CONTENIDO.validate_python(propuesta.contenido.model_dump(mode="json")).model_dump(
        mode="json"
    )
    assert contenido == {
        "type": "media",
        "kind": "document",
        "link": ENLACE,
        "caption": material.LINEA_NEUTRA,
        "filename": "Ficha del lote.pdf",
    }
    assert propuesta.motivo == f"material:{p['id']}" and not propuesta.derivar


@pytest.mark.asyncio
async def test_la_linea_es_de_la_marca_si_la_tiene_y_nunca_nombra_una_marca_en_el_codigo():
    propuesta = await Material(CrmFalso()).atender(
        turno("ficha", [pieza("Ficha")], material_linea="Claro, te la comparto:")
    )
    assert propuesta.contenido.caption == "Claro, te la comparto:"
    assert "renaser" not in material.LINEA_NEUTRA.lower()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("tipo", "esperado"),
    [
        ("IMAGEN", {"kind": "image", "caption": f"{material.LINEA_NEUTRA}\nPieza"}),
        ("VIDEO", {"kind": "video", "caption": f"{material.LINEA_NEUTRA}\nPieza"}),
        ("AUDIO", {"kind": "audio"}),
    ],
)
async def test_imagen_video_y_audio(tipo, esperado):
    propuesta = await Material(CrmFalso()).atender(turno("ficha", [pieza("Pieza", tipo=tipo)]))
    contenido = propuesta.contenido.model_dump(mode="json")
    assert contenido == {"type": "media", "link": ENLACE} | esperado
    if tipo == "AUDIO":  # sin pie ni nombre de archivo
        assert "caption" not in contenido and "filename" not in contenido


@pytest.mark.asyncio
async def test_un_enlace_sale_como_texto_con_su_direccion():
    propuesta = await Material(CrmFalso("https://ejemplo.pe/catalogo")).atender(
        turno("ficha", [pieza("Catálogo", tipo="ENLACE")])
    )
    assert propuesta.respuesta == f"{material.LINEA_NEUTRA}\nCatálogo\nhttps://ejemplo.pe/catalogo"
    assert getattr(propuesta, "contenido", None) is None


@pytest.mark.asyncio
async def test_varias_coincidencias_ofrecen_una_lista_sin_pedir_ningun_enlace():
    crm = CrmFalso()
    piezas = [pieza(f"Pieza {n}", descripcion="d" * 100) for n in range(3)]
    propuesta = await Material(crm).atender(turno("ficha", piezas))
    contenido = propuesta.contenido
    assert [f.title for f in contenido.rows] == ["Pieza 0", "Pieza 1", "Pieza 2"]
    assert [f.id for f in contenido.rows] == [f"material:{p['id']}" for p in piezas]
    assert all(len(f.description) <= 72 for f in contenido.rows)
    assert crm.pedidos == []


@pytest.mark.asyncio
async def test_mas_de_diez_se_recortan_a_las_diez_mejores():
    piezas = [pieza(f"P{n:02d}", palabras=["ficha"]) for n in range(12)]
    piezas[11]["palabras"] = ["ficha", "lote"]  # acierta dos: va primera
    propuesta = await Material(CrmFalso()).atender(turno("ficha del lote", piezas))
    titulos = [f.title for f in propuesta.contenido.rows]
    assert len(titulos) == 10 and titulos[0] == "P11" and titulos[1:] == [f"P{n:02d}" for n in range(9)]


@pytest.mark.asyncio
async def test_el_titulo_de_la_fila_se_recorta_a_24_caracteres():
    piezas = [pieza("Un nombre larguísimo de una ficha técnica"), pieza("Otra")]
    propuesta = await Material(CrmFalso()).atender(turno("ficha", piezas))
    assert max(len(f.title) for f in propuesta.contenido.rows) <= 24


@pytest.mark.asyncio
async def test_elegir_una_fila_envia_esa_pieza_sin_volver_a_buscar():
    crm = CrmFalso()
    a, b = pieza("A"), pieza("B")
    propuesta = await Material(crm).atender(turno("A", [a, b], fila=f"material:{b['id']}"))
    assert crm.pedidos == [(CUENTA, b["id"])] and propuesta.motivo == f"material:{b['id']}"


@pytest.mark.asyncio
async def test_una_fila_de_una_pieza_que_ya_no_esta_se_dice_sin_enviar_nada():
    crm = CrmFalso()
    propuesta = await Material(crm).atender(turno("x", [pieza("A")], fila=f"material:{uuid4()}"))
    assert propuesta.respuesta == material.NO_DISPONIBLE and crm.pedidos == []


@pytest.mark.asyncio
async def test_una_pieza_que_el_crm_ya_no_entrega_deja_seguir_el_turno_como_siempre():
    assert await Material(CrmFalso(None)).atender(turno("ficha", [pieza("A")])) is None


@pytest.mark.asyncio
async def test_si_el_crm_falla_no_se_inventa_nada_y_pasa_a_una_persona():
    error = ErrorDominio("crm_temporal", "no", 503, True)
    propuesta = await Material(CrmFalso(error=error)).atender(turno("ficha", [pieza("A")]))
    assert propuesta.derivar and propuesta.respuesta == material.NO_SALIO


@pytest.mark.asyncio
async def test_un_boton_o_una_foto_no_piden_material():
    t = turno("ficha", [pieza("A")])
    t["entradas"][0]["tipo"] = "image"
    assert await Material(CrmFalso()).atender(t) is None


# ---- cliente HTTP del enlace ----
def crm_http(manejador):
    return ClienteCRM(
        "https://crm.invalid",
        SecretStr("credencial-ficticia"),
        frozenset({CUENTA}),
        transport=httpx.MockTransport(manejador),
    )


@pytest.mark.asyncio
async def test_el_cliente_pide_el_enlace_con_la_cuenta_y_lee_la_respuesta():
    vistos = []

    def manejador(request):
        vistos.append(request)
        return httpx.Response(
            200,
            json={"enlace": ENLACE, "vence_en": "2030-01-01T00:00:00Z", "kind": "document", "nombre": "A"},
        )

    dato = await CrmMaterial(crm_http(manejador)).enlace(CUENTA, "abc")
    assert dato.enlace == ENLACE
    assert vistos[0].url.path == "/api/integraciones/conversacion/v1/material/abc/enlace"
    assert vistos[0].url.params["account_id"] == str(CUENTA)


@pytest.mark.asyncio
async def test_el_cliente_distingue_404_de_fallo_y_de_enlace_inseguro():
    assert await CrmMaterial(crm_http(lambda r: httpx.Response(404))).enlace(CUENTA, "x") is None
    with pytest.raises(ErrorDominio) as caida:
        await CrmMaterial(crm_http(lambda r: httpx.Response(503))).enlace(CUENTA, "x")
    assert caida.value.retryable
    with pytest.raises(ErrorDominio):
        await CrmMaterial(crm_http(lambda r: httpx.Response(200, json={"enlace": "http://x.pe/a"}))).enlace(
            CUENTA, "x"
        )
    with pytest.raises(ErrorDominio):  # cuenta que este cliente no atiende
        await CrmMaterial(crm_http(lambda r: httpx.Response(404))).enlace(uuid4(), "x")
