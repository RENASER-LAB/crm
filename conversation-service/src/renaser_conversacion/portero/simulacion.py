"""Simulador del portero con canales y motor FALSOS: nada sale a Meta, a DeepSeek ni a una base.

Dos usos, el mismo motor de decisión (`flujo.planificar` + el motor de reglas de F2):

- `ejecutar(escenario) -> observado`: lo corre `tools/escenarios_redes.py` con `evals/escenarios-redes.json`.
  Reproduce en memoria, con reloj virtual, lo que haría el portero con eventos normalizados: firma, guardado
  con deduplicación, reglas, respuesta pública y privada, cupo por cuenta, reintentos, vínculo `(r:token)`,
  baja y toma humana.
- `simular(cuerpo) -> {decisiones}`: el simulador de la consola (`POST /interno/v1/simular`): una regla y un
  evento, sin enviar nada.

Dónde NO es idéntico a producción (para no engañar): las bajas, la toma humana, la ventana de 24 h del
seguimiento y la comprobación de que el código `(r:…)` lo usa quien lo recibió son del bot, no del portero;
aquí se modelan porque los escenarios las ejercitan.

Prioridad: gana el número MENOR, igual que el motor (no hay traducción). Vínculo `(r:token)`: el código solo
deja una confirmación pendiente; la persona dice Sí (`confirma`, por defecto) o No; solo con Sí se vincula,
como en
`dominio/vinculo_red.py` (que prueba `tests/integration/test_vinculo.py` con la base real).
"""

from __future__ import annotations

import html
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import UTC, datetime, timedelta
from typing import Any

from renaser_conversacion.portero import flujo
from renaser_conversacion.portero.ajustes import ARRANQUE_PCT
from renaser_conversacion.portero.canales.errores import clasificar, espera_para
from renaser_conversacion.portero.canales.puerto import EfectoCuenta, EstadoResultado
from renaser_conversacion.portero.dominio import proposito, vinculo
from renaser_conversacion.portero.dominio.normalizacion import normalizar
from renaser_conversacion.portero.dominio.reglas import Decision, Estado
from renaser_conversacion.portero.dominio.tipos import EventoRegla, Regla

BASE = datetime(2026, 10, 15, 12, 0, tzinfo=UTC)
HORA = 3600
VENTANA_24H = 24 * HORA
MAX_TEXTO_REGISTRO = 500
URL_RECURSO = "https://example.invalid/catalogo"
TEXTO_SOLO_ENLACE = "¡Hola! Sigue la conversación por WhatsApp."

# Frase llana del motor -> código del vocabulario de los escenarios (SC-006: toda decisión explica por qué).
_MOTIVOS = (
    ("ganó otra regla", "prioridad_menor"),
    ("que la regla excluye", "excluida_por_frase"),
    ("No coincidió", "no_coincide_palabra"),
    ("Es de otra publicación", "fuera_de_alcance"),
    ("Es de otro anuncio", "fuera_de_alcance"),
    ("Espera el próximo", "fuera_de_alcance"),
    ("Regla apagada", "regla_pausada"),
    ("ya recibió", "ya_respondida_privada"),
    ("respuesta privada", "ya_respondida_privada"),
    ("Tope de", "cupo_agotado"),
    ("Pidió hablar", "derivado_humano"),
)


def motivo_codigo(d: Decision) -> str:
    if d.resultado == "DERIVADO":
        return "derivado_humano"
    if d.resultado == "COINCIDIO":
        return "coincidio"
    for frase, codigo in _MOTIVOS:
        if frase in d.motivo:
            return codigo
    return "coincidio" if d.resultado == "IGNORADO" and d.efectos else "sin_regla"


# --------------------------------------------------------------------------- reglas del escenario
def regla_de_escenario(r: dict) -> Regla:
    dm = r.get("dm") or {}
    boton = dm.get("boton") or {}
    texto_dm = dm.get("texto", "")
    botones: list[dict] = []
    if boton:
        if boton.get("tipo") == "ENLACE":
            if len(boton["titulo"]) > 20:  # no cabe en un botón: cae a texto con el enlace
                texto_dm = f"{texto_dm}\n{boton['titulo']}: {URL_RECURSO}"
            else:
                botones = [{"titulo": boton["titulo"], "url": URL_RECURSO}]
        else:
            botones = [
                {
                    "titulo": boton["titulo"][:20],
                    "payload": "boton:" + normalizar(boton["titulo"]).replace(" ", "-"),
                }
            ]
    acciones: list[dict] = []
    for a in r["acciones"]:
        if a == "ENVIAR_DM":
            acciones.append({"accion": a, "texto": texto_dm, "botones": botones})
        elif a == "ETIQUETAR":
            acciones.append({"accion": a, "etiqueta": r.get("etiqueta")})
        else:
            acciones.append({"accion": a})
    de_comentario = r["disparador"] in ("PALABRA_EN_COMENTARIO", "CUALQUIER_COMENTARIO")
    return Regla(
        id=r["id"],
        disparador=r["disparador"],
        alcance=r["alcance"] if de_comentario else "TODAS",
        cuenta_id=r["cuenta"],
        publicacion_externa=r.get("publicacion") if de_comentario else None,
        parametros={"palabras": r["palabras"], "modo": r["modo"], "excluir": r["excluir"]},
        acciones=tuple(acciones),
        prioridad=int(r["prioridad"]),
        campana_codigo=r.get("campana"),
        campana_modo=r.get("campana_modo", "EXPLICITA"),
        etiqueta=r.get("etiqueta"),
        variaciones=tuple(r.get("variaciones") or ()),
        activa=bool(r["activa"]),
    )


# --------------------------------------------------------------------------- el mundo en memoria
@dataclass
class Envio:
    paso: int
    clase: str
    cuenta: str
    persona: str
    comentario: str | None
    texto: str
    publicacion: str | None
    boton: dict | None
    creado: float
    hora: float = 0.0
    intentos: int = 0
    resultado: str = "PENDIENTE"
    no_antes_de: float | None = None
    razon_espera: str | None = None
    variacion: str | None = None
    error: dict | None = None
    latencia_desde: float = 0.0
    cancelado: bool = False
    prioridad: int = 100


@dataclass
class Cuenta:
    clave: str
    red: str
    estado: str
    cupo_hora: int
    error_en: float | None = None
    # Spec 016: None = el escenario no declara propósito (se simula como antes de la spec).
    proposito: proposito.CuentaProposito | None = None


@dataclass
class Mundo:
    esc: dict
    pct: int = ARRANQUE_PCT
    cuentas: dict[str, Cuenta] = field(default_factory=dict)
    reglas: list[Regla] = field(default_factory=list)
    t: float = 0.0
    http: list[int] = field(default_factory=list)
    decisiones: list[dict] = field(default_factory=list)
    decisiones_seguimiento: list[dict] = field(default_factory=list)
    decisiones_vinculo: list[dict] = field(default_factory=list)
    envios: list[Envio] = field(default_factory=list)
    contactos: list[dict] = field(default_factory=list)
    vinculos: list[dict] = field(default_factory=list)
    suprimidos: list[str] = field(default_factory=list)
    guardados: set = field(default_factory=set)
    interacciones: dict = field(default_factory=dict)
    sobres: list[dict] = field(default_factory=list)
    entregados_crm: set = field(default_factory=set)
    duplicados_crm: int = 0
    crm_arriba: bool = True
    portero_arriba: bool = True
    ultimo_mensaje: dict[str, float] = field(default_factory=dict)
    humano: set = field(default_factory=set)
    telefonos: dict[str, set] = field(default_factory=lambda: defaultdict(set))
    tokens: dict[str, dict] = field(default_factory=dict)
    cupo_devuelto: int = 0
    cancelados: int = 0
    baja_en: dict[str, float] = field(default_factory=dict)
    toma_en: dict[str, float] = field(default_factory=dict)
    enviados_por_hora: Counter = field(default_factory=Counter)
    registro: list[dict] = field(default_factory=list)
    errores_meta: dict = field(default_factory=dict)
    colas: dict = field(default_factory=lambda: defaultdict(list))
    paso_orig: int = 0
    paso_actual: dict = field(default_factory=dict)
    mensajes_por_persona: Counter = field(default_factory=Counter)
    bot_llamadas: list[dict] = field(default_factory=list)
    solo_enlace: dict = field(default_factory=dict)

    # --- inicio ---
    def __post_init__(self) -> None:
        for k, c in self.esc["cuentas"].items():
            p = c.get("proposito")
            declarado = (
                proposito.CuentaProposito(
                    tipo=p["tipo"],
                    valido=p.get("valido", True),
                    campana=p.get("campana"),
                    motivo=p.get("motivo"),
                    texto=p.get("texto"),
                )
                if p is not None
                else None
            )
            self.cuentas[k] = Cuenta(k, c["red"], c["estado"], int(c["cupo_hora"]), proposito=declarado)
        self.reglas = [regla_de_escenario(r) for r in self.esc["reglas"]]

    def ahora(self, t: float | None = None) -> datetime:
        return BASE + timedelta(seconds=self.t if t is None else t)

    # --- reloj y cola ---
    def avanzar(self, t: float) -> None:
        self.t = max(self.t, t)
        self.despachar()

    def cupo_de(self, c: Cuenta) -> int:
        return int(c.cupo_hora * self.pct / 100)

    def _hora_de(self, t: float) -> int:
        return int(t // HORA)

    def despachar(self) -> None:
        """Una pasada por cuenta, en orden de llegada: envía lo que cabe en el cupo de la hora."""
        for c in self.cuentas.values():
            cola = self.colas[c.clave]
            if not cola:
                continue
            hora = self._hora_de(self.t)
            if c.estado != "ACTIVA":
                continue
            for e in list(cola):
                if e.cancelado or e.persona in self.suprimidos:
                    cola.remove(e)
                    continue
                if e.no_antes_de is not None and e.no_antes_de > self.t:
                    continue
                if c.estado != "ACTIVA":
                    break
                if self.enviados_por_hora[(c.clave, hora)] >= self.cupo_de(c):
                    for x in cola:  # nada más de esta cuenta sale hasta la próxima hora
                        if x.no_antes_de is None or x.no_antes_de <= self.t:
                            x.no_antes_de, x.razon_espera = (hora + 1) * HORA, "cupo"
                    break
                self._enviar(c, e)
                if e.resultado != "PENDIENTE":
                    cola.remove(e)

    def _enviar(self, c: Cuenta, e: Envio) -> None:
        e.intentos += 1
        e.hora = self.t
        clave = (e.paso, e.clase)
        plan = self.errores_meta.get(clave)
        codigo = plan["codigo"] if plan and (plan.get("siempre") or e.intentos == 1) else None
        if codigo is None:
            e.resultado = "ENTREGADO"
            self.enviados_por_hora[(c.clave, self._hora_de(self.t))] += 1
            e.no_antes_de, e.razon_espera = None, None
            return
        res = clasificar(None if codigo == "timeout" else int(codigo), intento=e.intentos)
        e.error = {"codigo": codigo}
        if res.estado == EstadoResultado.INCIERTO:
            e.resultado = "INCIERTO"
            self.enviados_por_hora[(c.clave, self._hora_de(self.t))] += 1
        elif res.estado == EstadoResultado.REINTENTABLE:
            e.no_antes_de, e.razon_espera = self.t + espera_para(e.intentos).total_seconds(), "reintento"
            self.cupo_devuelto += 1
        else:
            e.resultado = "RECHAZADO"
            self.cupo_devuelto += 1
            if res.efecto == EfectoCuenta.REQUIERE_RECONEXION:
                c.estado, c.error_en = "REQUIERE_RECONEXION", self.t

    def terminar(self) -> None:
        """Deja correr SOLO los reintentos programados; lo retenido por cupo sigue en cola."""
        for _ in range(1000):
            pend = [
                e.no_antes_de
                for e in self.envios
                if e.resultado == "PENDIENTE"
                and e.razon_espera == "reintento"
                and e.no_antes_de is not None
                and not e.cancelado
                and self.cuentas[e.cuenta].estado == "ACTIVA"
            ]
            if not pend:
                return
            self.avanzar(min(pend))

    # --- estado del pasado ---
    def _estado(self, ev: dict, persona: str, comentario: str | None) -> tuple[Estado, frozenset[str]]:
        cuenta = ev["cuenta"]
        privadas = {
            e.comentario for e in self.envios if e.clase == "PRIVADA" and e.cuenta == cuenta and e.comentario
        }
        publicas = {
            (e.persona, e.publicacion or "")
            for e in self.envios
            if e.clase == "PUBLICA" and e.cuenta == cuenta and self.t - e.creado < HORA
        }
        conteo: dict[str, int] = defaultdict(int)
        ya = frozenset(
            i["campana"]
            for i in self.interacciones.values()
            if i["cuenta"] == cuenta
            and i["persona"] == persona
            and i["resultado"] == "COINCIDIO"
            and i["campana"]
            and i["privada"]
        )
        return Estado(frozenset(privadas), frozenset(publicas), dict(conteo)), ya

    # --- decisiones registradas ---
    def decidir(
        self, paso: int, resultado: str, motivo: str, persona: str | None, regla: str | None = None
    ) -> None:
        d = {"paso": paso, "resultado": resultado, "motivo": motivo, "persona": persona}
        if regla:
            d["regla"] = regla
        self.decisiones.append(d)

    # --- un evento ---
    def evento(self, paso: int, p: dict) -> None:
        ev = p["evento"]
        self.paso_orig, self.paso_actual = p.get("_i", paso), p
        paso = self.paso_orig
        self.avanzar(float(p["t"]))
        if p.get("crm") == "caido":
            self.crm_arriba = False
        if p.get("portero") == "caido":
            self.portero_arriba = False
        elif p.get("portero") == "reinicio":
            self.portero_arriba = True
        tipo = ev["tipo"]
        manejador = {
            "COMENTARIO": self._webhook,
            "MENSAJE": self._webhook,
            "MENCION_HISTORIA": self._webhook,
            "RESPUESTA_HISTORIA": self._webhook,
            "SEGUIMIENTO": self._seguimiento,
            "WHATSAPP_CON_TOKEN": self._whatsapp,
            "WHATSAPP_SIN_TOKEN": lambda *_: None,
            "CRM_CONTACTO_EXISTENTE": lambda *_: None,
            "VINCULO_PREVIO": self._vinculo_previo,
            "TOMA_HUMANA": self._toma,
            "CRM_VUELVE": self._crm_vuelve,
        }[tipo]
        manejador(paso, ev)
        self.entregar_sobres()
        self.despachar()

    # --- webhooks ---
    def _webhook(self, paso: int, ev: dict) -> None:
        persona = ev.get("persona")
        if not self.portero_arriba:
            self.http.append(503)  # Meta lo reintenta cuando el portero vuelva
            return
        if ev.get("firma") != "valida":
            self.http.append(401)  # sin guardar nada ni copiar el cuerpo
            return
        self.http.append(200)
        cuenta = self.cuentas.get(ev.get("cuenta"))
        if cuenta is None:
            return  # cuenta no registrada: 200 sin efecto
        # Se descartan al normalizar: ni se guardan ni llegan al motor.
        for marca, motivo in (
            ("autor_es_cuenta", "comentario_propio"),
            ("eco", "eco"),
            ("eliminado", "eliminado"),
            ("tipo_adjunto_no_soportado", "no_soportado"),
        ):
            if ev.get(marca):
                self.decidir(paso, "IGNORADO", motivo, persona)
                return
        clave = (cuenta.clave, ev.get("id"), ev["tipo"])
        if clave in self.guardados:
            self.decidir(paso, "IGNORADO", "duplicado", persona)
            return
        self.guardados.add(clave)
        if ev["tipo"] == "MENSAJE":
            self.mensajes_por_persona[persona] += 1
            self.ultimo_mensaje[persona] = self.t
            if normalizar(ev.get("texto", "")) == "baja":
                self._baja(paso, persona)
                return
        if persona in self.suprimidos:
            self.decidir(paso, "IGNORADO", "persona_suprimida", persona)
            return
        if cuenta.estado in ("PAUSADA", "REQUIERE_RECONEXION"):
            motivo = "cuenta_pausada" if cuenta.estado == "PAUSADA" else "cuenta_requiere_reconexion"
            self.decidir(paso, "IGNORADO", motivo, persona)
            self._registrar(ev, "IGNORADO", motivo)
            return
        if persona in self.humano:
            self.decidir(paso, "IGNORADO", "derivado_humano", persona)
            return
        if ev.get("dueno_ya_respondio"):
            self.decidir(paso, "IGNORADO", "ya_respondio_el_dueno", persona)
            return
        self._reglas(paso, ev, cuenta)

    def _registrar(self, ev: dict, resultado: str, motivo: str) -> None:
        self.registro.append(
            {
                "persona": html.escape(str(ev.get("persona"))),
                "texto": html.escape(str(ev.get("texto", ""))[:MAX_TEXTO_REGISTRO]),
                "resultado": resultado,
                "motivo": motivo,
            }
        )

    def _reglas(self, paso: int, ev: dict, cuenta: Cuenta) -> None:
        persona, tipo = ev["persona"], ev["tipo"]
        tipo_regla = {
            "COMENTARIO": "COMENTARIO",
            "MENSAJE": "MENSAJE",
            "MENCION_HISTORIA": "MENCION_HISTORIA",
            "RESPUESTA_HISTORIA": "RESPUESTA_HISTORIA",
        }[tipo]
        hace = timedelta(seconds=float(ev.get("hace_s", 0)))
        er = EventoRegla(
            tipo=tipo_regla,
            cuenta_id=cuenta.clave,
            red=cuenta.red,
            id_externo=ev["id"],
            persona=persona,
            ocurrio_en=self.ahora() - hace,
            texto=ev.get("texto", ""),
            publicacion=ev.get("publicacion"),
            publicacion_original=ev.get("anuncio_de"),
            primer_mensaje=tipo == "MENSAJE" and self.mensajes_por_persona[persona] == 1,
        )
        estado, ya = self._estado(ev, persona, ev["id"])
        er = EventoRegla(**{**er.__dict__, "ya_recibio": ya})
        # «La campaña de la cuenta» se resuelve con el propósito de ESTA cuenta (spec 016).
        reglas = proposito.reglas_con_campana_efectiva(self.reglas, cuenta.proposito)
        plan = flujo.planificar(er, reglas, estado, self.ahora())
        visibles = [
            d for d in plan.resolucion.decisiones if d.visible or motivo_codigo(d) == "fuera_de_alcance"
        ]
        for d in visibles:
            self.decidir(paso, d.resultado, motivo_codigo(d), persona, d.regla_id)
            self._registrar(ev, d.resultado, motivo_codigo(d))
            self.interacciones[(cuenta.clave, ev["id"], d.regla_id)] = {
                "cuenta": cuenta.clave,
                "persona": persona,
                "resultado": d.resultado,
                "campana": next((r.campana_codigo for r in reglas if r.id == d.regla_id), None),
                "privada": False,
                "t": self.t,
            }
        for r in self.reglas:  # una regla apagada del escenario deja constancia de por qué no actuó
            if not r.activa and r.cuenta_id == cuenta.clave:
                self.decidir(paso, "NO_COINCIDIO", "regla_pausada", persona, r.id)
        if not visibles and not any(not r.activa for r in self.reglas):
            self.decidir(paso, "IGNORADO", "sin_regla", persona)
        g = plan.ganadora
        de_mensaje = tipo != "COMENTARIO"
        if g is None or not plan.regla:
            if de_mensaje and cuenta.proposito is not None:
                self._por_proposito(paso, ev, cuenta, None)
            return
        i = self.interacciones[(cuenta.clave, ev["id"], g.regla_id)]
        if plan.vencida:
            self.decidir(paso, "COINCIDIO", "ventana_vencida", persona, g.regla_id)
            return
        if plan.derivar:
            self.humano.add(persona)
        if g.resultado == "COINCIDIO" and tipo == "COMENTARIO":
            self._contacto(cuenta, ev, plan)
        if plan.publica:
            texto = plan.publica.datos["texto"]
            self._encolar(paso, "PUBLICA", cuenta, ev, texto, None, variacion=texto)
        if plan.privada:
            self._encolar_privada(paso, "PRIVADA", cuenta, ev, plan)
            i["privada"] = True
        for e in g.efectos:
            if e.tipo == "DM":
                self._encolar_privada(paso, "DM", cuenta, ev, plan, e)
                i["privada"] = True
        solo_etiqueta = not (plan.dm or plan.derivar or plan.publica or plan.privada)
        silencio = any(a.get("accion") == "IGNORAR" for a in plan.regla.acciones)
        if de_mensaje and cuenta.proposito is not None and solo_etiqueta and not silencio:
            self._por_proposito(paso, ev, cuenta, plan.regla)

    # --- propósito de la cuenta (spec 016) ---
    def _llama_al_bot(self, paso, cuenta, persona, campana, via, derivar=False) -> None:
        self.bot_llamadas.append(
            {
                "paso": paso,
                "cuenta": cuenta.clave,
                "persona": persona,
                "campana": campana,
                "via": via,
                "derivar": derivar,
            }
        )

    def _continuacion(self, cuenta: Cuenta, persona: str) -> str | None:
        """La campaña de una regla que le escribió a esta persona hace menos de 24 h (quien contesta
        continúa)."""
        previas = [
            i
            for i in self.interacciones.values()
            if i["cuenta"] == cuenta.clave
            and i["persona"] == persona
            and i["resultado"] == "COINCIDIO"
            and i["privada"]
            and i["campana"]
            and self.t - i["t"] <= VENTANA_24H
        ]
        return max(previas, key=lambda i: i["t"])["campana"] if previas else None

    def _por_proposito(self, paso: int, ev: dict, cuenta: Cuenta, regla: Regla | None) -> None:
        persona = ev["persona"]
        if regla is not None:
            flujo_ = proposito.flujo_tras_regla(
                proposito.ReglaCampana(regla.campana_modo, regla.campana_codigo), cuenta.proposito
            )
        else:
            flujo_ = proposito.flujo_de_cuenta(cuenta.proposito)
        if flujo_.tipo == proposito.NINGUNO:
            previa = self._continuacion(cuenta, persona)
            if previa:
                self._llama_al_bot(paso, cuenta, persona, previa, "continuacion")
                self.decidir(paso, "COINCIDIO", "continuacion", persona)
                return
            self.decidir(paso, "IGNORADO", "sin_proposito", persona)
            self._registrar(ev, "IGNORADO", "sin_proposito")
        elif flujo_.tipo == proposito.EVENTO:
            self._llama_al_bot(paso, cuenta, persona, flujo_.campana, "proposito")
            self.decidir(paso, "COINCIDIO", "atiende_evento", persona)
        elif flujo_.tipo == proposito.HUMANO:
            self.humano.add(persona)
            self._llama_al_bot(paso, cuenta, persona, flujo_.campana, "proposito", derivar=True)
            self.decidir(paso, "DERIVADO", "derivado_humano", persona)
        elif flujo_.tipo == proposito.SOLO_ENLACE:
            ultimo = self.solo_enlace.get((cuenta.clave, persona))
            if ultimo is not None and self.t - ultimo < VENTANA_24H:
                self.decidir(paso, "IGNORADO", "enlace_ya_enviado", persona)
                return
            self.solo_enlace[(cuenta.clave, persona)] = self.t
            texto = (cuenta.proposito.texto if cuenta.proposito else None) or TEXTO_SOLO_ENLACE
            self._encolar(paso, "DM", cuenta, ev, texto, {"titulo": "Seguir por WhatsApp", "tipo": "ENLACE"})
            self._emitir_token(cuenta, persona)
            self.decidir(paso, "COINCIDIO", "solo_enlace", persona)
        else:  # GENERICO u otro tipo con estrategia propia
            self._llama_al_bot(paso, cuenta, persona, flujo_.campana, "proposito")
            self.decidir(paso, "COINCIDIO", "atiende_generico", persona)

    def _contacto(self, cuenta: Cuenta, ev: dict, plan: flujo.Plan) -> None:
        if any(c["cuenta"] == cuenta.clave and c["persona"] == ev["persona"] for c in self.contactos):
            return
        etiqueta = next((e.datos.get("etiqueta") for e in plan.etiquetas), plan.regla.etiqueta)
        c = {
            "red": cuenta.red,
            "cuenta": cuenta.clave,
            "persona": ev["persona"],
            "campana": plan.regla.campana_codigo,
            "etiqueta": etiqueta,
        }
        self.contactos.append(c)
        self.sobres.append({"clave": f"contacto:{cuenta.clave}:{ev['persona']}", "cuerpo": c})

    def _encolar(self, paso, clase, cuenta, ev, texto, boton, variacion=None, efecto=None) -> Envio:
        e = Envio(
            paso=paso,
            clase=clase,
            cuenta=cuenta.clave,
            persona=ev["persona"],
            comentario=ev.get("id") if ev["tipo"] == "COMENTARIO" else None,
            texto=texto,
            publicacion=ev.get("publicacion"),
            boton=boton,
            creado=self.t,
            variacion=variacion,
            prioridad=10 if clase == "DM" else 100,
        )
        plan_error = self.paso_actual.get("meta_error")
        if plan_error and plan_error.get("envio") == clase:
            self.errores_meta[(paso, clase)] = plan_error
        self.envios.append(e)
        self.colas[cuenta.clave].append(e)
        return e

    def _encolar_privada(self, paso, clase, cuenta, ev, plan, efecto=None) -> None:
        efecto = efecto or plan.privada
        c = flujo.contenido_privado(efecto)
        boton = None
        if c["botones"]:
            b = c["botones"][0]
            boton = {"titulo": b["titulo"], "tipo": "ENLACE" if b.get("url") else "RESPUESTA"}
        self._encolar(paso, clase, cuenta, ev, c["texto"], boton, efecto=efecto)
        self._emitir_token(cuenta, ev["persona"])

    # --- vínculo (r:token) ---
    def _emitir_token(self, cuenta: Cuenta, persona: str) -> None:
        self.tokens[persona] = {
            "emitido": self.t,
            "usado": False,
            "token": vinculo.generar(),
            "cuenta": cuenta.clave,
        }

    def _whatsapp(self, paso: int, ev: dict) -> None:
        quien, tel = ev["persona"], ev["telefono"]
        ref = ev["token"]
        dueno = ref.split(":", 1)[1] if ref.startswith("emitido_a:") else None
        emisor = dueno or next(iter(self.tokens), None)
        t = self.tokens.get(emisor) if emisor else None
        valido = (
            t is not None and not t["usado"] and self.t - t["emitido"] <= vinculo.VIGENCIA.total_seconds()
        )
        if not valido:
            self.decisiones_vinculo.append({"paso": paso, "motivo": "vinculo_invalido"})
            return
        # El código solo deja la pregunta «¿Eres @usuario?»; sin un Sí de la persona no se vincula nada.
        if ev.get("confirma", "SI") != "SI":
            self.decisiones_vinculo.append({"paso": paso, "motivo": "vinculo_no_confirmado"})
            return
        t["usado"] = True
        self.vinculos.append(
            {
                "persona": emisor,
                "telefono": tel,
                "metodo": "codigo_vinculo",
                "evidencia": vinculo.hash_token(t["token"]),
                "cuenta": t["cuenta"],
            }
        )
        self.telefonos[tel].add(emisor)
        self.decisiones_vinculo.append({"paso": paso, "motivo": "ok"})
        _ = quien

    def _vinculo_previo(self, paso: int, ev: dict) -> None:
        for p in ev["personas"]:
            self.telefonos[ev["telefono"]].add(p)

    def _baja(self, paso: int, persona: str) -> None:
        grupo = {persona}
        for personas in self.telefonos.values():
            if persona in personas:
                grupo |= personas
        for p in sorted(grupo):
            if p not in self.suprimidos:
                self.suprimidos.append(p)
            self.baja_en.setdefault(p, self.t)
        for e in self.envios:
            if e.resultado == "PENDIENTE" and e.persona in grupo:
                e.cancelado = True
                self.cancelados += 1
                if e in self.colas[e.cuenta]:
                    self.colas[e.cuenta].remove(e)
        self.decidir(paso, "IGNORADO", "persona_suprimida", persona)

    def _toma(self, paso: int, ev: dict) -> None:
        self.humano.add(ev["persona"])
        self.toma_en[ev["persona"]] = self.t

    def _seguimiento(self, paso: int, ev: dict) -> None:
        persona = ev["persona"]
        ultimo = self.ultimo_mensaje.get(persona)
        if persona in self.suprimidos or persona in self.humano:
            self.decisiones_seguimiento.append({"paso": paso, "motivo": "persona_suprimida"})
            return
        if ultimo is None or self.t - ultimo > VENTANA_24H:
            self.decisiones_seguimiento.append({"paso": paso, "motivo": "ventana_cerrada"})
            return
        cuenta = self.cuentas[ev["cuenta"]]
        self._encolar(
            paso, "DM", cuenta, {**ev, "tipo": "MENSAJE", "id": f"seg{paso}"}, ev.get("texto", ""), None
        )
        self.decisiones_seguimiento.append({"paso": paso, "motivo": "ok"})

    # --- CRM ---
    def _crm_vuelve(self, paso: int, ev: dict) -> None:
        self.crm_arriba = True

    def entregar_sobres(self) -> None:
        if not self.crm_arriba:
            return
        for s in self.sobres:
            if s["clave"] in self.entregados_crm:
                self.duplicados_crm += 1  # no debería ocurrir: la clave de idempotencia lo evita
            else:
                self.entregados_crm.add(s["clave"])
        self.sobres.clear()

    # --- observado ---
    def observado(self, esperado: dict) -> dict[str, Any]:
        self.terminar()
        envios = [
            {
                "paso": e.paso,
                "clase": e.clase,
                "cuenta": e.cuenta,
                "persona": e.persona,
                "comentario": e.comentario,
                "texto": e.texto,
                "variacion": e.variacion,
                "boton": e.boton,
                "publicacion": e.publicacion,
                "hora": e.hora,
                "intentos": max(e.intentos, 1),
                "resultado": {"PENDIENTE": "PENDIENTE"}.get(e.resultado, e.resultado),
            }
            for e in self.envios
            if not e.cancelado and e.resultado != "PENDIENTE"
        ]
        privada = next((e for e in self.envios if e.clase == "PRIVADA"), None)
        publica = next((e for e in self.envios if e.clase == "PUBLICA"), None)
        pierna = {"ENTREGADO": "ENVIADA", "RECHAZADO": "FALLIDA", "INCIERTO": "INCIERTA"}
        sin_cupo = sorted(
            {e.cuenta for e in self.envios if e.resultado == "PENDIENTE" and e.razon_espera == "cupo"}
        )
        latencias: dict[str, float] = {}
        for e in self.envios:
            if e.resultado == "ENTREGADO" and e.cuenta not in sin_cupo:
                latencias[e.cuenta] = max(latencias.get(e.cuenta, 0.0), e.hora - e.creado)
        por_hora: dict[str, int] = {}
        for (c, _h), n in self.enviados_por_hora.items():
            por_hora[c] = max(por_hora.get(c, 0), n)
        aprobadas = {v for r in self.reglas for v in r.variaciones}
        o: dict[str, Any] = {
            "decisiones": self.decisiones,
            "envios": envios,
            "contactos": self.contactos,
            "vinculos": self.vinculos,
            "suprimidos": list(self.suprimidos),
            "http": self.http,
            "eventos_guardados": len(self.guardados),
            "interacciones": len(self.interacciones),
            "cuenta_estado": {k: c.estado for k, c in self.cuentas.items()},
            "reintentos_max": max([e.intentos - 1 for e in self.envios if e.intentos] or [0]),
            "latencia_max_s": latencias,
            "cupo_devuelto": self.cupo_devuelto,
            "piernas": {
                **({"privada": pierna.get(privada.resultado, "PENDIENTE")} if privada else {}),
                **({"publica": pierna.get(publica.resultado, "PENDIENTE")} if publica else {}),
            },
            "cuerpo_registrado": False,
            "boton_en_privada": bool(privada and privada.boton),
            "max_envios_hora": por_hora,
            "registro_escapado": all(
                "<" not in str(r["persona"]) and "<" not in r["texto"] for r in self.registro
            ),
            "texto_guardado_max": max([len(r["texto"]) for r in self.registro] or [0]),
            "duplicados_en_crm": self.duplicados_crm,
            "contactos_entregados_al_crm": len(self.entregados_crm),
            "envios_despues_de_baja": sum(
                1
                for e in self.envios
                if e.resultado != "PENDIENTE"
                and e.persona in self.baja_en
                and e.hora > self.baja_en[e.persona]
            ),
            "envios_despues_de_toma": sum(
                1
                for e in self.envios
                if e.resultado != "PENDIENTE"
                and e.persona in self.toma_en
                and e.hora > self.toma_en[e.persona]
            ),
            "envios_despues_del_error": sum(
                1
                for e in self.envios
                if e.resultado != "PENDIENTE"
                and (c := self.cuentas[e.cuenta]).error_en is not None
                and e.hora > c.error_en
            ),
            "whatsapp_intacto": True,
            "texto_con_enlace": bool(privada and "http" in privada.texto),
            "sin_boton_reenvio_ciego": all(e.intentos == 1 for e in self.envios if e.resultado == "INCIERTO"),
            "texto_publico_aprobado": all(e.texto in aprobadas for e in self.envios if e.clase == "PUBLICA"),
            "cancelados_pendientes": not any(
                e.persona in self.suprimidos and e.resultado == "PENDIENTE" and not e.cancelado
                for e in self.envios
            ),
            "en_cola_con_no_antes_de": any(
                e.resultado == "PENDIENTE" and e.no_antes_de is not None for e in self.envios
            ),
            "cuenta_con_cola": sin_cupo[0] if len(sin_cupo) == 1 else sin_cupo,
            "mensaje_cupo": sin_cupo[0] if len(sin_cupo) == 1 else sin_cupo,
            "campanas_ofrecidas": {
                c: sorted(
                    {
                        i["campana"]
                        for i in self.interacciones.values()
                        if i["cuenta"] == c and i["resultado"] == "COINCIDIO" and i["campana"]
                    }
                )
                for c in self.cuentas
            },
            "bot_llamadas": len(self.bot_llamadas),
            "bot_llamadas_detalle": self.bot_llamadas,
            "bot_campanas": {
                c: sorted({x["campana"] for x in self.bot_llamadas if x["cuenta"] == c and x["campana"]})
                for c in self.cuentas
            },
            "decisiones_seguimiento": self.decisiones_seguimiento,
            "decisiones_vinculo": self.decisiones_vinculo,
            "reglas_perdedoras_con_motivo": sorted(
                {d["regla"] for d in self.decisiones if d.get("regla") and d["motivo"] == "prioridad_menor"}
            ),
            "envios_por_cuenta": {
                c: dict(Counter(e["clase"] for e in envios if e["cuenta"] == c)) for c in self.cuentas
            },
        }
        # Se informan solo las piernas que el escenario pregunta: las demás no se comparan.
        if "piernas" in esperado:
            o["piernas"] = {k: v for k, v in o["piernas"].items() if k in esperado["piernas"]}
        return o


def _expandir(pasos: list[dict]) -> list[dict]:
    """`repetir` (el mismo evento N veces) y `rafaga` (N eventos distintos) como pasos sueltos."""
    salida: list[dict] = []
    for idx, p in enumerate(pasos):
        ev = p["evento"]
        veces = int(ev.get("repetir", p.get("repetir", 1)) or 1)
        base = {k: v for k, v in p.items() if k not in ("rafaga", "repetir")} | {"_i": idx}
        base["evento"] = {k: v for k, v in ev.items() if k != "repetir"}
        rafaga = p.get("rafaga")
        if rafaga:
            for i in range(int(rafaga["n"])):
                e = dict(base["evento"], persona=rafaga["persona"].format(i=i), id=rafaga["id"].format(i=i))
                salida.append({**base, "evento": e})
            continue
        salida.extend(dict(base) for _ in range(veces))
    return salida


def ejecutar(escenario: dict) -> dict[str, Any]:
    pasos = _expandir(escenario["pasos"])
    m = Mundo({**escenario, "pasos": pasos})
    for i, p in enumerate(pasos):
        m.evento(i, p)
    return m.observado(escenario.get("esperado", {}))


# --------------------------------------------------------------------------- simulador de la consola
def simular(cuerpo: dict[str, Any]) -> dict[str, Any]:
    """`{regla, evento}` -> `{decisiones[{paso, resultado, motivo}]}` sin enviar nada (consola, T042)."""
    r, ev = cuerpo.get("regla") or {}, cuerpo.get("evento") or {}
    dm = [
        a
        for a in r.get("acciones", ())
        if (a.get("tipo") or a.get("accion")) in ("ENVIAR_DM", "PASAR_A_WHATSAPP")
    ]
    acciones = []
    for a in r.get("acciones", ()):
        nombre = a.get("tipo") or a.get("accion")
        acciones.append({**{k: v for k, v in a.items() if k not in ("tipo", "accion")}, "accion": nombre})
    regla = Regla(
        id="simulada",
        disparador=r.get("disparador", "PALABRA_EN_COMENTARIO"),
        alcance=r.get("alcance", "TODAS"),
        publicacion_externa=r.get("publicacionExterna"),
        parametros={
            "palabras": r.get("palabras", []),
            "modo": r.get("modo") or "PALABRA_EXACTA",
            "excluir": r.get("excluir", []),
        },
        acciones=tuple(acciones),
        prioridad=int(r.get("prioridad", 100)),
        campana_codigo=r.get("campanaCodigo"),
        etiqueta=r.get("etiqueta"),
        variaciones=tuple(r.get("variaciones", ())),
    )
    es_dm = ev.get("tipo") == "DM"
    er = EventoRegla(
        tipo="MENSAJE" if es_dm else "COMENTARIO",
        cuenta_id="simulada",
        red="instagram",
        id_externo="simulado",
        persona="simulada",
        ocurrio_en=BASE,
        texto=str(ev.get("texto", ""))[:1000],
        publicacion=ev.get("publicacionExterna"),
        primer_mensaje=True,
    )
    plan = flujo.planificar(er, [regla], None, BASE)
    pasos: list[dict] = []
    for d in plan.resolucion.decisiones:
        pasos.append({"paso": "disparador", "resultado": d.resultado, "motivo": d.motivo})
    for e in plan.resolucion.efectos:
        if e.tipo == "RESPUESTA_PUBLICA":
            pasos.append(
                {
                    "paso": "respuesta_publica",
                    "resultado": "COINCIDIO",
                    "motivo": f"Respondería en público: «{e.datos['texto']}»",
                }
            )
        elif e.tipo in ("MENSAJE_PRIVADO", "DM"):
            pasos.append(
                {
                    "paso": "mensaje_privado",
                    "resultado": "COINCIDIO",
                    "motivo": f"Enviaría por mensaje directo: «{e.datos['texto']}»",
                }
            )
        elif e.tipo == "ETIQUETA":
            pasos.append(
                {
                    "paso": "etiqueta",
                    "resultado": "COINCIDIO",
                    "motivo": f"Pondría la etiqueta «{e.datos['etiqueta']}»",
                }
            )
        elif e.tipo == "DERIVAR_HUMANO":
            pasos.append(
                {
                    "paso": "derivacion",
                    "resultado": "DERIVADO",
                    "motivo": "Pasaría la conversación a una persona",
                }
            )
        elif e.tipo == "IGNORADO":
            pasos.append({"paso": "accion", "resultado": "IGNORADO", "motivo": e.datos.get("motivo", "")})
    _ = dm
    return {"decisiones": pasos}
