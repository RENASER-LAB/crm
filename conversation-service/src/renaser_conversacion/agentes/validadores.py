import re

from renaser_conversacion.dominio.modelos import Propuesta

RESPALDO = "No puedo confirmar esa información ahora. Dejo la consulta pendiente de atención humana."
ACUSE_DATOS = "He anotado lo que me indicas para que el equipo lo revise."
ACLARACION = "¿Puedes decirme el dato concreto sobre ti? Necesito aclararlo antes de anotarlo."
REFERENTE_AMBIGUO = re.compile(
    r"\b(?:ella|él|ellos|ellas|eso|esa|allí|ahí|aquí|hermana|hermano|amigo|amiga)\b", re.IGNORECASE
)
PATRONES = {
    "nombre": re.compile(r"^(?:me llamo|mi nombre es)\s+(.+?)[.!]?$", re.IGNORECASE),
    "ciudad": re.compile(r"^vivo en\s+(.+?)[.!]?$", re.IGNORECASE),
    "interes": re.compile(r"^me interesa\s+(.+?)[.!]?$", re.IGNORECASE),
}


def validar(propuesta: Propuesta, contexto: dict) -> Propuesta:
    entradas = contexto["entradas"]
    fuentes = {str(p["id"]): p for p in contexto["publicaciones"]}
    datos, ambiguo = [], False
    for dato in propuesta.datos:
        for entrada in entradas:
            match = PATRONES[dato.campo].fullmatch(entrada["texto"].strip())
            if match and (
                REFERENTE_AMBIGUO.search(dato.valor)
                or (
                    dato.campo in ("nombre", "ciudad")
                    and (
                        " y " in dato.valor.lower() or not all(c.isalpha() or c in " '-," for c in dato.valor)
                    )
                )
            ):
                ambiguo = True
                continue
            if (
                match
                and dato.evidencia == entrada["texto"]
                and dato.valor == match.group(1).strip()
                and len(dato.valor) <= 256
            ):
                datos.append(dato)
                break
    if propuesta.fuentes and all(f in fuentes for f in propuesta.fuentes):
        # Este primer incremento solo publica texto aprobado. La adaptación libre exige evaluación real.
        textos = [fuentes[f]["contenido"].get("respuesta", "") for f in dict.fromkeys(propuesta.fuentes)]
        respuesta = "\n".join(t for t in textos if t)
        if respuesta and len(respuesta) <= 4096:
            return Propuesta(respuesta=respuesta, datos=datos, fuentes=propuesta.fuentes)
    if datos:
        return Propuesta(respuesta=ACUSE_DATOS, datos=datos)
    if ambiguo:
        return Propuesta(respuesta=ACLARACION, motivo="dato_ambiguo")
    return Propuesta(respuesta=RESPALDO, derivar=True, motivo=propuesta.motivo or "sin_fuente_verificable")
