"""«¿Cuánto cuesta?» (spec 021): el precio publicado del evento o «es gratis», nunca uno inventado.

Sale de las campañas que publica el CRM (acceso, precio y moneda): la de su enlace `(c:…)` si llegó por una;
si no, las del evento, siempre que todas digan lo mismo. Si dicen cosas distintas (una gratuita y otra
de pago, o dos precios) no se adivina: se deja a quien pregunte con más detalle."""

import re
from datetime import time

from renaser_conversacion.dominio.dia_nombrado import sin_tildes
from renaser_conversacion.dominio.evento_nombrado import eventos_nombrados
from renaser_conversacion.dominio.modelos import Propuesta, ahora
from renaser_conversacion.dominio.oferta_publicada import evento_de_la_campana, precio_del_evento
from renaser_conversacion.dominio.operaciones import _dias_abiertos
from renaser_conversacion.dominio.recorridos import _fecha, _fechas_texto, dato_preguntado

MODELO = "precio-v1"
CON_PRECIO = "💳 {nombre}: cuesta {precio}."
GRATIS = "💳 {nombre}: es gratis, no tiene costo 🙌."
INVITA = "¿Te inscribo? Escríbeme «quiero inscribirme»."
# Lo que además del precio puede preguntar en el mismo mensaje; sale de los datos que publica el CRM.
OTROS_DATOS = (
    ("hora", re.compile(r"\b(?:a que hora|hora|horario)\b")),
    ("fecha", re.compile(r"\b(?:cuando|fecha|fechas|que dia|que dias)\b")),
    ("lugar", re.compile(r"\b(?:donde|lugar|direccion|ubicacion|sede)\b")),
)


def otros_datos(texto: str) -> list[str]:
    """Hora, fecha o lugar que la persona pregunta además del precio («¿cuánto cuesta y a qué hora es?»)."""
    limpio = sin_tildes(texto)
    return [
        campo
        for campo, patron in OTROS_DATOS
        if patron.search(limpio) and not (campo == "lugar" and "pag" in limpio)
    ]


def _hora_legible(hora: str) -> str:
    """«09:00» o «18:30:00» se dice «9:00 a. m.» y «6:30 p. m.»."""
    h, m = (int(x) for x in hora.split(":")[:2])
    t = time(h, m)
    return f"{t.hour % 12 or 12}:{t.minute:02d} {'a. m.' if t.hour < 12 else 'p. m.'}"


def dato_del_evento(campo: str, facts: dict) -> str | None:
    """La línea con la hora, las fechas o el lugar del evento según lo publicado; None si falta el dato."""
    abiertos = {d["id"] for d in _dias_abiertos(facts, ahora())}
    dias = [d for d in facts.get("dias") or [] if isinstance(d, dict) and str(d.get("dia_id")) in abiertos]
    if not dias:
        return None
    if campo == "hora":
        horas = {str(d.get("inicio") or "")[:5] for d in dias}
        if "" in horas:
            return None
        if len(horas) == 1:
            return f"🕘 Hora: empieza a las {_hora_legible(horas.pop())}"
        return f"🕘 Hora: el primer día empieza a las {_hora_legible(str(dias[0]['inicio']))}"
    if campo == "fecha":
        fechas = sorted({f for d in dias if (f := _fecha(d.get("fecha")))})
        return f"📅 Fecha: {_fechas_texto(fechas)}" if fechas else None
    lugar = facts.get("lugar") or (dias[0].get("lugar") or {})
    partes = [p for p in (lugar.get("sede"), lugar.get("direccion")) if p]
    return f"📍 Lugar: {', '.join(dict.fromkeys(partes))}" if partes else None


class Precios:
    """Contesta «¿cuánto cuesta?» con el dato publicado por el CRM, sin pasar por el modelo."""

    def __init__(self, almacen):
        self.almacen = almacen

    def _codigo_de_su_enlace(self, turno) -> str | None:
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                "SELECT codigo FROM atribucion_campana WHERE conversacion_id=%s "
                "ORDER BY created_at DESC LIMIT 1",
                (turno["id"],),
            ).fetchone()
        return fila["codigo"] if fila else None

    def atender(self, turno: dict) -> Propuesta | None:
        entrada = turno["entradas"][-1]
        texto = entrada.get("texto") or ""
        if entrada.get("tipo") != "text" or dato_preguntado(texto) != "precio":
            return None
        eventos = {
            str(facts["evento_id"]): facts
            for p in turno["publicaciones"]
            if (p.get("contenido") or {}).get("type") == "EVENTO"
            and (facts := (p["contenido"].get("facts") or {})).get("evento_id")
        }
        codigo = self._codigo_de_su_enlace(turno)
        # El evento que nombra; si no, el de su enlace; si no, el único publicado. Con varios, no adivina.
        nombrados = eventos_nombrados(turno["publicaciones"], texto) & set(eventos)
        de_su_enlace = {evento_de_la_campana(turno["publicaciones"], codigo)} & set(eventos)
        elegidos = nombrados or de_su_enlace or (set(eventos) if len(eventos) == 1 else set())
        if len(elegidos) != 1:
            return None
        evento_id = next(iter(elegidos))
        oferta = precio_del_evento(turno["publicaciones"], evento_id, codigo, eventos[evento_id])
        if oferta is None:
            return None
        nombre = eventos[evento_id].get("nombre") or "El evento"
        plantilla = GRATIS if oferta[0] == "GRATIS" else CON_PRECIO
        lineas = [plantilla.format(nombre=nombre, precio=oferta[1])]
        # Si además pregunta la hora, la fecha o el lugar, se responde con lo publicado; si falta algún dato,
        # no se responde a medias: sigue el turno de siempre (con la IA) para que nada quede sin contestar.
        for campo in otros_datos(texto):
            linea = dato_del_evento(campo, eventos[evento_id])
            if linea is None:
                return None
            lineas.append(linea)
        return Propuesta(respuesta="\n".join([*lineas, INVITA]), motivo="precio_publicado")
