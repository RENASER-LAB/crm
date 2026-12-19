"""El agente con IA (spec 041, R10 a R17): un paso más del turno, apagado por defecto en cada número.

`Agente.atender(turno)` devuelve `None` si no aplica (y el turno sigue EXACTAMENTE como hoy) o una
`PropuestaAgente`: las burbujas del modelo ya partidas, lo que el código ejecutó con sus herramientas
y, si algo falla, el menú de botones con pase a una persona (R17). El modelo solo propone: contexto,
guardas y herramientas son código. Reutiliza `menu.no_lo_se` para el respaldo, `Propuesta.derivar`
para el pase y los módulos de negocio de siempre a través de las herramientas.
"""

import asyncio
import logging
import random
import re
import time
from typing import Any

from renaser_conversacion.dominio import menu
from renaser_conversacion.dominio.agente_burbujas import partir
from renaser_conversacion.dominio.agente_contexto import armar, evento_del_turno
from renaser_conversacion.dominio.agente_guardas import es_delicado, evaluar
from renaser_conversacion.dominio.agente_herramientas import Hechos, Herramientas, Resultado, hechos_del_turno
from renaser_conversacion.dominio.agente_salida import HERRAMIENTAS, RespuestaModelo
from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.dominio.modelos import Propuesta, ahora

logger = logging.getLogger("renaser.agente")

MODELO = "agente-ia-v1"
PROPOSITOS = ("VENTAS", "EVENTOS", "SEGUIMIENTO", "SOPORTE")
MAX_DESCARTES = 3
MAX_BURBUJAS = 5
ES_ASISTENTE = "Soy el asistente virtual del equipo de {marca}; si prefieres, te paso con una persona."
SIN_DATO = "Eso lo confirma una persona del equipo; ya le aviso para que te escriba."
PASE_HUMANO = "Te paso con una persona del equipo para que te ayude con eso."
_PIDE_PAGO = re.compile(
    r"(?i)\b(pagu[eé]|pago|yape|transferenc\w+|comprobante|voucher|captura|dep[oó]sit\w+)\b"
)
# Qué texto de código lleva cada guarda: lo que no está en el contexto, `sin_dato`; el resto, el pase.
GUARDAS_SIN_DATO = ("sin_fuente", "fuente_desconocida", "cifra_fuera_del_contexto")
PASE_DE_GUARDA = {
    "sin_fuente": "sin_dato",
    "fuente_desconocida": "sin_dato",
    "cifra_fuera_del_contexto": "sin_dato",
    "precio_programa": "precio_programa",
    "tema_delicado": "delicado",
    "pago_validado": "pago",
}


class PropuestaAgente(Propuesta):
    """La respuesta del agente: varias burbujas (`Cola.completar` las escribe con su hora de salida), la
    pregunta o el enlace que armó el código (`contenido_final`) y lo que se registra al confirmar el turno."""

    burbujas: list[str] = []
    contenido_final: ContenidoInteractivo | None = None
    reservas_vip: list[str] = []
    baja: bool = False
    silencio: bool = False
    acciones: list[Any] = []
    medicion: dict = {}
    contexto_version: str | None = None


def _textos(config: dict, marca: dict | None) -> dict:
    nombre = (marca or {}).get("nombre") or "la marca"
    base = {"es_asistente": ES_ASISTENTE, "sin_dato": SIN_DATO, "pase_humano": PASE_HUMANO, "respaldo": ""}
    propios = config.get("textos") or {}
    return {k: str(propios.get(k) or v).replace("{marca}", nombre) for k, v in base.items()}


def _pase(texto: str, motivo: str, medicion: dict, **extra) -> PropuestaAgente:
    return PropuestaAgente(
        respuesta=texto,
        burbujas=[texto],
        derivar=True,
        motivo=f"agente_pase:{motivo}",
        medicion=medicion,
        **extra,
    )


class Agente:
    MODELO = MODELO

    def __init__(self, settings, modelo, registro, crm_agente, puertos, azar: random.Random | None = None):
        self.settings, self.modelo, self.registro = settings, modelo, registro
        self.crm, self.puertos = crm_agente, puertos
        self.herramientas = Herramientas(puertos)
        self.azar = azar or random.Random()

    # ---- ¿aplica? (FR-01, FR-03, FR-06) ----
    def aplica(self, turno: dict) -> bool:
        marca = turno.get("marca") or {}
        config = marca.get("agente") or {}
        return bool(
            self.modelo is not None
            and self.settings.agente_modo != "apagado"
            and turno.get("cuenta_agente_ia")
            and turno.get("proveedor", "whatsapp") == "whatsapp"
            and turno.get("cuenta_proposito") in PROPOSITOS
            and not turno.get("postulante")
            and str(config.get("instrucciones") or "").strip()
        )

    @staticmethod
    def _con_medio_sin_texto(turno: dict) -> bool:
        """Una imagen, un PDF o un video NUNCA llegan al modelo (herramienta 4): los atiende el código."""
        return any(
            (e.get("medio") or {}).get("tipo") in ("image", "imagen", "document", "documento", "video")
            or e.get("tipo") in ("image", "document", "video")
            for e in turno["entradas"]
        )

    # ---- respaldo (R17) ----
    def respaldo(self, motivo: str, turno: dict, config: dict, medicion: dict) -> PropuestaAgente:
        """En una venta en curso se pasa al equipo sin volver a ofrecer el menú inicial."""
        textos = _textos(config, turno.get("marca"))
        medicion = medicion | {"resultado": "RESPALDO", "motivo": motivo}
        if turno.get("cuenta_proposito") == "EVENTOS" and any(
            m["direccion"] == "SALIENTE" for m in turno.get("historial", [])
        ):
            texto = textos["pase_humano"]
            return PropuestaAgente(
                respuesta=texto,
                burbujas=[texto],
                derivar=True,
                motivo=f"agente_respaldo:{motivo}",
                medicion=medicion,
            )
        base = menu.no_lo_se(f"agente_respaldo:{motivo}")
        contenido = base.contenido
        if textos["respaldo"]:
            cuerpo = (textos["respaldo"] + "\n\n" + menu.MARCA)[:1024]
            contenido = contenido.model_copy(update={"body": cuerpo})
        return PropuestaAgente(
            respuesta=contenido.body,
            burbujas=[],
            contenido_final=contenido,
            derivar=True,
            motivo=f"agente_respaldo:{motivo}",
            medicion=medicion,
        )

    def por_ausencia(self, turno: dict) -> PropuestaAgente | None:
        """El worker general tomó un turno del agente que su trabajador no atendió a tiempo (FR-51): menú
        o pase directo si la venta ya empezó. `None` si el agente no aplicaba a este turno."""
        if not self.aplica(turno) or self._con_medio_sin_texto(turno):
            return None
        config = dict(turno["marca"]["agente"])
        p = self.respaldo("trabajador_ausente", turno, config, {})
        p.contexto_version = f"agente-v{config.get('version', 0)}"
        return p

    async def atender(self, turno: dict) -> PropuestaAgente | None:
        if not self.aplica(turno) or self._con_medio_sin_texto(turno):
            return None
        textos_lead = [
            e["texto"] for e in turno["entradas"] if e.get("direccion") == "ENTRANTE" and e.get("texto")
        ]
        if not any(t.strip() for t in textos_lead):
            return None
        inicio = time.monotonic()
        config = dict(turno["marca"]["agente"])
        config["complemento"] = (turno.get("cuenta_agente_instrucciones") or "").strip()
        textos = _textos(config, turno["marca"])
        medicion: dict = {"resultado": "MODELO"}
        try:
            propuesta = await self._atender(turno, config, textos, textos_lead, medicion)
        except Exception:  # un fallo inesperado nunca deja a la persona sin respuesta
            logger.exception("agente: fallo inesperado; respaldo")
            propuesta = self.respaldo("error", turno, config, medicion)
        propuesta.medicion = {**propuesta.medicion, "ms_total": int((time.monotonic() - inicio) * 1000)}
        propuesta.contexto_version = f"agente-v{(turno['marca']['agente'] or {}).get('version', 0)}"
        return propuesta

    async def _atender(self, turno, config, textos, textos_lead, medicion) -> PropuestaAgente:
        # Tope diario (FR-50) y descartes seguidos (FR-20): ni modelo ni gasto.
        tope = int(turno.get("cuenta_agente_tope_dia") or 20)
        if await asyncio.to_thread(self.registro.respuestas_de_hoy, turno) >= tope:
            return _pase(
                textos["pase_humano"],
                "tope_diario",
                medicion | {"resultado": "RESPALDO", "motivo": "tope_diario"},
            )
        if await asyncio.to_thread(self.registro.descartes_seguidos, turno) >= MAX_DESCARTES:
            return self.respaldo("descartes_seguidos", turno, config, medicion)
        # Un tema delicado ni siquiera sale hacia el modelo (FR-60, FR-65).
        if any(es_delicado(t) for t in textos_lead):
            return _pase(textos["pase_humano"], "delicado", medicion | {"motivo": "guarda:tema_delicado"})
        perfil, entrada = await asyncio.gather(self.crm.perfil(turno), self._entrada(turno))
        filas = await asyncio.to_thread(
            self.registro.mensajes_de_persona, turno, self._cuentas_de_la_marca(turno)
        )
        hechos = hechos_del_turno(turno, perfil, entrada)
        ofrecidas = self._herramientas_ofrecidas(hechos, textos_lead)
        armado = armar(
            turno,
            config=config,
            perfil=perfil,
            filas_historial=filas,
            entrada=entrada,
            herramientas=ofrecidas,
            ahora=ahora(),
            timeout_s=self.settings.agente_timeout_s,
            codigo=(turno.get("codigos") or [None])[-1],
        )
        # La llamada: tope de `agente_timeout_s` desde que el bot la pide (incluye la cola del servicio).
        t0 = time.monotonic()
        try:
            respuesta = await asyncio.wait_for(
                self.modelo.responder(
                    armado.peticion.model_dump(mode="json"), self.settings.agente_timeout_s
                ),
                self.settings.agente_timeout_s,
            )
        except TimeoutError:
            respuesta = RespuestaModelo(disponible=False, motivo="timeout")
        medicion |= {
            "proveedor": respuesta.proveedor,
            "ms_modelo": int((time.monotonic() - t0) * 1000),
            "ms_espera_cola": respuesta.ms_cola,
            "tokens_entrada": respuesta.tokens_entrada,
            "tokens_salida": respuesta.tokens_salida,
        }
        if not respuesta.disponible or respuesta.salida is None:
            # Cualquier motivo (también `guarda:<cual>`, que el servicio ya frenó): menú de botones y pase.
            return self.respaldo(respuesta.motivo or "error", turno, config, medicion)
        salida = respuesta.salida
        veredicto = evaluar(salida, armado.guardas)
        if veredicto.reemplazo == "es_asistente":
            return PropuestaAgente(
                respuesta=textos["es_asistente"],
                burbujas=[textos["es_asistente"]],
                motivo="agente_es_asistente",
                medicion=medicion | {"motivo": "guarda:niega_ser_asistente"},
            )
        if veredicto.motivo:
            return self._por_guarda(
                veredicto.motivo, textos, medicion | {"motivo": f"guarda:{veredicto.motivo}"}
            )
        burbujas = [textos["sin_dato"]] if salida.sin_dato else list(salida.burbujas)
        if armado.pregunta_si_es_bot and not burbujas[0].startswith(textos["es_asistente"][:30]):
            burbujas.insert(0, textos["es_asistente"])  # FR-43: lo dice el código, antes de lo demás
        resultados = await self.herramientas.ejecutar(turno, hechos, salida.acciones, ofrecidas)
        return self._componer(turno, burbujas, salida, resultados, textos, medicion)

    async def _entrada(self, turno: dict) -> dict | None:
        evento = evento_del_turno(turno, (turno.get("codigos") or [None])[-1])
        return (
            await self.crm.entrada(turno, str(evento.get("slug"))) if evento and evento.get("slug") else None
        )

    @staticmethod
    def _cuentas_de_la_marca(turno: dict) -> list:
        return list((turno.get("marca") or {}).get("cuentas") or [])

    @staticmethod
    def _herramientas_ofrecidas(hechos: Hechos, textos_lead: list[str]) -> list[str]:
        """Solo las que el código dejaría ejecutar hoy (el modelo no ve las demás)."""
        hay_evento = any(e.get("inscribible") for e in hechos.eventos)
        de_pago = hay_evento and (hechos.entrada or {}).get("gratis") is False
        permitidas = {"calificar", "pasar_a_humano", "detener_mensajes"}
        if hay_evento:
            permitidas.add("inscribir")
        if de_pago:
            permitidas |= {"ofrecer_vip", "enviar_datos_pago"}
        if hechos.tiene_grupo:
            permitidas.add("enviar_grupo")
        if hechos.agendas:
            permitidas.add("agendar_cita")
        if (hechos.perfil or {}).get("tieneCita"):
            permitidas.add("cambiar_etapa")
        if any(_PIDE_PAGO.search(t) for t in textos_lead):
            permitidas.add("registrar_captura")
        return [h for h in HERRAMIENTAS if h in permitidas]

    @staticmethod
    def _por_guarda(motivo: str, textos: dict, medicion: dict) -> PropuestaAgente:
        texto = textos["sin_dato"] if motivo in GUARDAS_SIN_DATO else textos["pase_humano"]
        return _pase(texto, PASE_DE_GUARDA.get(motivo, "respaldo"), medicion | {"resultado": "MODELO"})

    # ---- componer (humaniza) ----
    def _componer(
        self, turno, burbujas, salida, resultados: list[Resultado], textos, medicion
    ) -> PropuestaAgente:
        if any(r.baja for r in resultados):
            # FR-61: ni confirmación ni burbujas; se registra la baja como nota interna.
            return PropuestaAgente(
                respuesta="baja",
                silencio=True,
                baja=True,
                acciones=resultados,
                motivo="agente_baja",
                medicion=medicion,
            )
        partidas, recortado = partir(burbujas, MAX_BURBUJAS)
        extra: ContenidoInteractivo | None = None
        for r in resultados:
            if r.propuesta is None:
                continue
            contenido = getattr(r.propuesta, "contenido", None)
            if contenido is not None and extra is None:
                extra = contenido
            elif contenido is None and r.propuesta.respuesta:
                partidas = [*partidas, *partir([r.propuesta.respuesta])[0]][: MAX_BURBUJAS + 1]
        derivar = salida.tipo == "pase" or any(r.derivar for r in resultados)
        if not partidas and extra is None:
            return _pase(textos["pase_humano"], "respaldo", medicion)
        return PropuestaAgente(
            respuesta="\n".join(partidas) or extra.body,
            burbujas=partidas,
            contenido_final=extra,
            derivar=derivar,
            fuentes=list(salida.fuentes)[:20],
            motivo="agente_modelo" + (":recortado" if recortado else ""),
            reservas_vip=[r.reserva_vip for r in resultados if r.reserva_vip],
            acciones=resultados,
            medicion=medicion | {"burbujas": len(partidas), "acciones": len(resultados)},
        )

    # ---- cerrar: lo que se anota al confirmar (o descartar) el turno ----
    async def _medir(self, turno: dict, resultado: str, **medicion) -> None:
        """La medición solo observa: el turno ya se completó; si falla se registra y no sube."""
        try:
            await asyncio.to_thread(self.registro.medir, turno, resultado, **medicion)
        except Exception:
            logger.exception("No se pudo registrar la medición del agente (turno %s)", turno.get("id"))

    async def cerrar(self, turno: dict, propuesta: PropuestaAgente, completado: bool) -> None:
        if not completado:
            await self._medir(turno, "DESCARTADO")
            return
        medicion = dict(propuesta.medicion)
        resultado = medicion.pop("resultado", "MODELO")
        medicion["burbujas"] = medicion.get("burbujas", len(propuesta.burbujas))
        medicion["acciones"] = medicion.get("acciones", len(propuesta.acciones))
        await self._medir(turno, resultado, **medicion)
        for orden, r in enumerate(propuesta.acciones, 1):
            clave = f"{turno['id']}:{turno['ultima_entrada_secuencia']}:{orden}"
            await asyncio.to_thread(
                self.registro.anotar_accion,
                turno,
                orden,
                r.herramienta,
                r.parametros,
                r.estado,
                r.motivo,
                r.resultado,
                clave,
                propuesta.contexto_version,
            )
