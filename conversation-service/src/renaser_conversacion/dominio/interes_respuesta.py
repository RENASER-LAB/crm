"""Qué contesta el bot cuando la persona toca un ofrecimiento de la landing (spec 026).

- «Ahora no»: la respuesta corta.
- «Sí» con varios eventos: la lista con el día y el precio (o «Gratis») de cada uno.
- «Sí» con un solo evento, o una fila de la lista: empieza la inscripción como si la persona hubiera escrito
  `(c:<código>)`. La atribución ya la hizo el ingreso (`interes_ingreso.py`); aquí el toque se lee como
  ese texto y el turno sigue por el camino de siempre —recorrido de la campaña, captación, inscripción— con el
  saludo por nombre por delante.
- Texto libre después de un ofrecimiento: la IA recibe los eventos ofrecidos como contexto.
"""

from renaser_conversacion.dominio import interes, interes_textos
from renaser_conversacion.dominio.interes_ingreso import elegida
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.operaciones import PropuestaInteractiva
from renaser_conversacion.infraestructura import ofertas_interes

MODELO = "interes-v1"
# Lo que se lee como si la persona lo hubiera escrito al tocar «Sí» (junto al código de la campaña).
TEXTO_SI = "Hola, quiero inscribirme"


class RespuestaInteres:
    MODELO = MODELO

    def __init__(self, almacen):
        self.almacen = almacen

    def atender(self, turno: dict) -> Propuesta | None:
        """La respuesta fija (no / lista), o None: el turno sigue, con el toque convertido en el texto con el
        código de la campaña, o sin nada que ver con esto."""
        if not turno["entradas"]:
            return None
        ultima = turno["entradas"][-1]
        leida = interes.leer(interes.payload_de(ultima["tipo"], ultima.get("contenido")))
        if leida is None:
            return None
        accion, oferta_id, posicion = leida
        with self.almacen.conexion() as conn:
            oferta = ofertas_interes.de_la_persona(conn, oferta_id, turno["cuenta_id"], turno["interlocutor"])
        r = elegida(oferta, accion, posicion) if oferta else None
        if r is None:
            return None
        nombre = interes.primer_nombre(oferta["nombre"])
        if r.respuesta == "NO":
            return Propuesta(respuesta=interes_textos.respuesta_no(nombre), motivo="interes_no")
        if r.evento is None:
            contenido = interes_textos.lista(oferta["id"], oferta["eventos"], nombre)
            return PropuestaInteractiva(respuesta=contenido.body, contenido=contenido, motivo="interes_lista")
        self._como_codigo(turno, ultima, r.evento["campana_codigo"], nombre)
        return None

    @staticmethod
    def _como_codigo(turno: dict, entrada: dict, codigo: str, nombre: str) -> None:
        entrada["tipo"], entrada["texto"] = "text", TEXTO_SI
        entrada["contenido"] = {"text": {"body": TEXTO_SI}}
        if codigo not in turno.setdefault("codigos", []):
            turno["codigos"].append(codigo)
        turno["saludo_interes"] = interes_textos.saludo(nombre)

    @staticmethod
    def con_saludo(turno: dict, propuesta: Propuesta) -> Propuesta:
        """«¡Genial, Ana!» por delante de lo que sigue (recorrido, captación…), salvo si pasa a una
        persona."""
        saludo = turno.pop("saludo_interes", None)
        if not saludo or propuesta.derivar:
            return propuesta
        contenido = getattr(propuesta, "contenido", None)
        respuesta, cuerpo = interes_textos.con_saludo(
            propuesta.respuesta, contenido.body if contenido else None, saludo
        )
        cambios: dict = {"respuesta": respuesta}
        if contenido is not None and cuerpo is not None:
            cambios["contenido"] = contenido.model_copy(update={"body": cuerpo})
        return propuesta.model_copy(update=cambios)

    def ofrecidos(self, turno: dict) -> list[dict]:
        """Los eventos que se le ofrecieron hace poco por este número: contexto para el texto libre."""
        with self.almacen.conexion() as conn:
            oferta = ofertas_interes.reciente_de_la_conversacion(conn, turno["id"])
        return [
            {"evento": e["nombre"], "dia": e.get("dia"), "precio": interes_textos.precio_o_gratis(e)}
            for e in (oferta["eventos"] if oferta else [])
        ]
