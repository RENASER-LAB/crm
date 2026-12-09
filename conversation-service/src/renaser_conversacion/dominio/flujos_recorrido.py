"""Flujos simples del recorrido (spec 039, R4): disparar, esperar, decidir y enviar.

La definición vigente del recorrido puede traer `flujos` (`contrato_flujos`). Cada flujo nace apagado y,
encendido, se dispara por la frase de entrada de la campaña o por un hecho del CRM (inscripción, pago
confirmado). Su agenda es la misma tabla del seguimiento de la 036, `seguimiento_envio`, con la columna
`flujo`: por eso heredan los mismos candados y reglas por envío (`SeguimientoNoResponde.emitir`).

- Disparar: `disparar` inserta, en la misma transacción del hecho, las filas del tramo inicial del flujo
  (las acciones hasta la primera condición, esperas sumadas). Su clave única (recorrido, ancla, flujo, paso)
  hace que un mismo hecho dispare un flujo una sola vez, aunque corran dos workers o el hecho llegue dos
  veces.
- Decidir: al llegar su hora, la condición «respondió» mira si la persona escribió después del arranque del
  flujo, queda EVALUADO con la rama elegida (`si` o `no`) y recién entonces se programan los pasos de esa
  rama y los que siguen a la condición. La rama no elegida nunca se programa.
- Enviar: cada acción pasa por la política común (baja, cuenta pausada o no activa, atención humana, ventana
  de 24 h, horario y topes del calendario, permiso de campaña para la plantilla). El texto fuera de las 24 h
  queda OMITIDO `ventana_cerrada`; el calendario reprograma el paso.
- Cancelar: la baja, el cierre del recorrido, el pase a una persona y apagar el flujo cancelan lo pendiente.
  A diferencia del seguimiento, que la persona responda NO cancela el flujo: para eso existe la condición.
- Simular: `simular` calcula, sin escribir ni enviar nada, lo que haría el flujo con las dos ramas de cada
  condición.

`ENVIAR_BIENVENIDA` no se ejecuta desde el bot: los archivos de la bienvenida de una campaña los guarda y
envía el CRM, y el bot no tiene cómo pedirlos. El paso queda OMITIDO `bienvenida_no_disponible` (anotado en
el informe)."""

import hashlib
from dataclasses import dataclass
from datetime import datetime, timedelta
from uuid import UUID

from pydantic import ValidationError

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.dominio import recorridos
from renaser_conversacion.dominio.contrato_flujos import FlujoRecorrido
from renaser_conversacion.dominio.contratos import DefinicionRecorrido
from renaser_conversacion.dominio.experimento import elegir_texto
from renaser_conversacion.dominio.gestos import sin_respuesta_sql
from renaser_conversacion.dominio.modelos import ErrorDominio, nuevo_id
from renaser_conversacion.dominio.seguimiento_recorrido import (
    ATRASO_MAXIMO,
    SIN_NOMBRE,
    VENTANA,
    VIGENCIA_PERMISO_CAMPANA,
    Armado,
    Omitir,
    SeguimientoNoResponde,
    poner_nombre,
)
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto

ORIGEN = "FLUJO"
DISPARADORES = ("FRASE_ENTRADA", "INSCRIPCION_CONFIRMADA", "PAGO_CONFIRMADO")
NOMBRE_DE_PRUEBA = "Ana"  # la persona imaginaria de «Simular»
PAGINA = 50


def ancla_de(clave: str) -> UUID:
    """Un id estable (versión 7 en la forma, como pide la columna) para anclar un hecho del CRM: el mismo
    hecho da siempre la misma ancla y, con ella, la misma clave única."""
    b = bytearray(hashlib.sha256(clave.encode()).digest()[:16])
    b[6] = (b[6] & 0x0F) | 0x70
    b[8] = (b[8] & 0x3F) | 0x80
    return UUID(bytes=bytes(b))


def flujos_de(definicion: dict | None) -> list[FlujoRecorrido]:
    """Los flujos válidos de una definición (los que no lo son se ignoran: nunca tumban el worker)."""
    validos = []
    for bruto in (definicion or {}).get("flujos") or []:
        try:
            validos.append(FlujoRecorrido.model_validate(bruto))
        except ValidationError:
            continue
    return validos


# ---- El plan de un flujo (puro) ----------------------------------------------------------------------------
@dataclass(frozen=True)
class Nodo:
    """Una fila de la agenda: su posición aplanada, los minutos desde el arranque del tramo y el paso."""

    paso: int
    minutos: int
    paso_def: object


def posiciones(flujo: FlujoRecorrido) -> dict[int, int]:
    """Posición de cada acción o condición, en el orden de la definición: la condición, su rama `si`, su rama
    `no` y luego lo que sigue. La espera no ocupa fila: suma su tiempo al paso siguiente de su camino."""
    pos: dict[int, int] = {}

    def recorrer(lista):
        for p in lista:
            if p.tipo == "ESPERAR":
                continue
            pos[id(p)] = len(pos)
            if p.tipo == "CONDICION":
                recorrer(p.si)
                recorrer(p.no)

    recorrer(flujo.pasos)
    return pos


def indice_primer_nivel(flujo: FlujoRecorrido, paso) -> int | None:
    """El lugar del paso en `flujo.pasos` (la espera cuenta): el `paso` con que el CRM ubica un experimento.
    En una rama no hay lugar de primer nivel (None): no se mide, y el CRM no deja publicar un A/B ahí."""
    return next((i for i, p in enumerate(flujo.pasos) if p is paso), None)


def tramo(pasos: list, pos: dict[int, int]) -> list[Nodo]:
    """Las filas de una lista de pasos hasta la primera condición inclusive (lo demás espera su decisión)."""
    acumulado, filas = 0, []
    for p in pasos:
        if p.tipo == "ESPERAR":
            acumulado += p.minutos
            continue
        filas.append(Nodo(pos[id(p)], acumulado, p))
        if p.tipo == "CONDICION":
            break
    return filas


def nodo_en(flujo: FlujoRecorrido, paso: int) -> object | None:
    pos = posiciones(flujo)
    return next((p for p in _todos(flujo.pasos) if pos.get(id(p)) == paso), None)


def _todos(pasos: list):
    for p in pasos:
        yield p
        if p.tipo == "CONDICION":
            yield from _todos(p.si)
            yield from _todos(p.no)


def tras_decidir(flujo: FlujoRecorrido, condicion, rama: str) -> list[Nodo]:
    """Lo que se programa al decidir una condición: la rama elegida y lo que sigue en el tronco."""
    indice = next(i for i, p in enumerate(flujo.pasos) if p is condicion)
    elegida = condicion.si if rama == "si" else condicion.no
    return tramo([*elegida, *flujo.pasos[indice + 1 :]], posiciones(flujo))


def descripcion(paso) -> str:
    return {
        "ESPERAR": "Esperar",
        "CONDICION": "¿Respondió?",
        "ENVIAR_TEXTO": "Enviar texto",
        "ENVIAR_PLANTILLA": "Enviar plantilla",
        "ENVIAR_PASO": "Enviar un paso del recorrido",
        "ENVIAR_BIENVENIDA": "Enviar la bienvenida",
        "MARCAR_ETAPA": "Marcar etapa",
    }[paso.tipo]


class FlujosRecorrido:
    def __init__(self, almacen, reloj=None):
        from renaser_conversacion.dominio.modelos import ahora

        self.almacen, self.reloj = almacen, reloj or ahora
        self.base = SeguimientoNoResponde(almacen, self.reloj)

    # ---- definición ----
    @staticmethod
    def definicion(conn, campana_id) -> dict:
        """La definición vigente de la campaña (un texto o un flujo cambiado en el panel llega al siguiente
        paso); si ya no hay vigente, la última versión."""
        v = conn.execute(
            """SELECT definicion FROM recorrido_version WHERE campana_id=%s
            ORDER BY vigente DESC, version DESC LIMIT 1""",
            (campana_id,),
        ).fetchone()
        return v["definicion"] if v else {}

    # ---- disparar ----
    def disparar(
        self,
        conn,
        recorrido_id,
        ambito,
        campana_id,
        disparador: str | None,
        ancla,
        t: datetime,
        *,
        base_en: datetime | None = None,
        prueba: bool = False,
        solo: str | None = None,
    ) -> int:
        """Programa el tramo inicial de cada flujo ENCENDIDO que se dispara con `disparador` (o, para
        «Ejecutar con una persona», solo el flujo `solo`). Devuelve las filas nuevas; el mismo hecho dos veces
        inserta cero."""
        insertados = 0
        for f in flujos_de(self.definicion(conn, campana_id)):
            if not f.activo or (solo is not None and f.id != solo):
                continue
            if solo is None and f.disparador.tipo != disparador:
                continue
            for n in tramo(f.pasos, posiciones(f)):
                insertados += conn.execute(
                    """INSERT INTO seguimiento_envio(id,ambito,recorrido_id,ancla_mensaje_id,flujo,paso,
                    programado_en,base_en,prueba,created_at,updated_at)
                    VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                    ON CONFLICT(recorrido_id,ancla_mensaje_id,flujo,paso) DO NOTHING""",
                    (
                        nuevo_id(),
                        ambito,
                        recorrido_id,
                        ancla,
                        f.id,
                        n.paso,
                        t + timedelta(minutes=n.minutos),
                        base_en or t,
                        prueba,
                        t,
                        t,
                    ),
                ).rowcount
        return insertados

    def disparar_por_hecho(self, conn, rec: dict, estado_nuevo: str, hecho: str | None, t: datetime) -> int:
        """El CRM confirmó una inscripción o un pago: dispara los flujos de ese hecho, una vez por hecho."""
        disparador = {
            "GRATUITO": {"INSCRIPCION": "INSCRIPCION_CONFIRMADA", "CONFIRMACION": "INSCRIPCION_CONFIRMADA"},
            "PAGADO": {"PAGO_CONFIRMADO": "PAGO_CONFIRMADO"},
        }.get(rec["tipo"], {}).get(estado_nuevo)
        if disparador is None or not hecho:
            return 0
        ancla = ancla_de(f"{rec['id']}:{disparador}:{hecho}")
        return self.disparar(conn, rec["id"], rec["ambito"], rec["campana_id"], disparador, ancla, t)

    # ---- una vuelta (cada minuto) ----
    def una_vez(self, limite: int = 20) -> bool:
        """Cancela y envía lo vencido. Devuelve si hizo algo."""
        t = self.reloj()
        with self.almacen.conexion() as conn:
            hubo = self._cancelar(conn, t) > 0
        for sid in self._vencidos(t, limite):
            hubo = self.procesar(sid, t) or hubo
        return hubo

    def _vencidos(self, t: datetime, limite: int) -> list:
        with self.almacen.conexion() as conn:
            return [
                f["id"]
                for f in conn.execute(
                    """SELECT id FROM seguimiento_envio WHERE estado='PENDIENTE' AND flujo<>'seguimiento'
                    AND programado_en<=%s ORDER BY programado_en,id LIMIT %s""",
                    (t, limite),
                ).fetchall()
            ]

    @staticmethod
    def _cancelar(conn, t: datetime, sid=None) -> int:
        """Cancela los pasos pendientes de un flujo cuya persona pidió la baja, cuyo recorrido se cerró, que
        pasó a una persona o cuyo flujo se apagó. Que la persona responda NO cancela (FR-25)."""
        return conn.execute(
            """UPDATE seguimiento_envio s SET estado='CANCELADO',motivo=x.motivo,revision=s.revision+1,
            updated_at=%(t)s
            FROM (SELECT p.id, CASE
                WHEN EXISTS(SELECT 1 FROM supresion b WHERE b.ambito=p.ambito
                    AND b.interlocutor=i.interlocutor) THEN 'baja'
                WHEN NOT r.abierto THEN CASE WHEN r.motivo_cierre='BAJA' THEN 'baja'
                    ELSE 'recorrido_cerrado' END
                WHEN c.atencion<>'AUTOMATICA' THEN 'atencion_humana'
                WHEN NOT EXISTS(SELECT 1 FROM jsonb_array_elements(
                        COALESCE(vv.definicion, rv.definicion)->'flujos') f
                    WHERE f->>'id'=p.flujo AND f->>'activo'='true') THEN 'apagado'
                END AS motivo
              FROM seguimiento_envio p JOIN recorrido r ON r.id=p.recorrido_id
              JOIN recorrido_version rv ON rv.campana_id=r.campana_id AND rv.version=r.version
              LEFT JOIN recorrido_version vv ON vv.campana_id=r.campana_id AND vv.vigente
              JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
              WHERE p.estado='PENDIENTE' AND p.flujo<>'seguimiento'
                AND (%(sid)s::uuid IS NULL OR p.id=%(sid)s::uuid)) x
            WHERE s.id=x.id AND x.motivo IS NOT NULL AND s.estado='PENDIENTE'""",
            {"t": t, "sid": sid},
        ).rowcount

    def procesar(self, sid, t: datetime) -> bool:
        """Toma un paso vencido, lo vuelve a comprobar bajo bloqueo y lo ejecuta (decide, marca o envía)."""
        with self.almacen.conexion() as conn:
            f = conn.execute(
                """SELECT s.ambito,i.interlocutor,c.cuenta_id,c.id AS conversacion_id FROM seguimiento_envio s
                JOIN recorrido r ON r.id=s.recorrido_id JOIN conversacion c ON c.id=r.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id WHERE s.id=%s AND s.flujo<>'seguimiento'""",
                (sid,),
            ).fetchone()
            if f is None:
                return False
            # Orden común: sujeto -> cuenta -> conversación -> paso.
            bloquear_sujeto(conn, f["ambito"], f["interlocutor"])
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (f["cuenta_id"],)
            ).fetchone()
            c = conn.execute(
                """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE c.id=%s FOR UPDATE OF c""",
                (f["conversacion_id"],),
            ).fetchone()
            s = conn.execute(
                "SELECT * FROM seguimiento_envio WHERE id=%s AND estado='PENDIENTE' FOR UPDATE SKIP LOCKED",
                (sid,),
            ).fetchone()
            if s is None or s["programado_en"] > t:
                return False  # otro worker lo tomó, o ya no toca todavía
            if self._cancelar(conn, t, sid):
                return True
            r = conn.execute("SELECT * FROM recorrido WHERE id=%s", (s["recorrido_id"],)).fetchone()
            flujo = next(
                (x for x in flujos_de(self.definicion(conn, r["campana_id"])) if x.id == s["flujo"]), None
            )
            nodo = nodo_en(flujo, s["paso"]) if flujo else None
            if nodo is None:
                self.base._cerrar(conn, s, "CANCELADO", "paso_inexistente", t)
                return True
            try:
                if nodo.tipo == "CONDICION":
                    self._decidir(conn, s, flujo, nodo, c, t)
                elif nodo.tipo == "MARCAR_ETAPA":
                    self._marcar_etapa(conn, s, r, nodo, t)
                else:
                    if t - s["programado_en"] > ATRASO_MAXIMO:
                        raise Omitir("atrasado")
                    self._enviar(conn, s, r, flujo, nodo, c, cuenta, t)
            except Omitir as o:
                self.base._cerrar(conn, s, "OMITIDO", str(o), t)
            return True

    # ---- decidir ----
    def _decidir(self, conn, s: dict, flujo: FlujoRecorrido, condicion, c: dict, t: datetime) -> None:
        """«Respondió» = un mensaje ENTRANTE posterior al arranque del flujo (D-08), a la hora del paso. Una
        reacción o un sticker no es una respuesta."""
        respondio = conn.execute(
            """SELECT 1 FROM mensaje m WHERE m.conversacion_id=%s AND m.direccion='ENTRANTE'
            AND m.occurred_at>%s AND NOT """
            + sin_respuesta_sql("m")
            + " LIMIT 1",
            (c["id"], s["base_en"] or s["created_at"]),
        ).fetchone()
        rama = "si" if respondio else "no"
        conn.execute(
            """UPDATE seguimiento_envio SET estado='EVALUADO',motivo=%s,revision=revision+1,updated_at=%s
            WHERE id=%s""",
            (rama, t, s["id"]),
        )
        for n in tras_decidir(flujo, condicion, rama):
            conn.execute(
                """INSERT INTO seguimiento_envio(id,ambito,recorrido_id,ancla_mensaje_id,flujo,paso,
                programado_en,base_en,prueba,created_at,updated_at)
                    VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                ON CONFLICT(recorrido_id,ancla_mensaje_id,flujo,paso) DO NOTHING""",
                (
                    nuevo_id(),
                    s["ambito"],
                    s["recorrido_id"],
                    s["ancla_mensaje_id"],
                    s["flujo"],
                    n.paso,
                    s["programado_en"] + timedelta(minutes=n.minutos),
                    s["base_en"],
                    s["prueba"],
                    t,
                    t,
                ),
            )

    # ---- acciones ----
    def _marcar_etapa(self, conn, s: dict, r: dict, paso, t: datetime) -> None:
        """Mueve el estado del recorrido solo hacia adelante y nunca a un estado duro (eso lo fija el CRM)."""
        tipo = conn.execute(
            "SELECT tipo FROM recorrido_version WHERE campana_id=%s AND version=%s",
            (r["campana_id"], r["version"]),
        ).fetchone()["tipo"]
        nuevo = recorridos.estado_por_paso(tipo, r["estado_canonico"], paso.etapa)
        if nuevo != r["estado_canonico"]:
            conn.execute(
                """UPDATE recorrido SET estado_canonico=%s,ultima_accion='FLUJO',revision=revision+1,
                actualizado_en=now() WHERE id=%s""",
                (nuevo, r["id"]),
            )
            recorridos.Recorridos.registrar(
                conn, r["id"], "ESTADO", de=r["paso"], a=r["paso"], accion=f"flujo:{s['flujo']}"
            )
        motivo = (
            f"etapa:{nuevo}" if nuevo != r["estado_canonico"] else f"etapa_sin_cambio:{r['estado_canonico']}"
        )
        conn.execute(
            """UPDATE seguimiento_envio SET estado='EVALUADO',motivo=%s,revision=revision+1,updated_at=%s
            WHERE id=%s""",
            (motivo, t, s["id"]),
        )

    def _enviar(
        self, conn, s: dict, r: dict, flujo: FlujoRecorrido, paso, c: dict, cuenta: dict, t: datetime
    ) -> None:
        if paso.tipo == "ENVIAR_BIENVENIDA":
            raise Omitir("bienvenida_no_disponible")
        armado = self._armar(conn, s, r, flujo, paso, c, cuenta, t)
        salio = self.base.emitir(
            conn,
            s,
            c,
            cuenta,
            r,
            armado,
            t,
            origen=ORIGEN,
            clave=f"flujo:{s['flujo']}:{s['recorrido_id']}:{s['ancla_mensaje_id']}:{s['paso']}",
            accion="envio:flujo",
        )
        if salio and paso.tipo == "ENVIAR_PASO":
            self._mover_a_paso(conn, r, paso.paso, s)

    @staticmethod
    def _mover_a_paso(conn, r: dict, paso_id: str, s: dict) -> None:
        """El paso enviado trae sus botones: el recorrido queda ahí para que la respuesta cuadre."""
        v = conn.execute(
            "SELECT definicion FROM recorrido_version WHERE campana_id=%s AND version=%s",
            (r["campana_id"], r["version"]),
        ).fetchone()
        definicion = DefinicionRecorrido.model_validate(v["definicion"])
        destino = definicion.paso(paso_id)
        if destino is None or destino.alcanza_por_hecho:
            return
        estado = recorridos.estado_por_paso(definicion.tipo, r["estado_canonico"], destino.estado)
        conn.execute(
            """UPDATE recorrido SET paso=%s,estado_canonico=%s,ultima_accion='FLUJO',revision=revision+1,
            actualizado_en=now() WHERE id=%s AND abierto""",
            (destino.id, estado, r["id"]),
        )
        recorridos.Recorridos.registrar(
            conn, r["id"], "PASO", de=r["paso"], a=destino.id, accion=f"flujo:{s['flujo']}"
        )

    def _armar(self, conn, s: dict, r: dict, flujo: FlujoRecorrido, paso, c: dict, cuenta: dict, t: datetime):
        """(contenido, plantilla local, permiso nuevo) de una acción que envía. `Omitir` si no puede salir."""
        datos = recorridos.datos_de_campana(publicaciones(conn, s["ambito"]), r["campana_id"])
        if datos is None:
            raise Omitir("campana_no_publicada")
        nombre = SeguimientoNoResponde._nombre(conn, r, c)
        ventana = c["ultima_entrada"] is not None and c["ultima_entrada"] + VENTANA > t
        entrante = SeguimientoNoResponde._ultima_entrada(conn, c)
        if paso.tipo == "ENVIAR_PLANTILLA":
            return self._plantilla(conn, s, paso.plantilla, datos, nombre, entrante, cuenta, t)
        if not ventana:
            raise Omitir("ventana_cerrada")  # jamás un texto libre ni botones fuera de las 24 h (R7)
        ab = None
        if paso.tipo == "ENVIAR_TEXTO":
            semilla = f"flujo:{s['flujo']}:{r['id']}:{s['paso']}:{c['interlocutor']}"
            primer_nivel = indice_primer_nivel(flujo, paso)
            lugar = (str(r["campana_id"]), s["flujo"], str(primer_nivel))
            medir = paso.ab and primer_nivel is not None
            elegido, ab = elegir_texto(paso.variantes, medir, semilla, lugar, c["interlocutor"])
            texto = recorridos.llenar(poner_nombre(elegido, nombre), datos)
            if texto is None or len(texto) > 1024:
                raise Omitir("sin_dato")
            contenido = {"type": "text", "body": texto}
        else:  # ENVIAR_PASO
            v = conn.execute(
                "SELECT definicion FROM recorrido_version WHERE campana_id=%s AND version=%s",
                (r["campana_id"], r["version"]),
            ).fetchone()
            destino = DefinicionRecorrido.model_validate(v["definicion"]).paso(paso.paso)
            if destino is None:
                raise Omitir("paso_inexistente")
            propuesta = recorridos.mensaje_de_paso(destino, r["campana_id"], r["version"], datos)
            if propuesta is None:
                raise Omitir("sin_dato")
            interactivo = getattr(propuesta, "contenido", None)
            contenido = (
                interactivo.model_dump(mode="json", exclude_none=True)
                if interactivo is not None
                else {"type": "text", "body": propuesta.respuesta}
            )
        return Armado(
            contenido,
            None,
            {
                "finalidad": "SERVICIO",
                "valid_until": c["ultima_entrada"] + VENTANA,
                "evidencia": {
                    "message_id": str(entrante["id"]),
                    "origen": "WHATSAPP",
                    "proposito": "flujo_recorrido",
                },
            },
            ab,
        )

    @staticmethod
    def _plantilla(conn, s: dict, nombre_plantilla: str, datos: dict, nombre: str, entrante, cuenta: dict, t):
        plantilla = conn.execute(
            """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s AND nombre=%s
            AND estado='APROBADA' ORDER BY (idioma='es') DESC, created_at DESC LIMIT 1 FOR SHARE""",
            (s["ambito"], cuenta["id"], nombre_plantilla),
        ).fetchone()
        if plantilla is None:
            raise Omitir("plantilla_no_aprobada")
        valores = {"1": nombre or SIN_NOMBRE, "2": datos.get("evento"), "3": datos.get("fecha")}
        if any(valores.get(k) is None for k in plantilla["variables"]):
            raise Omitir("variables_plantilla_invalidas")
        if entrante is None:
            raise Omitir("nunca_escribio")
        contenido = {
            "type": "template",
            "name": plantilla["nombre"],
            "language": plantilla["idioma"],
            "variables": {k: valores[k] for k in plantilla["variables"]},
        }
        permiso = {
            "finalidad": "CAMPANA",
            "valid_until": t + VIGENCIA_PERMISO_CAMPANA,
            "evidencia": {
                "texto": "La persona escribió al número y recibe el flujo de la campaña",
                "version": "flujo-v1",
                "origen": "ESCRIBIO_AL_NUMERO",
                "mensaje_id": str(entrante["id"]),
                "ultima_entrada": entrante["occurred_at"].isoformat(),
                "plantilla": nombre_plantilla,
            },
        }
        return contenido, plantilla, permiso

    # ---- panel: simular, ejecutar y ver ----
    def _flujo_de_campana(self, conn, campana_id, flujo_id: str):
        v = conn.execute(
            """SELECT ambito,definicion FROM recorrido_version WHERE campana_id=%s
            ORDER BY vigente DESC, version DESC LIMIT 1""",
            (campana_id,),
        ).fetchone()
        if v is None:
            raise ErrorDominio("recorrido_no_encontrado", "La campaña no tiene recorrido", 404)
        flujo = next((x for x in flujos_de(v["definicion"]) if x.id == flujo_id), None)
        if flujo is None:
            raise ErrorDominio("flujo_no_encontrado", "El flujo no existe en el recorrido vigente", 404)
        return v["ambito"], flujo

    def ambito_de(self, campana_id) -> str:
        with self.almacen.conexion() as conn:
            v = conn.execute(
                "SELECT ambito FROM recorrido_version WHERE campana_id=%s LIMIT 1", (campana_id,)
            ).fetchone()
        if v is None:
            raise ErrorDominio("recorrido_no_encontrado", "La campaña no tiene recorrido", 404)
        return v["ambito"]

    def simular(self, campana_id, flujo_id: str) -> dict:
        """Lo que haría el flujo con una persona imaginaria que acaba de escribir, sin escribir ni enviar
        nada. Muestra las dos ramas de cada condición y, en cada paso, si saldría o por qué se omitiría."""
        with self.almacen.conexion() as conn:
            ambito, flujo = self._flujo_de_campana(conn, campana_id, flujo_id)
            datos = recorridos.datos_de_campana(publicaciones(conn, ambito), campana_id)
            v = conn.execute(
                """SELECT definicion FROM recorrido_version WHERE campana_id=%s
                ORDER BY vigente DESC, version DESC LIMIT 1""",
                (campana_id,),
            ).fetchone()
            aprobadas = {
                f["nombre"]
                for f in conn.execute(
                    "SELECT nombre FROM plantilla_autorizada WHERE ambito=%s AND estado='APROBADA'", (ambito,)
                ).fetchall()
            }
        definicion = DefinicionRecorrido.model_validate(v["definicion"])
        pos = posiciones(flujo)
        pasos_ids = {p.id: p for p in definicion.pasos}
        filas: list[dict] = []

        def resultado(paso, minutos: int, rama: str | None) -> dict:
            fila = {
                "paso": pos[id(paso)],
                "tipo": paso.tipo,
                "rama": rama,
                "en_minutos": minutos,
                "descripcion": descripcion(paso),
                "resumen": None,
                "estado": "SALDRIA",
                "motivo": None,
            }
            if paso.tipo == "CONDICION":
                fila["resumen"] = "Mira si la persona escribió después del arranque del flujo"
                return fila
            if paso.tipo == "MARCAR_ETAPA":
                fila["resumen"] = f"Marcaría la etapa {paso.etapa}"
                return fila
            motivo = None
            if paso.tipo == "ENVIAR_BIENVENIDA":
                motivo = "bienvenida_no_disponible"
            elif datos is None:
                motivo = "campana_no_publicada"
            elif paso.tipo == "ENVIAR_PLANTILLA":
                fila["resumen"] = paso.plantilla
                if paso.plantilla not in aprobadas:
                    motivo = "plantilla_no_aprobada"
            else:
                # Un texto o un paso con botones solo salen dentro de las 24 h de que la persona escribió.
                if rama != "si" and minutos > 24 * 60:
                    motivo = "ventana_cerrada"
                if paso.tipo == "ENVIAR_TEXTO":
                    texto = recorridos.llenar(poner_nombre(paso.variantes[0], NOMBRE_DE_PRUEBA), datos)
                    fila["resumen"] = texto
                    if texto is None or len(texto) > 1024:
                        motivo = motivo or "sin_dato"
                else:
                    destino = pasos_ids.get(paso.paso)
                    mensaje = (
                        recorridos.mensaje_de_paso(destino, campana_id, 0, datos)
                        if destino is not None and destino.mensaje.texto is not None
                        else None
                    )
                    fila["resumen"] = mensaje.respuesta if mensaje else None
                    if mensaje is None:
                        motivo = motivo or "sin_dato"
            if motivo:
                fila["estado"], fila["motivo"] = "OMITIDO", motivo
            return fila

        def recorrer(nodos: list[Nodo], desde: int, rama: str | None) -> None:
            for n in nodos:
                fila = resultado(n.paso_def, desde + n.minutos, rama)
                filas.append(fila)
                if n.paso_def.tipo == "CONDICION":
                    for r in ("si", "no"):
                        recorrer(tras_decidir(flujo, n.paso_def, r), desde + n.minutos, r)

        recorrer(tramo(flujo.pasos, pos), 0, None)
        return {"flujo": flujo.id, "nombre": flujo.nombre, "activo": flujo.activo, "pasos": filas}

    def personas(self, campana_id) -> dict:
        """Las personas con recorrido ABIERTO en la campaña, para elegir a quién ejecutar un flujo de prueba.
        El teléfono va enmascarado; el nombre es el que la persona dio al bot, si lo dio."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT r.id,r.datos,i.interlocutor,i.evidencia->>'nombre' AS nombre_canal
                FROM recorrido r JOIN conversacion c ON c.id=r.conversacion_id
                JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE r.campana_id=%s AND r.abierto ORDER BY r.actualizado_en DESC LIMIT 200""",
                (campana_id,),
            ).fetchall()
        return {
            "items": [
                {
                    "recorrido_id": f["id"],
                    "nombre": (f["datos"] or {}).get("nombre") or f["nombre_canal"],
                    "telefono_enmascarado": enmascarar(f["interlocutor"]),
                }
                for f in filas
            ]
        }

    def ejecutar(self, campana_id, flujo_id: str, recorrido_id, clave: str | None) -> dict:
        """«Ejecutar con una persona del recorrido»: programa el flujo de verdad para esa persona. Solo si el
        flujo está activo en la versión vigente y el recorrido de la persona sigue abierto."""
        t = self.reloj()
        with self.almacen.conexion() as conn:
            ambito, flujo = self._flujo_de_campana(conn, campana_id, flujo_id)
            if not flujo.activo:
                raise ErrorDominio("flujo_apagado", "El flujo está apagado: enciéndelo para ejecutarlo", 409)
            r = conn.execute(
                "SELECT * FROM recorrido WHERE id=%s AND campana_id=%s", (recorrido_id, campana_id)
            ).fetchone()
            if r is None:
                raise ErrorDominio(
                    "recorrido_no_encontrado", "Esa persona no tiene recorrido en la campaña", 404
                )
            if not r["abierto"]:
                raise ErrorDominio("recorrido_cerrado", "El recorrido de esa persona ya está cerrado", 409)
            ancla = ancla_de(f"prueba:{recorrido_id}:{flujo_id}:{clave}") if clave else nuevo_id()
            filas = self.disparar(
                conn, r["id"], ambito, campana_id, None, ancla, t, prueba=True, solo=flujo_id
            )
        return {"filas": filas}

    def ejecuciones(self, campana_id, flujo_id: str, pagina: int = 1) -> dict:
        """Los pasos del flujo por persona (teléfono enmascarado), del más reciente al más antiguo."""
        with self.almacen.conexion() as conn:
            _, flujo = self._flujo_de_campana(conn, campana_id, flujo_id)
            filas = conn.execute(
                """SELECT s.recorrido_id,s.paso,s.estado,s.motivo,s.programado_en,s.prueba,i.interlocutor
                FROM seguimiento_envio s JOIN recorrido r ON r.id=s.recorrido_id
                JOIN conversacion c ON c.id=r.conversacion_id JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE r.campana_id=%s AND s.flujo=%s
                ORDER BY s.programado_en DESC, s.paso DESC, s.id LIMIT %s OFFSET %s""",
                (campana_id, flujo_id, PAGINA + 1, (max(pagina, 1) - 1) * PAGINA),
            ).fetchall()
        pos = posiciones(flujo)
        por_paso = {pos[id(p)]: p for p in _todos(flujo.pasos) if id(p) in pos}
        return {
            "items": [
                {
                    "recorrido_id": f["recorrido_id"],
                    "persona": enmascarar(f["interlocutor"]),
                    "paso": f["paso"],
                    "descripcion": descripcion(por_paso[f["paso"]])
                    if f["paso"] in por_paso
                    else "Paso retirado",
                    "estado": f["estado"],
                    "motivo": f["motivo"],
                    "hora": f["programado_en"],
                    "prueba": f["prueba"],
                }
                for f in filas[:PAGINA]
            ],
            "siguiente": pagina + 1 if len(filas) > PAGINA else None,
        }


def enmascarar(telefono: str) -> str:
    """Nunca el teléfono completo: el código de país y las dos últimas cifras bastan para reconocerlo."""
    return f"{telefono[:2]}{'*' * max(len(telefono) - 4, 3)}{telefono[-2:]}"
