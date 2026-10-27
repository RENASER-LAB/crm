"""«¿Cuánto cuesta?» (spec 021): el precio publicado del evento o «es gratis», nunca uno inventado.

Sale de las campañas que publica el CRM (acceso, precio y moneda): la de su enlace `(c:…)` si llegó por una;
si no, las del evento, siempre que todas digan lo mismo. Si dicen cosas distintas (una gratuita y otra
de pago, o dos precios) no se adivina: se deja a quien pregunte con más detalle."""

from renaser_conversacion.dominio.evento_nombrado import eventos_nombrados
from renaser_conversacion.dominio.modelos import Propuesta
from renaser_conversacion.dominio.oferta_publicada import evento_de_la_campana, precio_del_evento
from renaser_conversacion.dominio.recorridos import dato_preguntado

MODELO = "precio-v1"
CON_PRECIO = "💳 {nombre}: cuesta {precio}. ¿Te inscribo? Escríbeme «quiero inscribirme»."
GRATIS = "💳 {nombre}: es gratis, no tiene costo 🙌. ¿Te inscribo? Escríbeme «quiero inscribirme»."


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
        oferta = precio_del_evento(turno["publicaciones"], evento_id, codigo)
        if oferta is None:
            return None
        nombre = eventos[evento_id].get("nombre") or "El evento"
        plantilla = GRATIS if oferta[0] == "GRATIS" else CON_PRECIO
        return Propuesta(
            respuesta=plantilla.format(nombre=nombre, precio=oferta[1]), motivo="precio_publicado"
        )
