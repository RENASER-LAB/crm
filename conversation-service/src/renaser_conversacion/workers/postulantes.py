"""Paso de postulantes del turno (specs 007 y 014), entrega de las bajas a EX y de los resultados de los
recordatorios a invitados (V97 de EX).

El paso va después de audios y adjuntos y antes de todo lo demás. No escribe nada por su cuenta:
devuelve la respuesta y, aparte, sus efectos (el vínculo, el modo flujo normal y el contexto de la
conversación), que `Cola.completar` aplica en su misma transacción. Si el turno se descarta, no queda
nada a medias y el siguiente vuelve a empezar (`/vinculos` es idempotente en EX).

Qué hace con un postulante vigente (spec 014):

- Una respuesta de la lista «Ver opciones» o de sus botones (`postulante:…`): la atiende, sin IA, esté
  o no la conversación en el modo flujo normal (del que sale; con «Eventos» vuelve a entrar).
- Un botón general, una campaña o un texto de salida («menú», «eventos»): el flujo normal, y la
  conversación entra en el modo. Mientras está en el modo, el paso no contesta; solo una petición
  explícita de su postulación («¿cómo va mi postulación?») la devuelve.
- Fuera del modo: la espera vigente (vincular), el texto de salida, el saludo simple (sin IA) y, por
  último, la IA de postulantes, que elige una acción; el texto lo compone el código con los hechos de
  EX (`postulantes_chat`). Sin IA, el respaldo por palabras.
"""

import asyncio
import logging
import time
from dataclasses import dataclass, field
from datetime import timedelta

from psycopg.types.json import Jsonb
from pydantic import ValidationError

from renaser_conversacion.agentes.coordinador import INSTRUCCIONES_POSTULANTES_VERSION
from renaser_conversacion.dominio import menu, postulantes
from renaser_conversacion.dominio import postulantes_chat as chat
from renaser_conversacion.dominio.contrato_ex import (
    ContextoEX,
    ListadoEX,
    PeticionTelefono,
    RechazoVinculo,
    ResultadoRecordatorio,
    SinAccesoEX,
)
from renaser_conversacion.dominio.contratos import SobreIntegracion
from renaser_conversacion.dominio.modelos import (
    ErrorDominio,
    Propuesta,
    SalidaPostulante,
    ahora,
    digest,
    nuevo_id,
)
from renaser_conversacion.workers.cola import ColaIntegracion
from renaser_conversacion.workers.sincronizacion import Sincronizacion

logger = logging.getLogger("renaser.postulantes")

# Un número sin anuncio en EX no se vuelve a consultar durante este rato (la gente de eventos escribe
# varios mensajes seguidos y no tiene por qué esperar a EX en cada uno).
SIN_ANUNCIO_S = 300
TRAS_ERROR_S = 60


def _propuesta(texto: str, motivo: str) -> Propuesta | None:
    try:
        # Sin datos: nada va al CRM de Java.
        return Propuesta(respuesta=texto, motivo="postulantes:" + motivo)
    except ValidationError:
        return None


def _codigo(error: Exception) -> str:
    # Una petición que no cumple el contrato (p. ej. un wamid fuera de límites) no debe tumbar el
    # turno una y otra vez: se contesta como si EX no respondiera.
    return error.code if isinstance(error, ErrorDominio) else "ex_peticion_invalida"


@dataclass
class Atencion:
    """Lo que el paso devuelve al turno. Se desempaqueta como `(propuesta, efectos)`; sin propuesta,
    el turno sigue con los demás pasos y aplica igual los efectos (p. ej. entrar en el modo)."""

    propuesta: Propuesta | None
    efectos: postulantes.EfectosPostulante | postulantes.EfectosVinculo | None = None
    modelo: str = postulantes.MODELO
    consumo: object = None
    config_version: str | None = None

    def __iter__(self):
        yield self.propuesta
        yield self.efectos


@dataclass
class _Turno:
    """El estado de trabajo de un turno: lo leído, el contexto que se irá a guardar y lo consultado."""

    turno: dict
    estado: dict
    contexto: dict
    en_modo: bool
    texto: str = ""
    cambiado: bool = False
    listado: ListadoEX | None = None
    listado_error: str | None = None
    respaldo: bool = False
    modelo: str = postulantes.MODELO
    consumo: object = None
    version: str | None = None
    fuentes: list[str] = field(default_factory=list)
    # FAQ elegidas que contradicen un hecho vigente de EX y sus temas: PasoPostulantes._informar las anota
    # solo si EX publica otro valor para la postulación elegida (con varias, al elegirla: QA-014-13) y se
    # registran al responder. Sin procesos, con EX caído o sin acceso no hay hecho que contradecir
    # (QA-014-11).
    contradiccion: tuple[list[str], list[str]] | None = None

    def ctx(self, **cambios):
        for clave, valor in cambios.items():
            if valor is None:
                self.contexto.pop(clave, None)
            else:
                self.contexto[clave] = valor
        self.cambiado = True


class PasoPostulantes:
    MODELO = postulantes.MODELO

    def __init__(self, almacen, ex, coordinador=None, version: int | None = None):
        self.almacen, self.ex, self.coordinador = almacen, ex, coordinador
        ajustes = getattr(almacen, "settings", None)
        self.version = version or getattr(ex, "version", None) or getattr(ajustes, "ex_version", 1)
        self._sin_anuncio: dict[str, float] = {}

    def _estado(self, turno):
        with self.almacen.conexion() as conn:
            return postulantes.estado_turno(conn, turno)

    async def atender(self, turno: dict) -> Atencion | None:
        """None: el número no es de un postulante vigente (o el paso no aplica) y el turno sigue como hoy."""
        entradas = turno["entradas"]
        if not entradas:
            return None
        opcion = chat.opcion_postulante(entradas)
        estado = await asyncio.to_thread(self._estado, turno)
        vigente = bool(estado["activos"] or estado["terminado"] or estado.get("resultados"))
        # A un número que no es postulante vigente no se le lee ni se le escribe el modo.
        en_modo = vigente and turno.get("flujo_normal_desde") is not None
        t = _Turno(turno, estado, dict(turno.get("contexto_postulante") or {}), en_modo)
        if opcion is not None:
            # La lista vale también desde un menú anterior; si ya no es postulante, la fila es texto
            # libre del flujo normal (la IA general la entiende por su título).
            return await self._opcion(t, opcion) if vigente else None
        if chat.boton_general(entradas) or estado["campana"]:
            # Un botón general («📝 Inscribirme»), una plantilla, un Flow o un enlace de campaña siguen
            # el flujo de siempre; el postulante vigente queda en el modo flujo normal.
            return Atencion(None, self._efectos(t, entrar=True)) if vigente else None
        t.texto = chat.texto_del_turno(entradas)
        if en_modo:
            # Solo una petición explícita de su postulación devuelve la conversación (punto 23). Una
            # espera nueva se conserva y no se consume con una respuesta del trámite de eventos.
            if not chat.es_texto_vuelta(t.texto):
                return None
            if estado["esperas"]:
                return await self._vincular(t)
            return await self._texto(t)
        if estado["esperas"]:
            return await self._vincular(t)
        # Un anuncio que EX no pudo empujar (el CRM apagado de noche, una caída, un despliegue) se
        # recoge antes de contestar, para que el vínculo vaya siempre antes que la respuesta: al número
        # que el bot no conoce y también al ya vigente que pulsó el botón para otra postulación.
        releido = await self._recoger_anuncios(turno, estado)
        if releido and releido["esperas"]:
            t.estado = releido
            return await self._vincular(t)
        if not vigente:
            return None
        return await self._texto(t)

    # ------------------------------------------------------------------ anuncios que no llegaron

    async def _recoger_anuncios(self, turno: dict, estado: dict) -> dict | None:
        """Pide a EX los anuncios vigentes del número, los guarda como esperas y devuelve el estado
        releído. None si no hay nada que recoger, si el número escribió a otra cuenta o si EX no
        responde (el turno sigue como hoy: el flujo general)."""
        recoger = getattr(self.ex, "anuncios", None)
        telefono = estado["telefono"]
        reloj = time.monotonic()
        if recoger is None or self._sin_anuncio.get(telefono, 0) > reloj:
            return None
        if not await asyncio.to_thread(self._es_cuenta_ex, turno):
            return None
        try:
            esperas = await recoger(telefono)
        except (ErrorDominio, ValidationError) as error:
            # Un EX sin la ruta (404) responde lo mismo siempre; uno caído o lento, un rato: tampoco se
            # le pregunta en cada mensaje (ni se le abre el circuito a los postulantes por la gente de
            # eventos).
            sin_ruta = isinstance(error, ErrorDominio) and getattr(error, "status", None) == 404
            self._sin_anuncio_hasta(telefono, reloj + (SIN_ANUNCIO_S if sin_ruta else TRAS_ERROR_S))
            logger.info("postulantes.anuncios_no_disponibles codigo=%s", _codigo(error))
            return None
        if not esperas:
            self._sin_anuncio_hasta(telefono, reloj + SIN_ANUNCIO_S)
            return None
        try:
            await asyncio.to_thread(self._guardar_esperas, esperas)
        except ErrorDominio as error:
            logger.warning("postulantes.anuncios_sin_guardar codigo=%s", _codigo(error))
            return None
        logger.info("postulantes.anuncios_recogidos n=%s", len(esperas))
        return await asyncio.to_thread(self._estado, turno)

    def _sin_anuncio_hasta(self, telefono: str, hasta: float) -> None:
        if len(self._sin_anuncio) > 5000:
            ahora_ = time.monotonic()
            self._sin_anuncio = {k: v for k, v in self._sin_anuncio.items() if v > ahora_}
        self._sin_anuncio[telefono] = hasta

    def _es_cuenta_ex(self, turno: dict) -> bool:
        """Solo el número que atiende a los postulantes recoge anuncios: en otro no los encontraría."""
        try:
            with self.almacen.conexion() as conn:
                return postulantes.cuenta_ex(conn)["id"] == turno["cuenta_id"]
        except ErrorDominio:
            return False

    def _guardar_esperas(self, esperas) -> None:
        guardar = postulantes.PostulantesEX(self.almacen)
        for espera in esperas:
            guardar.esperar(espera)

    # ------------------------------------------------------------------ respuestas y efectos

    def _efectos(self, t: _Turno, entrar: bool = False, vinculo=None) -> postulantes.EfectosPostulante:
        flujo = True if entrar else (False if t.turno.get("flujo_normal_desde") is not None else None)
        return postulantes.EfectosPostulante(
            vinculo=vinculo, flujo_normal=flujo, contexto=dict(t.contexto) if t.cambiado else None
        )

    def _responder(self, t: _Turno, propuesta: Propuesta, entrar: bool = False, vinculo=None) -> Atencion:
        if t.respaldo:
            # Sin IA (apagada, sin presupuesto, error o tiempo agotado): el turno queda con su motivo.
            propuesta = propuesta.model_copy(update={"motivo": "ia_no_disponible"})
        if t.contradiccion:
            faqs, temas = t.contradiccion
            logger.warning("postulantes.faq_contradice_ex faqs=%s temas=%s", ",".join(faqs), ",".join(temas))
            t.fuentes.extend(f"faq_contradicha:{f}" for f in faqs)
            t.contradiccion = None
        if t.fuentes:
            fuentes = list(dict.fromkeys([*propuesta.fuentes, *t.fuentes]))[:20]
            propuesta = propuesta.model_copy(update={"fuentes": fuentes})
        return Atencion(propuesta, self._efectos(t, entrar, vinculo), t.modelo, t.consumo, t.version)

    def _soltar_comparacion(self, t: _Turno) -> None:
        """Deja la aclaración sin elegir (otra pregunta, otra opción): la FAQ de la pregunta pendiente ya no
        se compara con ninguna postulación y no se registra (QA-014-13). Salir al flujo normal borra todo el
        contexto (postulantes.aplicar_efectos)."""
        pendiente = t.contexto.get("pendiente")
        if isinstance(pendiente, dict) and "comparar" in pendiente:
            t.ctx(pendiente={k: v for k, v in pendiente.items() if k != "comparar"})

    def _salir(self, t: _Turno, cual: str) -> Atencion:
        """Al flujo normal: la bienvenida general o lo mismo que «📅 Próximos eventos»; entra en el modo."""
        if cual == "menu":
            propuesta = menu._con_menu(menu.BIENVENIDA, "postulantes:salida_menu")
        else:
            propuesta = menu._eventos_o_captacion(t.turno, "postulantes:eventos")
        return self._responder(t, propuesta, entrar=True)

    def _sin_procesos(self, t: _Turno, motivo: str, bloques: list[str] | None = None) -> Atencion:
        """Punto 25: «No tienes procesos activos…» con los tres botones del menú general, precedido del
        resultado consultable si lo hay. Una lista vacía no es un descarte. Entra en el modo."""
        if bloques is None:
            bloques = [
                chat.bloque(
                    r["vacante"],
                    chat.texto_resultado(r["tipo"], r["vacante"], r["fecha"], r.get("explicacion")),
                )
                for r in t.estado.get("resultados", [])
            ]
        cuerpo = chat.cuerpo_sin_activos(bloques, postulantes.SIN_PROCESOS)
        return self._responder(t, menu._con_menu(cuerpo, "postulantes:" + motivo), entrar=True)

    # ------------------------------------------------------------------ vincular

    async def _vincular(self, t: _Turno) -> Atencion:
        turno, telefono = t.turno, t.estado["telefono"]
        primera = turno["entradas"][0]
        wamid = primera["provider_message_id"]
        try:
            respuesta = await self.ex.vincular(
                telefono, wamid, primera["texto"] or "", primera["occurred_at"]
            )
        except (ErrorDominio, ValidationError) as error:
            # Se conserva la espera: el siguiente mensaje vuelve a intentar vincular.
            logger.warning("EX no vinculó: %s", _codigo(error))
            return self._responder(t, chat.con_lista(chat.cuerpo_sin_ex(), _codigo(error)))
        if isinstance(respuesta, RechazoVinculo):
            # Los textos de rechazo de EX van sin lista.
            efectos = postulantes.EfectosVinculo(telefono=telefono, wamid=wamid)
            propuesta = _propuesta(respuesta.texto, "ex_" + respuesta.codigo.lower())
            return self._responder(t, propuesta, vinculo=efectos)
        try:
            propuesta = chat.con_lista(
                chat.cuerpo_bienvenida(respuesta.nombre, respuesta.novedades), "vinculo"
            )
        except ValidationError:
            return self._responder(t, chat.con_lista(chat.cuerpo_sin_ex(), "ex_protocolo_invalido"))
        efectos = postulantes.EfectosVinculo(
            telefono=telefono,
            wamid=wamid,
            postulaciones=tuple(dict.fromkeys(p.postulacionRef for p in respuesta.postulaciones)),
            marcar=True,
        )
        return self._responder(t, propuesta, vinculo=efectos)

    # ------------------------------------------------------------------ lo que escribe

    async def _texto(self, t: _Turno) -> Atencion:
        salida = chat.texto_salida(t.texto)
        if salida:
            return self._salir(t, salida)
        if chat.es_saludo_simple(t.texto):
            # Un saludo no gasta una llamada al modelo.
            self._soltar_comparacion(t)
            return await self._proceso(t)
        if self.version == 2 and (t.estado["activos"] or t.estado.get("resultados") or t.estado["terminado"]):
            await self._listar(t)
        if t.contexto.get("pendiente") and t.listado is not None:
            # Tras «¿Sobre cuál…?», escribir la postulación (su título, su dato distintivo o su referencia)
            # la elige como la lista (punto 34); cualquier otro texto deja la aclaración. Pedir una persona
            # («quiero un asesor») no elige un título que la nombre: lo decide la IA (PERSONA, punto 11).
            elegida = chat.seleccion_escrita(t.texto, t.listado.postulaciones)
            if elegida:
                return await self._elegir(t, elegida)
            self._soltar_comparacion(t)
        salida_ia = await self._ia(t)
        if salida_ia is None:
            t.respaldo = True
            return await self._accion(t, chat.respaldo(t.texto), [], None, [])
        return await self._accion(
            t, salida_ia.accion, salida_ia.temas, salida_ia.postulacion, salida_ia.fuentes
        )

    async def _ia(self, t: _Turno) -> SalidaPostulante | None:
        medir = getattr(self.coordinador, "responder_medido", None)
        t.version = INSTRUCCIONES_POSTULANTES_VERSION
        if medir is None:
            return None
        turno = t.turno
        contexto = {
            "historial": turno.get("historial", []),
            "entradas": turno["entradas"],
            "faqs": turno.get("faqs_postulantes", []),
            "postulaciones": [
                {
                    "ref": r.postulacionRef,
                    "vacante": r.vacante.titulo,
                    "distintivo": r.vacante.distintivo,
                    "situacion": r.situacion,
                    "resultado": r.resultado,
                }
                for r in (t.listado.postulaciones if t.listado else [])
            ],
            "seleccionada": t.contexto.get("seleccion"),
        }
        referencia = (
            f"turno:{turno.get('id')}:{turno.get('ultima_entrada_secuencia')}:{turno.get('worker_token')}"
        )
        try:
            salida, consumo = await medir(
                contexto, ambito=turno.get("ambito"), referencia=referencia, postulantes=True
            )
        except TypeError:
            return None
        if not isinstance(salida, SalidaPostulante):
            return None
        t.modelo, t.consumo = getattr(self.coordinador, "nombre", postulantes.MODELO), consumo
        return salida

    def _hechos_ante_faq(
        self, t: _Turno, temas: list[str], fuentes: list[str]
    ) -> tuple[list[str], list[dict], list[dict]]:
        """Punto 33 (AC-33) ante una DUDA, con una regla simple (decisión del usuario: confiar en las FAQ que
        cumplen la norma). Devuelve los hechos de EX con los que se responde, las FAQ elegidas «de vacante»
        (las que pueden contradecir a EX) y las «del proceso», que se responden aparte, tal cual.
        1. Cada FAQ elegida es «de vacante» o «del proceso» por su texto aprobado (chat.hechos_de_la_faq).
        2. Los datos pedidos los da EX: los temas que marca la IA (chat.temas_de_la_ia, que solo descarta los
           que el texto liga expresamente a otro asunto) y, si una FAQ elegida es de vacante, también los que
           nombra el texto (chat.hechos_del_texto) o, si no nombra ninguno, los que ella afirmaba (o «aún no
           publicado», sin revelar un sueldo oculto).
        3. Las FAQ del proceso se entregan siempre, en su propio bloque junto al hecho de EX
           (chat.responde_otra_duda), aunque la red no reconozca qué parte del texto responden. Las de vacante
           no se entregan; _informar registra la que dice otro valor que EX para la postulación elegida
           (chat.coincide_con_ex), no si coincide ni si no hay un hecho vigente (QA-014-11).
        Sin hechos, la DUDA responde las FAQ elegidas tal cual (punto 12, AC-07)."""
        elegidas = [f for f in t.turno.get("faqs_postulantes", []) if str(f.get("id")) in set(fuentes)]
        de_vacante = [f for f in elegidas if chat.hechos_de_la_faq(f)]
        hechos = chat.temas_de_la_ia(t.texto, temas)
        if de_vacante:
            afirmados = list(dict.fromkeys(tema for f in de_vacante for tema in chat.hechos_de_la_faq(f)))
            hechos = list(dict.fromkeys([*hechos, *chat.hechos_del_texto(t.texto)[0]])) or afirmados
        aparte = [f for f in elegidas if chat.responde_otra_duda(t.texto, f)] if hechos else []
        return hechos, de_vacante, aparte

    async def _accion(self, t: _Turno, accion: str, temas: list[str], ref: str | None, fuentes: list[str]):
        hechos, afirman, aparte = (
            self._hechos_ante_faq(t, temas, fuentes)
            if accion == "DUDA" and self.version == 2
            else ([], [], [])
        )
        if hechos:
            # Una FAQ no sustituye un hecho vigente de EX: se responde con la postulación. La FAQ que
            # afirmaba otro valor queda registrada para revisión (motivo y fuentes del turno en ejecucion_ia,
            # y el log).
            accion = (
                "RESULTADO"
                if "resultado" in hechos
                else "VACANTE"
                if hechos[0] in chat.TEMAS_FICHA
                else "ETAPA"
            )
            return await self._informar(t, accion, hechos, ref, comparar=afirman, aparte=aparte)
        if accion == "PROCESO":
            return await self._proceso(t)
        if accion == "DUDA":
            propuesta = chat.respuesta_faq(t.turno.get("faqs_postulantes", []), fuentes)
            return self._responder(t, propuesta or chat.con_lista(chat.NO_TE_ENTENDI, "no_te_entendi"))
        if accion in ("VACANTE", "ETAPA", "RESULTADO"):
            return await self._informar(t, accion, temas or chat.POR_DEFECTO[accion], ref)
        if accion == "ACLARAR":
            if self.version != 2:
                return await self._proceso(t)
            return await self._informar(t, "ETAPA", temas or chat.POR_DEFECTO["ETAPA"], ref, aclarar=True)
        if accion == "EVENTOS":
            return self._salir(t, "eventos")
        if accion == "PERSONA":
            return self._responder(t, chat.persona())
        if accion == "BAJA":
            return self._responder(t, chat.con_lista(chat.BAJA, "accion_baja"))
        if accion == "CORTESIA":
            return self._responder(t, chat.texto(chat.CORTESIA, "cortesia"))
        return self._responder(t, chat.con_lista(chat.NO_TE_ENTENDI, "no_te_entendi"))

    # ------------------------------------------------------------------ la lista

    async def _opcion(self, t: _Turno, opcion: str) -> Atencion:
        if opcion.startswith("sel:"):
            return await self._elegir(t, opcion.removeprefix("sel:"))
        if opcion != "mas":
            self._soltar_comparacion(t)
        if opcion == "vacante":
            return await self._informar(t, "VACANTE", ["resumen"], None)
        if opcion == "etapas":
            return await self._informar(t, "ETAPA", ["procedimiento"], None)
        if opcion == "eventos":
            return self._salir(t, "eventos")
        if opcion == "dudas":
            return self._responder(t, chat.dudas(t.turno.get("faqs_postulantes", [])))
        if opcion == "persona":
            return self._responder(t, chat.persona())
        if opcion == "baja":
            # El ingreso ya la registró como la BAJA escrita; aquí solo si no llegó a suprimir.
            return self._responder(t, chat.con_lista(chat.BAJA, "baja_lista"))
        if opcion == "ingresar":
            return await self._informar(t, "ETAPA", ["ingreso"], None)
        if opcion == "mas":
            return await self._mas(t)
        return await self._proceso(t)

    async def _elegir(self, t: _Turno, ref: str) -> Atencion:
        """La postulación elegida tras «¿Sobre cuál…?», en la lista o escrita: responde lo que había
        preguntado (punto 34) y compara con ella la FAQ pendiente; solo la registra si EX publica otro valor
        (QA-014-13)."""
        pendiente = t.contexto.get("pendiente")
        pendiente = pendiente if isinstance(pendiente, dict) else {}
        accion = pendiente.get("accion") if pendiente.get("accion") in chat.POR_DEFECTO else "ETAPA"
        temas = pendiente.get("temas") or chat.POR_DEFECTO[accion]
        comparar = chat.faqs_por_comparar(pendiente.get("comparar"))
        aparte = self._faqs(t, pendiente.get("aparte"))
        return await self._informar(
            t, accion, temas, ref, motivo="seleccion", comparar=comparar, aparte=aparte
        )

    @staticmethod
    def _faqs(t: _Turno, ids) -> list[dict]:
        """Las FAQ del proceso que quedaron por entregar (QA-014-31), si siguen publicadas."""
        por_id = {str(f.get("id")): f for f in t.turno.get("faqs_postulantes", [])}
        return [por_id[i] for i in dict.fromkeys(str(i) for i in ids or []) if i in por_id]

    async def _mas(self, t: _Turno) -> Atencion:
        """«Ver más»: la página siguiente de lo pendiente; sin nada pendiente, como «Mi proceso»."""
        continuacion = t.contexto.get("continuacion") or {}
        if self.version == 2 and continuacion.get("tipo") == "faq":
            # La FAQ del proceso que no cupo junto al dato de EX (QA-014-31).
            t.ctx(continuacion=None)
            faqs = self._faqs(t, continuacion.get("aparte"))
            propuesta = chat.respuesta_faq(faqs, [str(f["id"]) for f in faqs]) if faqs else None
            if propuesta is not None:
                return self._responder(t, propuesta)
        if self.version == 2 and continuacion.get("tipo") == "seleccion" and continuacion.get("cursor"):
            try:
                listado = await self.ex.contexto(t.estado["telefono"], cursor=continuacion["cursor"])
            except (ErrorDominio, ValidationError) as error:
                return self._no_confirma(t, _codigo(error))
            if not isinstance(listado, ListadoEX) or not listado.postulaciones:
                t.ctx(continuacion=None, seleccion=None)
                return self._responder(t, chat.con_lista(chat.SIN_ACCESO, "sin_acceso"))
            t.listado = listado
            t.ctx(continuacion={"tipo": "seleccion", "cursor": listado.cursor} if listado.cursor else None)
            return self._responder(t, chat.seleccion(listado))
        if self.version == 2 and continuacion.get("tipo") == "detalle" and continuacion.get("ref"):
            return await self._informar(
                t,
                continuacion.get("accion") or "VACANTE",
                continuacion.get("temas") or ["resumen"],
                continuacion["ref"],
                desde=int(continuacion.get("desde") or 0),
                motivo="ver_mas",
                aparte=self._faqs(t, continuacion.get("aparte")),
            )
        return await self._proceso(t)

    # ------------------------------------------------------------------ hechos de EX

    async def _listar(self, t: _Turno) -> ListadoEX | None:
        if t.listado is not None or t.listado_error is not None:
            return t.listado
        try:
            listado = await self.ex.contexto(t.estado["telefono"])
        except (ErrorDominio, ValidationError) as error:
            logger.warning("EX no entregó el listado: %s", _codigo(error))
            t.listado_error = _codigo(error)
            return None
        if isinstance(listado, SinAccesoEX):
            listado = ListadoEX(postulaciones=[], cursor=None, consultadoEn=ahora())
        t.listado = listado
        return listado

    async def _detalle(self, t: _Turno, ref: str) -> ContextoEX | SinAccesoEX | None:
        try:
            return await self.ex.contexto(t.estado["telefono"], postulacion_ref=ref)
        except (ErrorDominio, ValidationError) as error:
            # 5xx, tiempo agotado, circuito abierto o una respuesta fuera de contrato: no se muestra nada.
            logger.warning("EX no entregó el contexto: %s", _codigo(error))
            t.listado_error = t.listado_error or _codigo(error)
            return None

    def _no_confirma(self, t: _Turno, codigo: str | None) -> Atencion:
        cuerpo = chat.EX_NO_CONFIRMA
        return self._responder(
            t, chat.con_botones(cuerpo, ["proceso", "persona"], codigo or "ex_no_confirma")
        )

    async def _proceso(self, t: _Turno) -> Atencion:
        """«📋 Mi proceso», «¿cómo voy?» o un saludo: las novedades (v1) o el listado con la situación de
        cada postulación y la etapa y acción de la elegida (v2). Vacío: «sin procesos activos»."""
        telefono = t.estado["telefono"]
        if self.version != 2:
            if not t.estado["activos"]:
                # Proceso terminado hace menos de 30 días: no se consulta a EX.
                return self._sin_procesos(t, "proceso_terminado")
            try:
                novedades = await self.ex.novedades(telefono)
            except (ErrorDominio, ValidationError) as error:
                logger.warning("EX no entregó novedades: %s", _codigo(error))
                return self._responder(t, chat.con_lista(chat.cuerpo_sin_ex(), _codigo(error)))
            if not novedades:
                return self._sin_procesos(t, "sin_procesos")
            return self._responder(t, chat.con_lista(chat.cuerpo_novedades(novedades), "novedades"))
        listado = await self._listar(t)
        if listado is None:
            return self._responder(t, chat.con_lista(chat.cuerpo_sin_ex(), t.listado_error or "sin_ex"))
        if not listado.postulaciones:
            return self._sin_procesos(t, "sin_procesos")
        momento = ahora()
        fechas = {r["ref"]: r["fecha"] for r in t.estado.get("resultados", [])}
        activas = [r for r in listado.postulaciones if r.situacion == "ACTIVA"]
        if not activas and not listado.cursor:
            # Con más páginas puede haber otras activas: no se afirma «sin procesos activos».
            repetidos = chat.titulos_repetidos(listado.postulaciones)
            bloques = [
                chat.bloque(
                    chat.nombre_resumen(r, repetidos),
                    chat.linea_resumen(r, None, momento, fechas.get(r.postulacionRef)),
                )
                for r in listado.postulaciones
            ]
            return self._sin_procesos(t, "sin_procesos_con_resultado", bloques)
        refs_activas = {r.postulacionRef for r in activas}
        elegida = t.contexto.get("seleccion")
        # La elegida en otra página («Ver más» de la lista de selección) sigue siendo la selección: EX la
        # valida al consultarla por su referencia (punto 34).
        en_otra_pagina = self._en_otra_pagina(elegida, listado)
        if elegida not in refs_activas and not en_otra_pagina:
            if (
                elegida
                and not listado.cursor
                and elegida not in {r.postulacionRef for r in listado.postulaciones}
            ):
                # El listado está completo y ya no la incluye: perdió el acceso y la selección caduca.
                t.ctx(seleccion=None, pendiente=None, continuacion=None)
            elegida = activas[0].postulacionRef if len(activas) == 1 else None
        detalles, otra_pagina = {}, None
        if elegida:
            detalle = await self._detalle(t, elegida)
            if isinstance(detalle, ContextoEX):
                detalles[elegida] = detalle
                t.fuentes.append(chat.fuente(detalle))
                otra_pagina = detalle if en_otra_pagina else None
            elif isinstance(detalle, SinAccesoEX):
                t.ctx(seleccion=None, pendiente=None, continuacion=None)
        cuerpo = chat.cuerpo_proceso(listado, detalles, fechas, momento, otra_pagina)
        return self._responder(t, chat.con_lista(cuerpo, "proceso"))

    @staticmethod
    def _en_otra_pagina(seleccion: str | None, listado: ListadoEX) -> bool:
        """¿La selección puede estar en una página siguiente del listado? Solo si hay más páginas."""
        return bool(
            seleccion
            and listado.cursor
            and seleccion not in {r.postulacionRef for r in listado.postulaciones}
        )

    async def _informar(
        self,
        t: _Turno,
        accion: str,
        temas: list[str],
        ref: str | None,
        desde: int = 0,
        motivo: str | None = None,
        aclarar: bool = False,
        comparar: list[dict] | None = None,
        aparte: list[dict] | None = None,
    ) -> Atencion:
        """Vacante, etapa o resultado de UNA postulación propia, compuesto con sus hechos de EX. `comparar`:
        las FAQ elegidas que afirman un dato de una vacante; se registran si EX publica otro valor para la
        postulación (punto 33). `aparte`: las FAQ de la misma DUDA que se responden tal cual, en su propio
        bloque (punto 10); si no caben, tras «Ver más» o al elegir la postulación (QA-014-31)."""
        extra = chat.cuerpo_faq(aparte or [])
        ids_aparte = [str(f["id"]) for f in aparte or []]
        if self.version != 2:
            cuerpo = chat.SIN_V2_RESULTADO if accion == "RESULTADO" else chat.SIN_V2
            return self._responder(t, chat.con_botones(cuerpo, ["proceso", "persona"], "sin_contexto_v2"))
        seleccion = t.contexto.get("seleccion")
        if ref is None and seleccion and not aclarar and not t.texto and t.listado is None:
            # Una opción de la lista sobre la postulación ya elegida: EX la valida otra vez al consultar.
            ref = seleccion
        if ref is None:
            listado = await self._listar(t)
            if listado is None:
                return self._no_confirma(t, t.listado_error)
            if not listado.postulaciones:
                return self._sin_procesos(t, "sin_procesos")
            refs = [r.postulacionRef for r in listado.postulaciones]
            ref = chat.mencion_unica(t.texto, listado.postulaciones)
            if (
                ref is None
                and not aclarar
                and (seleccion in refs or self._en_otra_pagina(seleccion, listado))
            ):
                # La selección se conserva sea cual sea su página; EX la valida otra vez al consultar.
                ref = seleccion
            elif seleccion and seleccion not in refs and not listado.cursor:
                # El listado completo ya no la incluye: la selección caduca (punto 34).
                t.ctx(seleccion=None)
            if ref is None and len(refs) == 1 and not listado.cursor:
                ref = refs[0]
            if ref is None:
                # Varias y ninguna elegida: se pregunta antes de dar datos, y la pregunta se conserva. La FAQ
                # que afirma un dato de vacante no se entrega, y se compara con la postulación que se elija:
                # solo se registra si EX publica otro valor para ella (QA-014-13).
                pendiente = {"accion": accion, "temas": list(temas)}
                if comparar:
                    pendiente["comparar"] = [chat.faq_por_comparar(f) for f in comparar]
                propuesta = chat.seleccion(listado, extra)
                if extra and propuesta.respuesta != chat.ACLARAR:
                    t.fuentes.extend(ids_aparte)
                elif extra:
                    # La FAQ que no cabe con la pregunta va con la respuesta de la elegida (QA-014-31).
                    pendiente["aparte"] = ids_aparte
                t.ctx(
                    pendiente=pendiente,
                    continuacion={"tipo": "seleccion", "cursor": listado.cursor} if listado.cursor else None,
                )
                return self._responder(t, propuesta)
        detalle = await self._detalle(t, ref)
        if detalle is None:
            return self._no_confirma(t, t.listado_error)
        if isinstance(detalle, SinAccesoEX):
            # Una opción antigua o una referencia ajena: nada de su contenido.
            t.ctx(seleccion=None, pendiente=None, continuacion=None)
            return self._responder(t, chat.con_lista(chat.SIN_ACCESO, "sin_acceso"))
        if comparar:
            # Solo se registra la FAQ que afirma otro valor que el que EX publica para esta postulación
            # (punto 33). La que dice lo mismo no la contradice (QA-014-03): el dato, el mismo, sale de EX.
            contradichas = [str(f["id"]) for f in comparar if not chat.coincide_con_ex(f, detalle)]
            if contradichas:
                t.contradiccion = (contradichas, list(temas))
                motivo = "faq_contradice_ex"
        momento = ahora()
        nombre = motivo or accion.lower()
        if list(temas) == ["ingreso"]:
            cuerpo, botones, nombre = chat.partes_ingreso(detalle)
            siguiente = None
        else:
            distinguir = bool(t.listado) and chat.normalizar(
                detalle.vacante.titulo
            ) in chat.titulos_repetidos(t.listado.postulaciones)
            pieza = chat.componer(detalle, list(temas), momento, desde, distinguir)
            cuerpo, botones, siguiente = pieza.cuerpo, pieza.botones, pieza.desde
        fuentes = [chat.fuente(detalle)]
        continuacion = (
            {"tipo": "detalle", "ref": ref, "accion": accion, "temas": list(temas), "desde": siguiente}
            if siguiente is not None
            else None
        )
        if extra and len(cuerpo) + 2 + len(extra) <= chat.LIMITE:
            cuerpo, fuentes = f"{cuerpo}\n\n{extra}", [*fuentes, *ids_aparte]
        elif extra and continuacion:
            # La FAQ del proceso que no cabe no se pierde: sigue tras «Ver más», después de lo que queda de EX
            # (QA-014-31).
            continuacion["aparte"] = ids_aparte
        elif extra:
            botones, continuacion = ["mas", *botones], {"tipo": "faq", "aparte": ids_aparte}
        propuesta = chat.con_botones(cuerpo, botones, nombre, fuentes)
        t.ctx(
            seleccion=ref,
            pendiente=None,
            continuacion=continuacion,
            fuente={
                "ref": detalle.postulacionRef,
                "revision": detalle.revisionContexto,
                "consultadoEn": detalle.consultadoEn.isoformat(),
                "actualizadoEn": detalle.actualizadoEn.isoformat(),
            },
        )
        return self._responder(t, propuesta)


class BajasEX:
    """Comunica a EX cada baja (`POST /bajas`) y reintenta, con la espera creciente de
    `Sincronizacion`, hasta que EX responde 2xx. No hereda de `EntregaCRM`: no exige CRM."""

    TIPO, ORIGEN, ENTIDAD = postulantes.TIPO_BAJA, postulantes.ORIGEN_BAJA, postulantes.ENTIDAD_BAJA

    def __init__(self, almacen, ex):
        self.almacen, self.ex = almacen, ex
        self.cola = ColaIntegracion(almacen)

    def _acreditar(self, trabajo) -> str:
        try:
            sobre = SobreIntegracion(
                schema_version=1,
                event_id=trabajo["event_id"],
                type=trabajo["tipo"],
                origin=trabajo["origen"],
                occurred_at=trabajo["occurred_at"],
                ambito=trabajo["ambito"],
                entity_type=trabajo["entity_type"],
                entity_id=trabajo["entidad_id"],
                entity_version=trabajo["secuencia"],
                correlation_id=trabajo["correlation_id"],
                payload=trabajo["payload"],
                payload_hash=trabajo["payload_hash"],
            )
            peticion = PeticionTelefono.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("evento_invalido", "Baja fuera de contrato", 422) from None
        if (
            digest(sobre.model_dump(mode="json")) != trabajo["envelope_hash"]
            or sobre.type != self.TIPO
            or sobre.origin != self.ORIGEN
            or sobre.entity_type != self.ENTIDAD
        ):
            raise ErrorDominio("evento_no_acreditado", "Origen o hash de la baja inválidos", 422)
        return peticion.telefono

    def _registrar(self, trabajo, estado: str, resultado: dict):
        if not self.cola.completar(trabajo, estado, resultado):
            return
        with self.almacen.conexion() as conn:
            conn.execute(
                "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
                (
                    nuevo_id(),
                    trabajo["ambito"],
                    "bajas-ex",
                    "ex:baja_comunicada" if estado == "APLICADO" else "ex:baja_rechazada",
                    str(trabajo["entidad_id"]),
                    Jsonb({"trabajo_id": str(trabajo["id"]), "estado": estado} | resultado),
                ),
            )

    async def una_vez(self) -> bool:
        trabajo = await asyncio.to_thread(self.cola.tomar, self.TIPO, self.ORIGEN)
        if trabajo is None:
            return False
        try:
            telefono = await asyncio.to_thread(self._acreditar, trabajo)
            await self.ex.baja(telefono)
            await asyncio.to_thread(self._registrar, trabajo, "APLICADO", {"intentos": trabajo["intentos"]})
        except ErrorDominio as error:
            if error.retryable:
                demora = Sincronizacion._demora(trabajo["intentos"])
                await asyncio.to_thread(self.cola.reintentar, trabajo, demora)
            else:
                # Un 4xx distinto de 401/429 es definitivo: queda registrado para revisión, con los
                # estados terminales de Sincronizacion (409 = CONFLICTO; el resto, INTERVENCION).
                await asyncio.to_thread(
                    self._registrar,
                    trabajo,
                    Sincronizacion._terminal(error),
                    {"reason": error.code, "status": error.status},
                )
        return True


class ResultadosRecordatoriosEX:
    """Le cuenta a EX cómo terminó en Meta cada recordatorio a un invitado (V97 de EX):
    `POST /recordatorios/resultado` con ENTREGADO, LEIDO o RECHAZADO.

    Lee el envío de cada recordatorio ENCOLADO: un envío RECHAZADO (por la política al despachar o por Meta)
    o un acuse `failed` es RECHAZADO, con el motivo o el código de error de Meta en `codigo`; `read` es
    LEIDO y `delivered`, ENTREGADO. Solo avanza (ENTREGADO → LEIDO, o → RECHAZADO, que es el último) y cada
    estado se cuenta una vez; EX tolera un repetido o uno tardío. Un error reintentable (red, 401, 429,
    5xx) espera con la demora creciente de `Sincronizacion`; uno definitivo (un 4xx de EX) se registra y no
    se repite. Mira solo los recordatorios de los últimos `DIAS` días: un acuse no llega más tarde."""

    DIAS = 7
    # Reserva de la fila mientras se llama a EX: si el worker cae, otro la retoma pasado este plazo.
    RESERVA = timedelta(minutes=2)
    # Sin nada que contar, no se vuelve a mirar la base hasta pasado este rato.
    REPOSO_S = 5
    ORDEN = ("ENTREGADO", "LEIDO", "RECHAZADO")

    def __init__(self, almacen, ex, reloj=time.monotonic):
        self.almacen, self.ex, self.reloj = almacen, ex, reloj
        self._reposo_hasta = 0.0

    def _tomar(self) -> dict | None:
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                """SELECT r.id,r.ambito,r.recordatorio_id,r.intentos,r.resultado AS informado,
                e.cuenta_id,e.provider_id,e.estado AS envio_estado,e.delivery,e.motivo AS envio_motivo,
                CASE WHEN e.estado='RECHAZADO' OR e.delivery='failed' THEN 'RECHAZADO'
                     WHEN e.delivery='read' THEN 'LEIDO'
                     WHEN e.delivery='delivered' THEN 'ENTREGADO' END AS nuevo
                FROM recordatorio_ex r JOIN envio e ON e.id=r.envio_id
                WHERE r.estado='ENCOLADO' AND r.resultado IS DISTINCT FROM 'RECHAZADO'
                AND r.created_at>now()-%(dias)s AND (r.informar_desde IS NULL OR r.informar_desde<=now())
                AND (e.estado='RECHAZADO' OR e.delivery IN ('delivered','read','failed'))
                AND array_position(%(orden)s::text[],
                  CASE WHEN e.estado='RECHAZADO' OR e.delivery='failed' THEN 'RECHAZADO'
                       WHEN e.delivery='read' THEN 'LEIDO' ELSE 'ENTREGADO' END)
                  > coalesce(array_position(%(orden)s::text[], r.resultado), 0)
                ORDER BY r.created_at LIMIT 1 FOR UPDATE OF r SKIP LOCKED""",
                {"dias": timedelta(days=self.DIAS), "orden": list(self.ORDEN)},
            ).fetchone()
            if fila is None:
                return None
            conn.execute(
                "UPDATE recordatorio_ex SET informar_desde=now()+%s,revision=revision+1 WHERE id=%s",
                (self.RESERVA, fila["id"]),
            )
            acuse = None
            if fila["delivery"] and fila["provider_id"]:
                acuse = conn.execute(
                    """SELECT occurred_at,payload FROM acuse WHERE cuenta_id=%s AND provider_id=%s
                    AND estado=%s ORDER BY occurred_at DESC LIMIT 1""",
                    (fila["cuenta_id"], fila["provider_id"], fila["delivery"]),
                ).fetchone()
        return fila | {"acuse": acuse}

    @staticmethod
    def peticion(fila: dict) -> ResultadoRecordatorio:
        """Lo que se le cuenta a EX de la fila tomada: el resultado, su código y cuándo pasó."""
        acuse = fila.get("acuse")
        codigo = None
        if fila["nuevo"] == "RECHAZADO":
            if fila["envio_estado"] == "RECHAZADO":
                codigo = fila["envio_motivo"] or "rechazado"
            else:
                errores = ((acuse or {}).get("payload") or {}).get("errors") or [{}]
                codigo = str(errores[0].get("code") or "failed") if isinstance(errores[0], dict) else "failed"
        en = acuse["occurred_at"] if acuse and fila["envio_estado"] != "RECHAZADO" else ahora()
        return ResultadoRecordatorio(
            recordatorioId=fila["recordatorio_id"],
            resultado=fila["nuevo"],
            codigo=codigo[:100] if codigo else None,
            en=en,
        )

    def _cerrar(self, fila: dict, peticion: ResultadoRecordatorio, error: ErrorDominio | None = None):
        """Contado (o rechazado por EX de forma definitiva): ese resultado no se vuelve a mandar."""
        with self.almacen.conexion() as conn:
            conn.execute(
                """UPDATE recordatorio_ex SET resultado=%s,resultado_codigo=%s,informado_en=now(),
                informar_desde=NULL,intentos=0,ultimo_error=%s,revision=revision+1 WHERE id=%s""",
                (peticion.resultado, peticion.codigo, error.code if error else None, fila["id"]),
            )
            conn.execute(
                "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
                (
                    nuevo_id(),
                    fila["ambito"],
                    "recordatorios-ex",
                    "ex:recordatorio_resultado_rechazado" if error else "ex:recordatorio_resultado",
                    str(fila["id"]),
                    Jsonb(
                        {
                            "recordatorio_id": str(fila["recordatorio_id"]),
                            "resultado": peticion.resultado,
                            "codigo": peticion.codigo,
                        }
                        | ({"reason": error.code, "status": error.status} if error else {})
                    ),
                ),
            )

    def _reintentar(self, fila: dict, error: ErrorDominio):
        intentos = fila["intentos"] + 1
        with self.almacen.conexion() as conn:
            conn.execute(
                """UPDATE recordatorio_ex SET intentos=%s,ultimo_error=%s,
                informar_desde=now()+(%s * interval '1 second'),revision=revision+1 WHERE id=%s""",
                (intentos, error.code, Sincronizacion._demora(intentos), fila["id"]),
            )

    async def una_vez(self) -> bool:
        if self.reloj() < self._reposo_hasta:
            return False
        fila = await asyncio.to_thread(self._tomar)
        if fila is None:
            self._reposo_hasta = self.reloj() + self.REPOSO_S
            return False
        peticion = self.peticion(fila)
        try:
            await self.ex.resultado_recordatorio(peticion)
            await asyncio.to_thread(self._cerrar, fila, peticion)
        except ErrorDominio as error:
            if error.retryable:
                await asyncio.to_thread(self._reintentar, fila, error)
            else:
                logger.warning("recordatorios.resultado_rechazado codigo=%s", error.code)
                await asyncio.to_thread(self._cerrar, fila, peticion, error)
        return True
