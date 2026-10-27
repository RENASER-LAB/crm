import re

from renaser_conversacion.dominio.modelos import DatoCaptado, Propuesta, SalidaPostulante

RESPALDO = "No puedo confirmar esa información ahora. Dejo la consulta pendiente de atención humana."
ACUSE_DATOS = "He anotado lo que me indicas para que el equipo lo revise."
ACLARACION = "¿Puedes decirme el dato concreto sobre ti? Necesito aclararlo antes de anotarlo."
REFERENTE_AMBIGUO = re.compile(
    r"\b(?:ella|él|ellos|ellas|eso|esa|allí|ahí|aquí|hermana|hermano|amigo|amiga)\b", re.IGNORECASE
)
PATRONES = {
    "nombre": re.compile(r"^(?:me llamo|mi nombre es)[\s,:]+(.+?)[.!]?$", re.IGNORECASE),
    "ciudad": re.compile(r"^vivo en\s+(.+?)[.!]?$", re.IGNORECASE),
    "interes": re.compile(r"^me interesa\s+(.+?)[.!]?$", re.IGNORECASE),
}
# Lo que sobra alrededor de un nombre escrito a la carrera: «Ismael Contreras 78», «Ana Ruiz 🙂», «- Ana».
SOBRA_NOMBRE = re.compile(r"^[\d\W_]+|[\d\W_]+$")
VOCAL = re.compile(r"[aeiouyáéíóúü]", re.IGNORECASE)


def limpiar_nombre(texto: str) -> str:
    """El nombre sin números, emojis ni signos al principio o al final; lo de en medio no se toca."""
    return SOBRA_NOMBRE.sub("", texto.strip())


def parece_nombre(valor: str) -> bool:
    """Cada palabra tiene vocal y, si es una sola, al menos tres letras: «gg» o «xd» no son un nombre."""
    palabras = valor.split()
    return (
        bool(palabras) and all(VOCAL.search(p) for p in palabras) and (len(palabras) > 1 or len(valor) >= 3)
    )


# «…, mi nombre es Kelin Merma.» al final de una frase más larga: el nombre cierra la oración (punto,
# coma o fin del mensaje). «me llamo Ana y quiero ir» no cuenta: no se sabe dónde acaba el nombre.
NOMBRE_EN_FRASE = re.compile(
    r"(?:^|[\s,.;:!¡¿])(?:me llamo|mi nombre es)[\s,:]+([^\W\d_]+(?:[ '-][^\W\d_]+){1,4})\s*(?:[.!,;]|$)",
    re.IGNORECASE,
)


# Quien habla de otra persona: lo que diga no es un dato suyo.
DE_OTRO = re.compile(
    r"\b(?:ella|él|ellos|ellas|herman[oa]s?|amig[oa]s?|mam[aá]|pap[aá]|madre|padre|espos[oa]|hij[oa]s?|"
    r"novi[oa]|prim[oa]|t[ií][oa]|compañer[oa]|vecin[oa]|jef[ea])\b",
    re.IGNORECASE,
)
# Publicaciones que usa el código y nunca son la respuesta del modelo: el recorrido de cada campaña
# (dominio/recorridos) y el catálogo de grupos (dominio/grupos; su «respuesta» es solo un título).
SOLO_DEL_CODIGO = frozenset({"RECORRIDO", "GRUPOS"})
# Acciones cuyo texto pone el código (dominio/menu): no necesitan publicación que las respalde.
ACCIONES_FIJAS = frozenset(
    {"SALUDO", "EVENTOS", "INSCRIBIR", "PERSONA", "RECLAMO", "TERCERO", "CORTESIA", "BAJA"}
)


def _dato(dato, entradas) -> DatoCaptado | None | bool:
    """El dato con la evidencia del mensaje donde está; None si no está; False si es ambiguo."""
    valor = dato.valor.strip()
    for entrada in entradas:
        texto = (entrada.get("texto") or "").strip()
        if not texto or dato.evidencia.strip() not in texto or valor.lower() not in texto.lower():
            continue
        if DE_OTRO.search(texto):
            return None  # habla de otra persona: no es un dato suyo, se ignora sin preguntar
        if not valor or len(valor) > 80 or REFERENTE_AMBIGUO.search(valor):
            return False
        if dato.campo in ("nombre", "ciudad") and " y " in f" {valor.lower()} ":
            return False  # dos datos juntos («Rosa y vivo en Lima»): se pide aclarar
        if dato.campo in ("nombre", "ciudad") and not all(c.isalpha() or c in " '-,." for c in valor):
            return None  # con números o signos no es un nombre ni un lugar: se ignora
        return dato.model_copy(update={"valor": valor, "evidencia": entrada["texto"]})
    return None


def validar(propuesta: Propuesta, contexto: dict) -> Propuesta:
    entradas = contexto["entradas"]
    fuentes = {
        str(p["id"]): p
        for p in contexto["publicaciones"]
        if (p.get("contenido") or {}).get("type") not in SOLO_DEL_CODIGO
    }
    datos, ambiguo = [], False
    for dato in propuesta.datos:
        resultado = _dato(dato, entradas)
        if resultado is False:
            ambiguo = True
        elif resultado is not None:
            datos.append(resultado)
    if propuesta.accion in ACCIONES_FIJAS:
        # El texto lo pone el código según la acción; aquí solo viajan la acción y los datos.
        return Propuesta(
            respuesta=propuesta.accion, datos=datos, accion=propuesta.accion, motivo=propuesta.motivo
        )
    if propuesta.fuentes and all(f in fuentes for f in propuesta.fuentes):
        # Se publica el texto aprobado tal cual: el modelo elige la publicación, no la redacta.
        textos = [fuentes[f]["contenido"].get("respuesta", "") for f in dict.fromkeys(propuesta.fuentes)]
        respuesta = "\n".join(t for t in textos if t)
        if respuesta and len(respuesta) <= 4096:
            return Propuesta(respuesta=respuesta, datos=datos, fuentes=propuesta.fuentes)
    if datos:
        return Propuesta(respuesta=ACUSE_DATOS, datos=datos, accion="OTRO")
    if ambiguo:
        return Propuesta(respuesta=ACLARACION, motivo="dato_ambiguo")
    return Propuesta(respuesta=RESPALDO, derivar=True, motivo=propuesta.motivo or "sin_fuente_verificable")


def validar_postulante(salida: SalidaPostulante, contexto: dict) -> SalidaPostulante:
    """La IA de postulantes solo elige: `datos` va siempre vacío, una postulación que no está entre las
    recibidas para ese número se descarta (la elige el código) y un DUDA sin FAQ recibida es OTRO."""
    faqs = {str(f["id"]) for f in contexto.get("faqs", [])}
    refs = {p["ref"] for p in contexto.get("postulaciones", [])}
    cambios: dict = {"datos": [], "temas": list(dict.fromkeys(salida.temas))}
    if salida.postulacion is not None and salida.postulacion not in refs:
        cambios["postulacion"] = None
    if salida.accion == "DUDA":
        fuentes = list(dict.fromkeys(salida.fuentes))
        if not fuentes or not all(f in faqs for f in fuentes):
            cambios |= {"accion": "OTRO", "fuentes": [], "motivo": "duda_sin_faq_recibida"}
        else:
            cambios["fuentes"] = fuentes
    else:
        cambios["fuentes"] = []
    return salida.model_copy(update=cambios)
