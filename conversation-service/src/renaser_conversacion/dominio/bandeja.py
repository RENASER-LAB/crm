"""Bandeja propia; los mensajes manuales se aceptan en el outbox antes de despacharse."""

import base64
import hmac
import json
import re
import unicodedata
from datetime import datetime
from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.atencion import (
    PROPOSITOS,
    auditar,
    cargar_conversacion,
    inicio_ventana_humana,
    sujeto,
    ventana_humana,
)
from renaser_conversacion.dominio.contratos import (
    ConversacionesVigentes,
    MarcasConversacion,
    MensajeListado,
    NoLeidasDeCuenta,
    PermisoDeArchivos,
    ResultadoEnvio,
    ResumenConversacion,
)
from renaser_conversacion.dominio.envio_dudoso import DUDOSO_DESDE
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import rechazar
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.pases import pases

# Importada = traída de Meta, sin ningún mensaje en vivo de la persona y sin que nadie la haya tomado: el bot
# no tiene nada que atender ahí, así que no es «Las atiende el bot» (AUTOMATICA) aunque su estado lo diga.
IMPORTADA = """(c.atencion='AUTOMATICA'
    AND NOT EXISTS(SELECT 1 FROM mensaje v WHERE v.conversacion_id=c.id AND v.direccion='ENTRANTE'
                   AND v.procedencia='VIVO')
    AND EXISTS(SELECT 1 FROM mensaje x WHERE x.conversacion_id=c.id AND x.procedencia='IMPORTADO'))"""


# Sin mayúsculas ni tildes, igual en SQL y en lo que se busca (`_plano`).
def _plano_sql(columna: str) -> str:
    return f"translate(lower(coalesce({columna},'')),'áàâãäéèêëíìîïóòôõöúùûüñç','aaaaaeeeeiiiiooooouuuunc')"


# Desde cuántas letras se mira dentro de los mensajes: con menos coincide casi todo.
MINIMO_EN_MENSAJES = 3
SIN_LEER = "(b.no_leidos>0 OR b.marcada_no_leida)"
# Los chats del filtro, sin contar el estado: de aquí salen la página, `total` y `total_en_todas`.
DESDE = """FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
    LEFT JOIN conversacion_bandeja b ON b.conversacion_id=c.id"""
VISIBLES = """NOT c.equipo AND CASE %(postulantes)s::text WHEN 'solo' THEN c.postulante WHEN 'todos' THEN true
    ELSE NOT c.postulante OR c.atencion IN ('PENDIENTE_HUMANO','TOMADA') END"""
FILTRO_BUSQUEDA = f"""(%(busca)s::text IS NULL
    OR position(%(busca)s in lower(i.interlocutor))>0
    OR position(%(busca)s in {_plano_sql("i.evidencia->>'usuario'")})>0
    OR i.interlocutor=ANY(%(telefonos)s::text[])
    OR (%(letras)s AND position(%(busca)s in {_plano_sql("i.evidencia->>'nombre'")})>0)
    OR (%(en_mensajes)s AND EXISTS(SELECT 1 FROM mensaje t WHERE t.conversacion_id=c.id
        AND position(%(busca)s in {_plano_sql("t.texto")})>0)))"""
FILTRO_LISTA = f"""c.cuenta_id=ANY(%(cuentas)s::uuid[]) AND {VISIBLES} AND {FILTRO_BUSQUEDA}
    AND (%(archivadas)s::boolean IS NULL OR (b.archivada_en IS NOT NULL)=%(archivadas)s)"""
# `AUTOMATICA` en el filtro de estado no incluye las importadas.
FILTRO_ESTADO = f"""(%(state)s::text IS NULL OR c.atencion=%(state)s)
    AND (%(state)s::text IS DISTINCT FROM 'AUTOMATICA' OR NOT {IMPORTADA})
    AND (%(pending)s::boolean IS NULL OR (c.atencion='PENDIENTE_HUMANO')=%(pending)s)
    AND (NOT %(no_leidas)s::boolean OR {SIN_LEER})"""
# Primero las fijadas; después, la que tuvo el último mensaje.
ORDEN = "(b.fijada_en IS NOT NULL, coalesce(b.ultimo_en,c.created_at), c.id)"


def _plano(texto: str) -> str:
    sin_tildes = unicodedata.normalize("NFD", texto.lower())
    return "".join(x for x in sin_tildes if not unicodedata.combining(x))


def _busqueda(search, telefonos):
    """Lo escrito en el buscador. Sin letras es un teléfono, escrito como sea («+51 999-888»); con letras se
    busca en el nombre, el usuario y los mensajes. `telefonos`: los que el CRM sabe que son de ese nombre."""
    texto = _plano(search or "").strip().removeprefix("@")
    letras = any(x.isalpha() for x in texto)
    if not letras:
        texto = re.sub(r"\D", "", texto) or texto
    return {
        "busca": texto or None,
        "letras": letras,
        "en_mensajes": letras and len(texto) >= MINIMO_EN_MENSAJES,
        "telefonos": telefonos or [],
    }


def _mensaje(m):
    return MensajeListado(
        message_id=m["id"],
        sequence=m["secuencia"],
        direction=m["direccion"],
        content=m["contenido"],
        occurred_at=m["occurred_at"],
        source=m["origen"] or "WHATSAPP",
        execution=m["estado"],
        delivery=m["delivery"],
        dudoso_desde=m["dudoso_desde"],
        eco=bool((m["contenido"] or {}).get("eco")),
    )


def _recorte(texto, busca, antes=30, largo=160):
    """El trozo del mensaje donde está lo buscado."""
    if not texto or not busca:
        return None
    en = max(_plano(texto).find(busca) - antes, 0)
    return ("…" if en else "") + " ".join(texto[en : en + largo].split())


def _orden(c):
    """La posición de una fila en `ORDEN`, para seguir desde ahí."""
    return [c["fijada_en"] is not None, (c["ultimo_en"] or c["created_at"]).isoformat(), str(c["id"])]


class Bandeja:
    def __init__(self, almacen):
        self.almacen = almacen
        self._clave_cursor = hmac.digest(
            almacen.settings.meta_app_secret.get_secret_value().encode(), b"bandeja-cursor-v1", "sha256"
        )

    def _cursor(self, contexto, posicion):
        payload = json.dumps({"context": contexto, "position": posicion}, separators=(",", ":")).encode()
        return base64.urlsafe_b64encode(payload + hmac.digest(self._clave_cursor, payload, "sha256")).decode()

    def _posicion(self, cursor, contexto):
        if cursor is None:
            return None
        try:
            raw = base64.b64decode(cursor, altchars=b"-_", validate=True)
            payload, firma = raw[:-32], raw[-32:]
            if not hmac.compare_digest(hmac.digest(self._clave_cursor, payload, "sha256"), firma):
                raise ValueError
            datos = json.loads(payload)
            if datos["context"] != contexto:
                raise ValueError
            return datos["position"]
        except (ValueError, KeyError, TypeError, json.JSONDecodeError):
            raise ErrorDominio("cursor_invalido", "Cursor inválido o de otra consulta", 422) from None

    @staticmethod
    def _cuenta(conn, actor, cuenta_id, scope="chat:read"):
        cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (cuenta_id,)).fetchone()
        if not cuenta:
            raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
        Autenticacion.vigente(conn, actor, scope, cuenta_id, cuenta["ambito"])
        return cuenta

    @staticmethod
    def _usuarios(conn, cuentas):
        """El usuario público (@cuenta) de cada cuenta de red del bot; WhatsApp no tiene."""
        filas = conn.execute(
            "SELECT cuenta_canal_id,usuario FROM portero_cuenta WHERE cuenta_canal_id=ANY(%s::uuid[])",
            (list(cuentas),),
        ).fetchall()
        return {f["cuenta_canal_id"]: f["usuario"] for f in filas if f["usuario"]}

    def cuentas(self, actor):
        with self.almacen.conexion() as conn:
            # Se vuelve a consultar el rol vigente, también en lecturas.
            vigentes = []
            usuarios = self._usuarios(conn, actor["cuentas"])
            for cuenta_id in actor["cuentas"]:
                c = self._cuenta(conn, actor, cuenta_id)
                vigentes.append(
                    {
                        "account_id": c["id"],
                        "ambito": c["ambito"],
                        "proveedor": c["proveedor"],
                        "cuenta_externa": c["cuenta_externa"],
                        "phase": c["fase"],
                        "paused": c["bot_pausado"],
                        "revision": c["revision"],
                        "usuario": usuarios.get(c["id"]),
                    }
                )
            return {"items": vigentes, "next_cursor": None}

    def conversaciones(
        self,
        actor,
        account_id,
        limit=50,
        cursor=None,
        state=None,
        search=None,
        pending=None,
        postulantes="excluir",
        canal=None,
        cuenta_red=None,
        no_leidas=False,
        archivadas=None,
        telefonos=None,
    ):
        """`canal` (spec 014): sin él, solo la cuenta pedida (WhatsApp, como siempre); `todos` o el nombre
        de un canal (`instagram`, `messenger`, `whatsapp`) lista las conversaciones de todas las cuentas del
        mismo ámbito que el actor puede ver. `cuenta_red` acota `canal` a una sola cuenta de red (el selector
        «Cuenta» de la consola). `total` y `total_en_todas` (esta vista y lo mismo sin estado ni `pending`)
        permiten avisar cuántas conversaciones esconde el filtro de estado. `postulantes`: `excluir` (por
        defecto) oculta las de postulantes de EX salvo que esperen a una persona; `solo` muestra únicamente
        esas (spec 007); `todos` no distingue, para buscar a alguien.

        Spec 052: primero las fijadas y después por último mensaje. `no_leidas` deja las que faltan leer;
        `archivadas` es None para no distinguir. `no_leidas_por_cuenta` y `archivadas_total` no dependen del
        estado, la búsqueda ni la cuenta elegida: son los globos de los números y del archivo."""
        if postulantes not in ("excluir", "solo", "todos"):
            raise ErrorDominio("filtro_invalido", "postulantes admite excluir, solo o todos", 422)
        contexto = digest(
            {
                "actor": str(actor["id"]),
                "account": str(account_id),
                "state": state,
                "search": search,
                "pending": pending,
                "postulantes": postulantes,
                "canal": canal,
                "cuenta_red": str(cuenta_red) if cuenta_red else None,
                "no_leidas": no_leidas,
                "archivadas": archivadas,
                "telefonos": telefonos,
                "type": "conversations",
            }
        )
        posicion = self._posicion(cursor, contexto)
        try:
            anterior = None
            if posicion is not None:
                fijada, en, ultimo = posicion
                anterior = (bool(fijada), datetime.fromisoformat(en), UUID(ultimo))
        except (ValueError, TypeError):
            raise ErrorDominio("cursor_invalido", "Cursor inválido", 422) from None
        with self.almacen.conexion() as conn:
            cuenta = self._cuenta(conn, actor, account_id)
            cuentas = [account_id]
            if canal:
                cuentas = []
                for otra in actor["cuentas"]:
                    c = self._cuenta(conn, actor, otra)
                    if c["ambito"] == cuenta["ambito"] and canal in ("todos", c["proveedor"]):
                        cuentas.append(c["id"])
            todas = cuentas
            if cuenta_red:
                if not canal or cuenta_red not in cuentas:
                    raise ErrorDominio(
                        "cuenta_fuera_del_filtro", "Esa cuenta no está entre las de la red elegida", 422
                    )
                cuentas = [cuenta_red]
            usuarios = self._usuarios(conn, cuentas)
            filtro = {
                "cuentas": cuentas,
                "state": state,
                "pending": pending,
                "postulantes": postulantes,
                "no_leidas": no_leidas,
                "archivadas": archivadas,
                **_busqueda(search, telefonos),
            }
            totales = conn.execute(
                f"""SELECT count(*) FILTER (WHERE {FILTRO_ESTADO}) AS vista, count(*) AS todas
                {DESDE} WHERE {FILTRO_LISTA}""",
                filtro,
            ).fetchone()
            rows = conn.execute(
                f"""SELECT c.*,i.interlocutor,i.evidencia->>'usuario' AS usuario,
                i.evidencia->>'nombre' AS nombre,{IMPORTADA} AS importada,a.proveedor,
                b.ultimo_mensaje_id,b.ultimo_en,coalesce(b.no_leidos,0) AS no_leidos,
                coalesce(b.marcada_no_leida,false) AS marcada_no_leida,b.archivada_en,b.fijada_en,
                CASE WHEN %(en_mensajes)s THEN (SELECT t.texto FROM mensaje t WHERE t.conversacion_id=c.id
                    AND position(%(busca)s in {_plano_sql("t.texto")})>0
                    ORDER BY t.secuencia DESC LIMIT 1) END AS coincidencia
                {DESDE} JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE {FILTRO_LISTA} AND {FILTRO_ESTADO}
                AND (NOT %(sigue)s OR {ORDEN}<(%(a_fijada)s::boolean,%(a_en)s::timestamptz,%(a_id)s::uuid))
                ORDER BY {ORDEN} DESC LIMIT %(limite)s""",
                filtro
                | {
                    "sigue": anterior is not None,
                    "a_fijada": anterior[0] if anterior else None,
                    "a_en": anterior[1] if anterior else None,
                    "a_id": anterior[2] if anterior else None,
                    "limite": limit + 1,
                },
            ).fetchall()
            globos = conn.execute(
                f"""SELECT c.cuenta_id,
                count(*) FILTER (WHERE b.archivada_en IS NULL AND {SIN_LEER}) AS no_leidas,
                count(*) FILTER (WHERE b.archivada_en IS NULL AND c.atencion='PENDIENTE_HUMANO') AS esperan,
                count(*) FILTER (WHERE b.archivada_en IS NOT NULL) AS archivadas
                {DESDE} WHERE c.cuenta_id=ANY(%(cuentas)s::uuid[]) AND {VISIBLES} GROUP BY c.cuenta_id""",
                {"cuentas": todas, "postulantes": "excluir"},
            ).fetchall()
            pagina = rows[:limit]
            ultimos = {
                m["id"]: _mensaje(m)
                for m in conn.execute(
                    f"""SELECT m.*,e.origen,e.estado,e.delivery,{DUDOSO_DESDE} FROM mensaje m
                    LEFT JOIN envio e ON e.mensaje_id=m.id WHERE m.id=ANY(%s::uuid[])""",
                    ([c["ultimo_mensaje_id"] for c in pagina if c["ultimo_mensaje_id"]],),
                ).fetchall()
            }
            vistas = pases().vistas(conn, [c["id"] for c in pagina])
            items = [
                ResumenConversacion(
                    conversation_id=c["id"],
                    account_id=c["cuenta_id"],
                    state=c["atencion"],
                    revision=c["revision"],
                    pending=c["atencion"] == "PENDIENTE_HUMANO",
                    window_until=ventana_humana(c),
                    interlocutor=c["interlocutor"],
                    operador_id=c["operador_id"],
                    last_activity=c["ultimo_en"],
                    canal=c["proveedor"] if canal else None,
                    usuario=c["usuario"],
                    cuenta_usuario=usuarios.get(c["cuenta_id"]),
                    nombre=c["nombre"],
                    importada=c["importada"],
                    postulante=c["postulante"],
                    iniciada_por_bot=c["iniciada_por"] is not None,
                    celular_hasta=c["celular_hasta"]
                    if c["celular_hasta"] and c["celular_hasta"] > ahora()
                    else None,
                    pase=vistas.get(c["id"]),
                    ultimo_mensaje=ultimos.get(c["ultimo_mensaje_id"]),
                    no_leidos=c["no_leidos"],
                    marcada_no_leida=c["marcada_no_leida"],
                    archivada=c["archivada_en"] is not None,
                    fijada=c["fijada_en"] is not None,
                    coincidencia=_recorte(c["coincidencia"], filtro["busca"]),
                )
                for c in pagina
            ]
            return {
                "items": items,
                "total": totales["vista"],
                "total_en_todas": totales["todas"],
                "no_leidas_por_cuenta": [
                    NoLeidasDeCuenta(
                        account_id=g["cuenta_id"], no_leidas=g["no_leidas"], esperan=g["esperan"]
                    )
                    for g in globos
                    if g["no_leidas"] or g["esperan"]
                ],
                "archivadas_total": sum(g["archivadas"] for g in globos if g["cuenta_id"] in cuentas),
                "next_cursor": self._cursor(contexto, _orden(pagina[-1])) if len(rows) > limit else None,
            }

    def marcar(self, actor, conversation_id, body):
        """Leída, no leída, archivada o fijada (spec 052): común a todo el equipo. No toca la revisión de la
        conversación ni lo que hace el bot. Repetirla deja lo mismo, así que no lleva Idempotency-Key."""
        with self.almacen.conexion() as conn:
            cargar_conversacion(conn, actor, conversation_id, "chat:assign")
            conn.execute(
                """INSERT INTO conversacion_bandeja(conversacion_id) VALUES(%s)
                ON CONFLICT (conversacion_id) DO NOTHING""",
                (conversation_id,),
            )
            # `hasta`: lo que llegó después de lo que se estaba viendo sigue sin leer. Los no leídos son
            # siempre los últimos, así que nunca suben por marcar una lectura vieja.
            fila = conn.execute(
                """UPDATE conversacion_bandeja b SET
                no_leidos=CASE WHEN %(leida)s::boolean IS TRUE THEN least(b.no_leidos, CASE
                    WHEN %(hasta)s::bigint IS NULL THEN 0 ELSE (SELECT count(*) FROM mensaje m
                        WHERE m.conversacion_id=b.conversacion_id AND m.secuencia>%(hasta)s
                        AND m.direccion='ENTRANTE' AND m.procedencia='VIVO' AND m.tipo<>'reaction') END)
                    ELSE b.no_leidos END,
                marcada_no_leida=coalesce(NOT %(leida)s::boolean, b.marcada_no_leida),
                archivada_en=CASE WHEN %(archivada)s::boolean IS NULL THEN b.archivada_en
                    WHEN %(archivada)s THEN coalesce(b.archivada_en,now()) END,
                fijada_en=CASE WHEN %(archivada)s::boolean IS TRUE THEN NULL
                    WHEN %(fijada)s::boolean IS NULL THEN b.fijada_en
                    WHEN %(fijada)s THEN coalesce(b.fijada_en,now()) END,
                actualizada_por=%(actor)s,updated_at=now()
                WHERE b.conversacion_id=%(id)s RETURNING *""",
                body.model_dump() | {"id": conversation_id, "actor": str(actor["id"])},
            ).fetchone()
            return MarcasConversacion(
                conversation_id=conversation_id,
                no_leidos=fila["no_leidos"],
                marcada_no_leida=fila["marcada_no_leida"],
                archivada=fila["archivada_en"] is not None,
                fijada=fila["fijada_en"] is not None,
            )

    def mensajes(self, actor, conversation_id, limit=100, cursor=None):
        contexto = digest(
            {"actor": str(actor["id"]), "conversation": str(conversation_id), "type": "messages"}
        )
        posicion = self._posicion(cursor, contexto)
        if posicion is not None and (
            not isinstance(posicion, int) or isinstance(posicion, bool) or posicion < 1
        ):
            raise ErrorDominio("cursor_invalido", "Cursor inválido", 422)
        with self.almacen.conexion() as conn:
            cargar_conversacion(conn, actor, conversation_id, "chat:read")
            rows = conn.execute(
                f"""SELECT m.*,e.origen,e.estado,e.delivery,{DUDOSO_DESDE} FROM mensaje m
                LEFT JOIN envio e ON e.mensaje_id=m.id
                WHERE m.conversacion_id=%s AND (%s::bigint IS NULL OR m.secuencia<%s)
                ORDER BY m.secuencia DESC LIMIT %s""",
                (conversation_id, posicion, posicion, limit + 1),
            ).fetchall()
            items = [_mensaje(m) for m in reversed(rows[:limit])]
            return {
                "items": items,
                "next_cursor": self._cursor(contexto, rows[limit - 1]["secuencia"])
                if len(rows) > limit
                else None,
            }

    @staticmethod
    def resultado(row):
        return ResultadoEnvio(
            envio_id=row["id"],
            execution=row["estado"],
            delivery=row["delivery"],
            provider_id=row["provider_id"],
            reason=row["motivo"],
            revision=row["revision"],
        )

    @staticmethod
    def _archivo_libre(conn, c, cuenta, contenido):
        """Un archivo del chat (spec 053) sale una sola vez, aunque llegue con otra clave: solo se repite si
        el envío anterior no salió (RECHAZADO) o WhatsApp confirmó que no llegó. La conversación ya está
        bloqueada, así que dos pedidos a la vez no pasan los dos."""
        archivo_id = getattr(contenido, "archivo_id", None)
        if archivo_id is None:
            return
        if cuenta["proveedor"] != "whatsapp":
            raise ErrorDominio("solo_whatsapp", "Los archivos solo se mandan por WhatsApp", 422)
        if conn.execute(
            """SELECT 1 FROM envio WHERE conversacion_id=%s AND contenido->>'archivo_id'=%s
            AND estado<>'RECHAZADO' AND delivery IS DISTINCT FROM 'failed' LIMIT 1""",
            (c["id"], str(archivo_id)),
        ).fetchone():
            raise ErrorDominio("archivo_ya_enviado", "Ese archivo ya se mandó")

    def permiso_de_archivos(self, actor, conversation_id):
        """Lo que impediría mandar un archivo ahora, para decirlo antes de subirlo (spec 053). No autoriza
        nada: el envío se vuelve a revisar entero."""
        with self.almacen.conexion() as conn:
            c = cargar_conversacion(conn, actor, conversation_id, "chat:send")
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
            hasta = ventana_humana(c)
            motivo = None
            if cuenta["proveedor"] != "whatsapp":
                motivo = "solo_whatsapp"
            elif suprimida(conn, c["ambito"], c["interlocutor"]):
                motivo = "baja_vigente"
            elif hasta is None or hasta <= ahora():
                motivo = "ventana_cerrada"
            return PermisoDeArchivos(permitido=motivo is None, motivo=motivo, window_until=hasta)

    def vigentes(self, actor, ids):
        """Cuáles de esas conversaciones siguen existiendo en el ámbito de quien pregunta, las vea o no. El
        CRM borra los archivos de las que ya no están; perder el acceso a una cuenta no es haberla borrado."""
        if "chat:read" not in actor["scopes"]:
            raise ErrorDominio("sin_permiso", "Sin permiso para esta acción", 403)
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                "SELECT id FROM conversacion WHERE ambito=%s AND id=ANY(%s::uuid[])", (actor["ambito"], ids)
            ).fetchall()
        return ConversacionesVigentes(vigentes=[f["id"] for f in filas])

    def enviar(self, actor, conversation_id, body, clave):
        if not clave or len(clave) > 256:
            raise ErrorDominio("clave_invalida", "Clave de idempotencia requerida", 422)
        if body.origin != "MANUAL" or body.conversation_id != conversation_id:
            raise ErrorDominio("envio_invalido", "El envío manual debe corresponder a esta conversación", 422)
        if body.content.type == "template" and body.content.header_image is not None:
            # La cabecera con imagen es la entrada QR que emite el CRM; un operador no adjunta bytes.
            raise ErrorDominio("cabecera_solo_crm", "La cabecera con imagen solo la envía el CRM", 422)
        huella = digest(body.model_dump(mode="json"))
        with self.almacen.conexion() as conn:
            c = cargar_conversacion(conn, actor, conversation_id, "chat:send", bloquear=True)
            if c["cuenta_id"] != body.account_id:
                raise ErrorDominio("fuera_de_ambito", "Cuenta no autorizada", 403)
            responsable = c["operador_id"]
            if not responsable or (not actor.get("_servicio") and responsable != actor["id"]):
                raise ErrorDominio("operador_no_responsable", "Primero tome la conversación", 403)
            if actor.get("_servicio"):
                Autenticacion.vigente(conn, {"id": responsable}, "chat:send", c["cuenta_id"], c["ambito"])
            previo = conn.execute(
                "SELECT * FROM envio WHERE ambito=%s AND idempotency_key=%s", (c["ambito"], clave)
            ).fetchone()
            if previo:
                if previo["payload_hash"] != huella or previo["operador_envio"] != responsable:
                    raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
                return self.resultado(previo)
            acreditado = sujeto(conn, c)
            if acreditado is None or acreditado != body.subject_ref:
                raise ErrorDominio("sujeto_no_acreditado", "El sujeto no corresponde al último mensaje", 422)
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
            self._archivo_libre(conn, c, cuenta, body.content)
            aut = conn.execute(
                "SELECT * FROM autorizacion_envio WHERE id=%s FOR SHARE", (body.authorization_ref.id,)
            ).fetchone()
            if (
                not aut
                or aut["evidencia"].get("message_id") != str(acreditado.message_id)
                or aut["evidencia"].get("proposito") not in PROPOSITOS
            ):
                raise ErrorDominio("sin_autorizacion", "Autorización de atención humana requerida", 403)
            if body.valid_until > aut["valid_until"]:
                raise ErrorDominio("vigencia_invalida", "El envío excede la vigencia autorizada", 422)
            suprimido = bool(
                conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s",
                    (c["ambito"], c["interlocutor"]),
                ).fetchone()
            )
            enviados = conn.execute(
                """SELECT count(*) AS n FROM envio WHERE conversacion_id=%s
                AND estado IN ('PENDIENTE','DESPACHANDO','ACEPTADO','INCIERTO') AND origen='MANUAL'
                AND created_at>now()-interval '1 hour'""",
                (c["id"],),
            ).fetchone()["n"]
            contenido = body.content.model_dump(mode="json")
            plantilla = None
            if body.content.type == "template":
                plantilla = conn.execute(
                    """SELECT * FROM plantilla_autorizada WHERE ambito=%s AND cuenta_id=%s
                    AND nombre=%s AND idioma=%s FOR SHARE""",
                    (c["ambito"], c["cuenta_id"], body.content.name, body.content.language),
                ).fetchone()
            razon = rechazar(
                c
                | {
                    "fase": cuenta["fase"],
                    "bot_pausado": cuenta["bot_pausado"],
                    "suprimido": suprimido,
                    "origen": "MANUAL",
                    # La persona escribió hace menos de 24 h (también si fue una importada): el equipo puede
                    # responder. `ultima_entrada` (la del bot) no se toca.
                    "ultima_entrada": inicio_ventana_humana(c),
                    "expected_revision": body.expected_revision,
                    "operador_envio": responsable,
                    "valid_until": body.valid_until,
                    "envios_hora": enviados,
                    "limite": self.almacen.settings.manual_limit,
                    "derivacion": False,
                    "contenido": contenido,
                    "autorizacion_ref": body.authorization_ref.model_dump(mode="json"),
                    "autorizacion_local": aut,
                    "plantilla_local": plantilla,
                },
                ahora(),
            )
            if razon:
                raise ErrorDominio(razon, "Envío rechazado por la política: " + razon)
            if body.content.type == "image":
                medio = conn.execute(
                    """SELECT 1 FROM medio md JOIN mensaje m ON m.id=md.mensaje_id
                    WHERE md.id=%s AND m.conversacion_id=%s AND md.expires_at>now()""",
                    (body.content.private_media_id, c["id"]),
                ).fetchone()
                if not medio:
                    raise ErrorDominio("medio_no_disponible", "Medio privado no disponible", 422)
            message_id, envio_id = nuevo_id(), nuevo_id()
            texto = contenido.get("body", contenido.get("caption", ""))
            conn.execute(
                """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
                contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
                (
                    message_id,
                    c["ambito"],
                    c["cuenta_id"],
                    c["id"],
                    c["secuencia"] + 1,
                    body.content.type,
                    texto,
                    Jsonb(contenido),
                    digest(contenido),
                    ahora(),
                ),
            )
            # La revisión nueva es la que el despachador debe verificar antes de llamar al proveedor.
            conn.execute(
                "UPDATE conversacion SET secuencia=secuencia+1,revision=revision+1 WHERE id=%s", (c["id"],)
            )
            # Un segundo texto del mismo responsable no invalida los textos ya en cola.
            # Solo avanzan los borradores aún ligados al contexto vigente; una nueva entrada,
            # devolución o cierre conserva la invalidación por revisión.
            conn.execute(
                """UPDATE envio SET expected_revision=%s,revision=revision+1
                WHERE conversacion_id=%s AND estado='PENDIENTE' AND origen='MANUAL'
                AND operador_envio=%s AND expected_revision=%s""",
                (c["revision"] + 1, c["id"], responsable, c["revision"]),
            )
            # Instagram y Messenger los envía el portero (tiene el token de la Página); WhatsApp, el bot.
            de_red = cuenta["proveedor"] != "whatsapp"
            row = conn.execute(
                """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,
                payload_hash,origen,contenido,autorizacion,expected_revision,valid_until,operador_envio,
                destino_remoto,contexto)
                VALUES(%s,%s,%s,%s,%s,%s,%s,'MANUAL',%s,%s,%s,%s,%s,%s,%s) RETURNING *""",
                (
                    envio_id,
                    c["ambito"],
                    c["cuenta_id"],
                    c["id"],
                    message_id,
                    clave,
                    huella,
                    Jsonb(contenido),
                    Jsonb(body.authorization_ref.model_dump(mode="json")),
                    c["revision"] + 1,
                    body.valid_until,
                    responsable,
                    "portero" if de_red else None,
                    Jsonb({"ventana": "MENSAJERIA_24H"}) if de_red else None,
                ),
            ).fetchone()
            auditar(
                conn,
                c,
                actor["id"],
                "mensaje:manual",
                {
                    "envio_id": str(envio_id),
                    "message_id": str(message_id),
                    "request_id": str(body.request_id),
                    "correlation_id": str(body.correlation_id),
                    "operador_id": str(responsable),
                    "revision": c["revision"] + 1,
                },
            )
            return self.resultado(row)
