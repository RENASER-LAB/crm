"""Las 10 herramientas del agente (spec 041, R14, FR-27 a FR-38): el modelo PROPONE, el código ejecuta.

Nada se reinventa: cada herramienta delega en lo que ya existe (`puertos`): la inscripción con consentimiento
y el cobro (`HerramientasNegocio`, `MetodosDePago`), el grupo (`Grupos`), la cita (`Citas`), el pase a una
persona (`Propuesta.derivar`) y la baja (`supresion`). Aquí solo viven las PRECONDICIONES, que salen de
hechos del CRM y del código, nunca de lo que dice el modelo; la lista cerrada; la idempotencia y el filtro
de datos delicados.
"""

from dataclasses import dataclass, field
from typing import Protocol

from renaser_conversacion.dominio.agente_contexto import agendas_con_ref
from renaser_conversacion.dominio.agente_guardas import es_delicado
from renaser_conversacion.dominio.agente_salida import HERRAMIENTAS, MOTIVOS_DE_PASE, AccionPropuesta
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, ahora
from renaser_conversacion.dominio.operaciones import _dias_abiertos, _inscribible

FUERTES = frozenset({"inscribir", "ofrecer_vip", "enviar_datos_pago"})
TEMPERATURAS = ("FRIO", "TIBIO", "CALIENTE")
LARGOS = {"nombre": 60, "negocio": 120, "dolor": 200, "notas": 500}
ETAPAS = ("CITA",)


@dataclass
class Resultado:
    herramienta: str
    estado: str  # EJECUTADA | RECHAZADA | PENDIENTE
    motivo: str | None = None
    parametros: dict = field(default_factory=dict)
    resultado: dict | None = None
    propuesta: Propuesta | None = None  # lo que se le muestra (botones, enlace, horarios): lo pone el código
    derivar: bool = False
    silencio: bool = False
    baja: bool = False
    reserva_vip: str | None = None  # evento_ref que se reserva en la transacción del turno
    pase: str | None = None  # motivo del pase a humano


class Puertos(Protocol):
    """Lo que las herramientas necesitan del resto del bot. La implementación real delega en los módulos
    existentes (`infraestructura/agente_puertos.py`); las pruebas usan un doble."""

    async def oferta_de_entrada(self, turno: dict, evento: dict) -> Propuesta | None: ...
    async def grupo(self, turno: dict) -> Propuesta | None: ...
    async def cita(self, turno: dict, agenda_id: str) -> Propuesta | None: ...
    async def calificar(self, turno: dict, parametros: dict, clave: str) -> bool: ...
    async def etapa(self, turno: dict, evento: str, etapa: str, clave: str) -> tuple[bool, str | None]: ...
    def vip_ofrecido(self, turno: dict, evento_ref: str) -> bool: ...


@dataclass
class Hechos:
    """Lo que el código sabe de la persona y del número en este turno (nunca lo que diga el modelo)."""

    eventos: list[dict] = field(default_factory=list)  # {slug, nombre, id, inscribible}
    entrada: dict | None = None  # {gratis, monto, cupos, yaOfrecida} del CRM
    perfil: dict | None = None  # {asistio, tieneCita, pagoValidado, inscrita}
    agendas: list[dict] = field(default_factory=list)  # {ref, nombre, id, agente_solo_tras_evento}
    tiene_grupo: bool = False
    medio_adjunto: bool = False


def eventos_del_turno(turno: dict) -> list[dict]:
    """Los eventos que este número puede inscribir hoy: `{slug, nombre, id, inscribible}`."""
    momento, salida = ahora(), []
    for p in turno.get("publicaciones") or ():
        datos = _inscribible(p.get("contenido") or {})
        if not datos or not _dias_abiertos(datos["facts"], momento):
            continue
        salida.append(
            {
                "slug": str(datos["facts"].get("slug") or datos["evento_id"]),
                "nombre": datos["nombre"],
                "id": str(p["id"]),
                "evento_id": datos["evento_id"],
                "inscribible": True,
            }
        )
    return salida


def hechos_del_turno(turno: dict, perfil: dict | None, entrada: dict | None) -> Hechos:
    marca = turno.get("marca") or {}
    return Hechos(
        eventos=eventos_del_turno(turno),
        entrada=entrada,
        perfil=perfil,
        agendas=agendas_con_ref(turno),
        tiene_grupo=bool(turno.get("tiene_grupo") or marca.get("grupo")),
    )


def _plano(t: str) -> str:
    return " ".join(str(t or "").lower().split())


def _evento(hechos: Hechos, pedido) -> dict | None:
    pedido = _plano(pedido)
    if not pedido and len(hechos.eventos) == 1:
        return hechos.eventos[0]
    return next(
        (e for e in hechos.eventos if pedido in (_plano(e.get("slug")), _plano(e.get("nombre")))), None
    )


class Herramientas:
    def __init__(self, puertos: Puertos):
        self.puertos = puertos

    async def ejecutar(
        self, turno: dict, hechos: Hechos, acciones: list[AccionPropuesta], ofrecidas: list[str]
    ) -> list[Resultado]:
        resultados, fuerte_usada = [], False
        for accion in acciones:
            nombre = accion.herramienta
            if nombre not in HERRAMIENTAS:
                resultados.append(
                    Resultado("desconocida", "RECHAZADA", "herramienta_desconocida", {"nombre": nombre[:60]})
                )
                continue
            if nombre not in ofrecidas:
                resultados.append(Resultado(nombre, "RECHAZADA", "no_disponible"))
                continue
            if nombre in FUERTES and fuerte_usada:
                resultados.append(Resultado(nombre, "RECHAZADA", "una_accion_fuerte_por_turno"))
                continue
            clave = f"{turno['id']}:{turno['ultima_entrada_secuencia']}:{len(resultados) + 1}"
            try:
                r = await getattr(self, "_" + nombre)(turno, hechos, accion.parametros or {}, clave)
            except ErrorDominio:
                # El CRM caído deja la acción rechazada y el texto sin afirmar nada (FR-33).
                r = Resultado(nombre, "RECHAZADA", "crm_no_disponible")
            if nombre in FUERTES and r.estado != "RECHAZADA":
                fuerte_usada = True
            resultados.append(r)
        return resultados

    # ---- 1 · inscribir: pregunta con botones; el «Sí» lo atiende el flujo de siempre ----
    async def _inscribir(self, turno, hechos: Hechos, p: dict, clave: str) -> Resultado:
        evento = _evento(hechos, p.get("evento"))
        if evento is None or not evento.get("inscribible"):
            return Resultado("inscribir", "RECHAZADA", "evento_no_permitido")
        if (hechos.perfil or {}).get("inscrita"):
            return Resultado("inscribir", "RECHAZADA", "ya_inscrita")
        oferta = await self.puertos.oferta_de_entrada(turno, evento)
        if oferta is None:
            return Resultado("inscribir", "RECHAZADA", "sin_oferta")
        return Resultado("inscribir", "PENDIENTE", None, {"evento": evento["slug"]}, propuesta=oferta)

    # ---- 2 · ofrecer_vip: una vez, con cupos, solo evento de pago ----
    async def _ofrecer_vip(self, turno, hechos: Hechos, p: dict, clave: str) -> Resultado:
        evento = _evento(hechos, p.get("evento"))
        entrada = hechos.entrada or {}
        if evento is None or not evento.get("inscribible"):
            return Resultado("ofrecer_vip", "RECHAZADA", "evento_no_permitido")
        if entrada.get("gratis", True):
            return Resultado("ofrecer_vip", "RECHAZADA", "sin_entrada_de_pago")
        if entrada.get("cupos") is not None and int(entrada["cupos"]) <= 0:
            return Resultado("ofrecer_vip", "RECHAZADA", "sin_cupos")
        if entrada.get("yaOfrecida") or self.puertos.vip_ofrecido(turno, evento["slug"]):
            return Resultado("ofrecer_vip", "RECHAZADA", "ya_ofrecido")
        oferta = await self.puertos.oferta_de_entrada(turno, evento)
        if oferta is None:
            return Resultado("ofrecer_vip", "RECHAZADA", "sin_oferta")
        return Resultado(
            "ofrecer_vip",
            "EJECUTADA",
            None,
            {"evento": evento["slug"]},
            propuesta=oferta,
            reserva_vip=evento["slug"],
        )

    # ---- 3 · enviar_datos_pago: solo las entradas del evento; el monto lo pone el CRM, no el modelo ----
    async def _enviar_datos_pago(self, turno, hechos: Hechos, p: dict, clave: str) -> Resultado:
        evento = _evento(hechos, p.get("producto") or p.get("evento"))
        if evento is None or not evento.get("inscribible"):
            return Resultado("enviar_datos_pago", "RECHAZADA", "producto_no_permitido")
        if (hechos.entrada or {}).get("gratis", True):
            return Resultado("enviar_datos_pago", "RECHAZADA", "sin_entrada_de_pago")
        oferta = await self.puertos.oferta_de_entrada(turno, evento)
        if oferta is None:
            return Resultado("enviar_datos_pago", "RECHAZADA", "sin_oferta")
        return Resultado(
            "enviar_datos_pago", "PENDIENTE", None, {"producto": evento["slug"]}, propuesta=oferta
        )

    # ---- 4 · registrar_captura: SIEMPRE a una persona ----
    async def _registrar_captura(self, turno, hechos, p, clave) -> Resultado:
        return Resultado("registrar_captura", "EJECUTADA", None, {}, derivar=True, pase="pago")

    # ---- 5 · enviar_grupo: el enlace lo elige el código; el VIP exige pago validado por una persona ----
    async def _enviar_grupo(self, turno, hechos: Hechos, p: dict, clave: str) -> Resultado:
        if not hechos.tiene_grupo:
            return Resultado("enviar_grupo", "RECHAZADA", "sin_grupo")
        perfil = hechos.perfil
        if perfil is None:
            return Resultado("enviar_grupo", "RECHAZADA", "crm_no_disponible")
        pago = not (hechos.entrada or {}).get("gratis", True)
        if pago and not perfil.get("pagoValidado"):
            return Resultado("enviar_grupo", "RECHAZADA", "grupo_vip_sin_pago_validado")
        if not pago and not perfil.get("inscrita"):
            return Resultado("enviar_grupo", "RECHAZADA", "sin_inscripcion")
        propuesta = await self.puertos.grupo(turno)
        if propuesta is None:
            return Resultado("enviar_grupo", "RECHAZADA", "sin_grupo")
        return Resultado("enviar_grupo", "EJECUTADA", None, {}, propuesta=propuesta)

    # ---- 6 · calificar: nada delicado, largos y temperatura de lista cerrada ----
    async def _calificar(self, turno, hechos, p: dict, clave: str) -> Resultado:
        permitido = {"temperatura", "dolor", "negocio", "nombre", "notas"}
        if not p or set(p) - permitido:
            return Resultado("calificar", "RECHAZADA", "parametros_invalidos")
        if p.get("temperatura") is not None and p["temperatura"] not in TEMPERATURAS:
            return Resultado("calificar", "RECHAZADA", "temperatura_invalida")
        for campo, largo in LARGOS.items():
            if p.get(campo) is not None and (not isinstance(p[campo], str) or len(p[campo]) > largo):
                return Resultado("calificar", "RECHAZADA", "largo_invalido")
        if any(es_delicado(p.get(c)) for c in LARGOS):
            # No se guarda NADA del mensaje delicado, ni en el perfil ni en `agente_accion` (FR-60).
            return Resultado("calificar", "RECHAZADA", "tema_delicado", {}, derivar=True, pase="delicado")
        if not await self.puertos.calificar(turno, p, clave):
            return Resultado("calificar", "RECHAZADA", "crm_no_disponible", p)
        return Resultado("calificar", "EJECUTADA", None, p)

    # ---- 7 · cambiar_etapa: solo CITA, con una cita agendada ----
    async def _cambiar_etapa(self, turno, hechos: Hechos, p: dict, clave: str) -> Resultado:
        etapa = str(p.get("etapa") or "").upper()
        if etapa not in ETAPAS:
            return Resultado("cambiar_etapa", "RECHAZADA", "etapa_no_permitida", {"etapa": etapa[:20]})
        if not (hechos.perfil or {}).get("tieneCita"):
            return Resultado("cambiar_etapa", "RECHAZADA", "sin_cita", {"etapa": etapa})
        evento = _evento(hechos, p.get("evento"))
        if evento is None:
            return Resultado("cambiar_etapa", "RECHAZADA", "evento_no_permitido", {"etapa": etapa})
        ok, motivo = await self.puertos.etapa(turno, evento.get("evento_id") or evento["slug"], etapa, clave)
        if not ok:
            return Resultado("cambiar_etapa", "RECHAZADA", motivo or "crm_rechazo", {"etapa": etapa})
        return Resultado("cambiar_etapa", "EJECUTADA", None, {"etapa": etapa})

    # ---- 8 · pasar_a_humano: motivo de lista cerrada; el resumen no lleva nada delicado ----
    async def _pasar_a_humano(self, turno, hechos, p: dict, clave: str) -> Resultado:
        motivo = str(p.get("motivo") or "")
        if motivo not in MOTIVOS_DE_PASE:
            return Resultado("pasar_a_humano", "RECHAZADA", "motivo_invalido", {})
        resumen = str(p.get("resumen") or "")[:500]
        if es_delicado(resumen):
            resumen, motivo = "", "delicado"
        return Resultado(
            "pasar_a_humano",
            "EJECUTADA",
            None,
            {"motivo": motivo, "resumen": resumen},
            derivar=True,
            pase=motivo,
        )

    # ---- 9 · agendar_cita: la lista de horarios la da la agenda; elegir lo hace la persona ----
    async def _agendar_cita(self, turno, hechos: Hechos, p: dict, clave: str) -> Resultado:
        pedido = _plano(p.get("agenda"))
        agenda = next((a for a in hechos.agendas if pedido in (_plano(a["ref"]), _plano(a["nombre"]))), None)
        if agenda is None:
            return Resultado("agendar_cita", "RECHAZADA", "sin_agenda")
        if agenda.get("agente_solo_tras_evento", True) and not (hechos.perfil or {}).get("asistio"):
            return Resultado("agendar_cita", "RECHAZADA", "aun_no_asistio", {"agenda": agenda["ref"]})
        propuesta = await self.puertos.cita(turno, agenda["id"])
        if propuesta is None:
            return Resultado("agendar_cita", "RECHAZADA", "sin_agenda", {"agenda": agenda["ref"]})
        return Resultado("agendar_cita", "EJECUTADA", None, {"agenda": agenda["ref"]}, propuesta=propuesta)

    # ---- 10 · detener_mensajes: baja inmediata y silencio total ----
    async def _detener_mensajes(self, turno, hechos, p, clave) -> Resultado:
        return Resultado("detener_mensajes", "EJECUTADA", None, {}, silencio=True, baja=True)

    # ---- 11 · proponer_testimonio (spec 044): solo el diálogo del testimonio la usa ----
    async def _proponer_testimonio(self, turno, hechos, p, clave) -> Resultado:
        return Resultado("proponer_testimonio", "RECHAZADA", "solo_en_el_resumen_de_clase")
