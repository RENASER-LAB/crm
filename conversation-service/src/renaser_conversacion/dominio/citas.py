"""Pedir y reagendar una cita por chat (spec 040, C7, FR-24 y FR-25).

El CRM es el dueño de la agenda; el bot solo conversa. Con una frase de una agenda activa de la marca
del número (las pone el equipo en `facts.agendas`) muestra los próximos horarios libres como lista
(hasta 9 y «Ver más fechas»), la persona elige y el bot pide agendar. Un horario que ya no está libre
muestra la lista actualizada; sin horarios lo dice y pasa a una persona. El botón «Reagendar» de los
avisos (`CITA_REAGENDAR:<cita>`) muestra los horarios libres de la agenda de esa cita y la elección
reagenda.

Los ids de las filas llevan el estado, así que el bot no guarda nada: `cita:<agenda>:<inicio epoch>`,
`citamas:<agenda>:<epoch>`, `citar:<cita>:<epoch>`, `citarmas:<cita>:<epoch>` y `citaag:<agenda>` (si
dos agendas piden lo mismo). Sin `facts.agendas` el bot no ofrece nada nuevo y devuelve None sin
consultar. Los avisos (confirmación, recordatorios, preparación) los programa y entrega el CRM por la
cola de envíos (origen AGENDA).
"""

import re
from datetime import UTC, datetime
from uuid import UUID

from renaser_conversacion.dominio.contratos import ContenidoInteractivo, SujetoCanal
from renaser_conversacion.dominio.material import _contiene, _palabras
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta
from renaser_conversacion.dominio.operaciones import PropuestaInteractiva, opcion_elegida

MODELO = "citas-v1"
BOTON_REAGENDAR = "CITA_REAGENDAR:"
MAX_HORARIOS = 9
DIAS = ("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
ELEGIR = "Estos son los próximos horarios libres. Elige el que prefieras:"
OCUPADO = "Ese horario ya no está libre. Estos siguen disponibles:"
SIN_HORARIOS = "Por ahora no hay horarios libres. Una persona del equipo te ayuda a agendar."
NO_DISPONIBLE = "Esa agenda ya no está disponible. Una persona del equipo te ayuda."
PAGO_PRIMERO = "Para agendar esta cita primero hay que realizar el pago. Una persona del equipo te ayuda."
NO_SE_PUDO = "No pude agendar tu cita ahora. Una persona del equipo te ayuda."
AGENDA_A_ELEGIR = "¿Qué cita quieres agendar?"
BOTON_LISTA = "Ver horarios"
VER_MAS = "Ver más fechas"
_FILA = re.compile(r"^(cita|citamas|citar|citarmas|citaag):([0-9a-fA-F-]{36})(?::(\d{9,11}))?$")


def cobro_de(turno: dict, agenda_id: str) -> str:
    """Cómo se cobra la cita de esa agenda según el CRM (`SIN_COBRO` si no lo dice)."""
    for a in (turno.get("marca") or {}).get("agendas") or []:
        if isinstance(a, dict) and str(a.get("id")) == str(agenda_id):
            return str(a.get("cobro") or "SIN_COBRO")
    return "SIN_COBRO"


def pago_primero(agenda_id: str) -> Propuesta:
    return Propuesta(respuesta=PAGO_PRIMERO, derivar=True, motivo=f"cita:pago_antes:{agenda_id}")


def etiqueta(momento: datetime) -> str:
    """«mié 26/11 15:00»: cabe en el título de una fila (24)."""
    return f"{DIAS[momento.weekday()]} {momento:%d/%m %H:%M}"


def fecha_en_texto(momento: datetime) -> str:
    return f"{DIAS[momento.weekday()]} {momento:%d/%m} a las {momento:%H:%M}"


def reserva_con_pago(momento: datetime) -> str:
    """La cita con cobro «después»: queda reservada y una persona coordina el pago (el bot no cobra)."""
    return (
        f"Tu cita quedó reservada para el {fecha_en_texto(momento)}. "
        "Una persona del equipo te escribirá para coordinar el pago."
    )


def confirmacion(momento: datetime) -> str:
    return (
        f"Listo, quedó agendada tu cita para el {fecha_en_texto(momento)}. "
        "En un momento te enviamos la confirmación con los detalles."
    )


def agendas_de(turno: dict) -> list[dict]:
    """Las agendas activas de la marca que atiende este número; vacío si la marca no publicó ninguna."""
    agendas = (turno.get("marca") or {}).get("agendas")
    if not isinstance(agendas, list):
        return []
    propias = []
    for a in agendas:
        if not isinstance(a, dict) or not a.get("id") or a.get("activa") is False:
            continue
        # Una agenda atada a otro número de la marca no se ofrece por este.
        if a.get("cuenta_id") and str(a["cuenta_id"]) != str(turno["cuenta_id"]):
            continue
        if any(isinstance(f, str) and _palabras(f) for f in a.get("frases") or []):
            propias.append(a)
    return propias


def agendas_que_piden(texto: str | None, agendas: list[dict]) -> list[dict]:
    """Las agendas cuya frase está en el texto, por palabra completa; quedan las de la frase más larga."""
    mensaje = _palabras(texto)
    if not mensaje:
        return []
    mejores: dict[str, int] = {}
    for agenda in agendas:
        largo = max(
            (
                len(_palabras(f))
                for f in agenda["frases"]
                if isinstance(f, str) and _contiene(mensaje, _palabras(f))
            ),
            default=0,
        )
        if largo:
            mejores[str(agenda["id"])] = largo
    if not mejores:
        return []
    tope = max(mejores.values())
    return [a for a in agendas if mejores.get(str(a["id"])) == tope]


def _entrada(turno: dict) -> dict | None:
    entradas = turno.get("entradas") or []
    return entradas[-1] if entradas else None


def _elegida(entrada: dict) -> str:
    contenido = entrada.get("contenido") or {}
    return opcion_elegida(contenido) or str((contenido.get("button") or {}).get("payload") or "")


def _epoch(momento: datetime) -> int:
    return int(momento.timestamp())


def _desde_epoch(valor: str) -> datetime:
    return datetime.fromtimestamp(int(valor), UTC)


def _sujeto(turno: dict, entrada: dict) -> SujetoCanal:
    return SujetoCanal(
        account_id=turno["cuenta_id"],
        conversation_id=turno["id"],
        interlocutor=turno["interlocutor"],
        message_id=entrada["id"],
        provider_message_id=entrada["provider_message_id"],
        occurred_at=entrada["occurred_at"],
        evidence_hash=entrada["payload_hash"],
    )


def lista_de_horarios(horarios, prefijo: str, destino: str, cuerpo: str) -> Propuesta:
    """Hasta 9 horarios y, si hay más, «Ver más fechas» (que sigue después del último mostrado)."""
    filas = [
        {"id": f"{prefijo}:{destino}:{_epoch(h.inicio_utc)}", "title": etiqueta(h.inicio_local)}
        for h in horarios.items[:MAX_HORARIOS]
    ]
    if horarios.siguiente is not None:
        filas.append(
            {"id": f"{prefijo}mas:{destino}:{_epoch(horarios.items[-1].inicio_utc)}", "title": VER_MAS}
        )
    contenido = ContenidoInteractivo(type="interactive", body=cuerpo, button_text=BOTON_LISTA, rows=filas)
    return PropuestaInteractiva(respuesta=cuerpo, contenido=contenido, motivo=f"cita:horarios:{destino}")


def sin_horarios() -> Propuesta:
    return Propuesta(respuesta=SIN_HORARIOS, derivar=True, motivo="cita:sin_horarios")


def no_se_pudo(motivo: str) -> Propuesta:
    return Propuesta(respuesta=NO_SE_PUDO, derivar=True, motivo=motivo)


class Citas:
    MODELO = MODELO

    def __init__(self, crm_agenda=None):
        self.crm = crm_agenda

    async def atender(self, turno: dict) -> Propuesta | None:
        if self.crm is None:
            return None
        entrada = _entrada(turno)
        if entrada is None:
            return None
        elegida = _elegida(entrada)
        if elegida.startswith(BOTON_REAGENDAR):
            return await self._mostrar(
                turno, "citar", elegida[len(BOTON_REAGENDAR) :], None, ELEGIR, pedida=True
            )
        fila = _FILA.match(elegida)
        if fila:
            return await self._fila(turno, entrada, *fila.groups())
        agendas = agendas_de(turno)
        if not agendas or entrada.get("tipo") != "text":
            return None
        piden = agendas_que_piden(entrada.get("texto"), agendas)
        if len(piden) == 1:
            return await self._mostrar(turno, "cita", str(piden[0]["id"]), None, ELEGIR)
        if len(piden) > 1:
            return self._elegir_agenda(piden)
        return None

    @staticmethod
    def _elegir_agenda(agendas: list[dict]) -> Propuesta:
        filas = [
            {"id": f"citaag:{a['id']}", "title": " ".join(str(a.get("nombre") or "Cita").split())[:24]}
            for a in agendas[:10]
        ]
        contenido = ContenidoInteractivo(
            type="interactive", body=AGENDA_A_ELEGIR, button_text=BOTON_LISTA, rows=filas
        )
        return PropuestaInteractiva(respuesta=AGENDA_A_ELEGIR, contenido=contenido, motivo="cita:agendas")

    async def _fila(self, turno, entrada, tipo, destino, epoch) -> Propuesta | None:
        if tipo == "citaag":
            return await self._mostrar(turno, "cita", destino, None, ELEGIR, pedida=True)
        if tipo in ("citamas", "citarmas"):
            prefijo = "cita" if tipo == "citamas" else "citar"
            return await self._mostrar(turno, prefijo, destino, _desde_epoch(epoch), ELEGIR, pedida=True)
        return await self._escribir(turno, entrada, tipo, destino, _desde_epoch(epoch))

    async def _mostrar(self, turno, prefijo, destino, despues, cuerpo, pedida=False) -> Propuesta | None:
        """La lista de horarios libres. `pedida`: la persona tocó algo; si el CRM ya no ofrece la agenda se lo
        dice. Si solo escribió una frase y la agenda ya no está, el turno sigue como siempre."""
        if prefijo == "cita" and cobro_de(turno, destino) == "PAGO_ANTES":
            return pago_primero(destino)
        consulta = self.crm.horarios_de_cita if prefijo == "citar" else self.crm.horarios
        try:
            UUID(destino)
            horarios = await consulta(turno["cuenta_id"], destino, MAX_HORARIOS, despues)
        except (ErrorDominio, ValueError):
            return no_se_pudo(f"cita:sin_respuesta:{destino}")
        if horarios is None:
            return (
                Propuesta(respuesta=NO_DISPONIBLE, derivar=True, motivo=f"cita:no_disponible:{destino}")
                if pedida
                else None
            )
        if not horarios.items:
            return sin_horarios()
        return lista_de_horarios(horarios, prefijo, destino, cuerpo)

    async def _escribir(self, turno, entrada, tipo, destino, inicio: datetime) -> Propuesta:
        clave = f"cita:{entrada['id']}"
        if tipo == "cita" and cobro_de(turno, destino) == "PAGO_ANTES":
            return pago_primero(destino)
        try:
            sujeto = _sujeto(turno, entrada)
            if tipo == "cita":
                resultado = await self.crm.agendar(sujeto, destino, inicio, clave)
            else:
                resultado = await self.crm.reagendar(sujeto, destino, inicio, clave)
        except (ErrorDominio, ValueError):
            return no_se_pudo(f"cita:sin_respuesta:{destino}")
        if resultado.cita is not None and tipo == "cita" and cobro_de(turno, destino) == "PAGO_DESPUES":
            return Propuesta(
                respuesta=reserva_con_pago(resultado.cita.inicio_local),
                derivar=True,
                motivo=f"cita:agendada_con_pago:{resultado.cita.id}",
            )
        if resultado.cita is not None:
            return Propuesta(
                respuesta=confirmacion(resultado.cita.inicio_local),
                motivo=f"cita:agendada:{resultado.cita.id}",
            )
        if resultado.motivo == "ya_tiene_cita" and resultado.existente is not None:
            return self._ofrecer_reagendar(resultado.existente)
        if resultado.motivo in ("horario_ocupado", "horario_invalido"):
            actualizada = await self._mostrar(
                turno, "cita" if tipo == "cita" else "citar", destino, None, OCUPADO, pedida=True
            )
            return actualizada or sin_horarios()
        return Propuesta(respuesta=NO_DISPONIBLE, derivar=True, motivo=f"cita:no_disponible:{destino}")

    @staticmethod
    def _ofrecer_reagendar(existente) -> Propuesta:
        fecha = fecha_en_texto(existente.inicio_local)
        cuerpo = f"Ya tienes una cita agendada para el {fecha}. ¿Quieres cambiarla?"
        contenido = ContenidoInteractivo(
            type="interactive",
            body=cuerpo,
            buttons=[{"id": BOTON_REAGENDAR + existente.id, "title": "Reagendar"}],
        )
        return PropuestaInteractiva(
            respuesta=cuerpo, contenido=contenido, motivo=f"cita:ya_tiene:{existente.id}"
        )
