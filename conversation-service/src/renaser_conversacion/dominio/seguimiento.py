"""Tareas de seguimiento propias: un reintento nunca duplica la tarea ni su cambio de estado."""

from datetime import datetime
from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.atencion import auditar, cargar_conversacion
from renaser_conversacion.dominio.bandeja import Bandeja
from renaser_conversacion.dominio.contratos import Seguimiento, SeguimientoCambio, SeguimientoNuevo
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import Autenticacion

ABIERTOS = frozenset({"PENDIENTE", "ASIGNADA"})
TRANSICIONES = {
    "PENDIENTE": frozenset({"PENDIENTE", "ASIGNADA", "CANCELADA"}),
    "ASIGNADA": frozenset({"PENDIENTE", "ASIGNADA", "RESUELTA", "CANCELADA"}),
}


def _seguimiento(t) -> Seguimiento:
    return Seguimiento(
        id=t["id"],
        source_operation_id=t["source_operation_id"],
        conversation_id=t["conversacion_id"],
        responsable=t["responsable"],
        vencimiento=t["vencimiento"],
        evidencia=t["evidencia"]["texto"],
        estado=t["estado"],
        revision=t["revision"],
    )


def _clave(clave: str):
    if not clave or len(clave) > 256:
        raise ErrorDominio("clave_invalida", "Clave de idempotencia requerida", 422)


class Seguimientos:
    def __init__(self, almacen):
        self.almacen = almacen
        self.paginas = Bandeja(almacen)

    @staticmethod
    def _responsable(conn, c, responsable: UUID):
        try:
            Autenticacion.vigente(conn, {"id": responsable}, "followup:write", c["cuenta_id"], c["ambito"])
        except ErrorDominio:
            raise ErrorDominio(
                "responsable_no_habilitado", "El responsable no puede atender seguimientos de la cuenta", 422
            ) from None

    @staticmethod
    def _repetido(conn, principal, ambito, clave, huella):
        previo = conn.execute(
            "SELECT * FROM comando_seguimiento WHERE ambito=%s AND clave=%s", (ambito, clave)
        ).fetchone()
        if not previo:
            return None
        if previo["payload_hash"] != huella or previo["actor"] != str(principal["id"]):
            raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
        return Seguimiento.model_validate(previo["resultado"])

    @staticmethod
    def _registrar(conn, principal, c, tarea_id, clave, huella, result: Seguimiento, accion, datos):
        nuevo = conn.execute(
            """INSERT INTO comando_seguimiento(id,ambito,tarea_id,actor,clave,payload_hash,resultado)
            VALUES(%s,%s,%s,%s,%s,%s,%s) ON CONFLICT(ambito,clave) DO NOTHING RETURNING id""",
            (
                nuevo_id(),
                c["ambito"],
                tarea_id,
                str(principal["id"]),
                clave,
                huella,
                Jsonb(result.model_dump(mode="json")),
            ),
        ).fetchone()
        if not nuevo:
            # La misma clave llegó por otra conversación: no comparte lock y no es el mismo comando.
            raise ErrorDominio("idempotencia_conflicto", "Clave ya usada por otra petición")
        auditar(conn, c, principal["id"], accion, datos)

    def crear(self, principal: dict, body: SeguimientoNuevo, clave: str) -> Seguimiento:
        _clave(clave)
        cuerpo = body.model_dump(mode="json")
        huella = digest({"accion": "CREAR", "body": cuerpo})
        with self.almacen.conexion() as conn:
            c = cargar_conversacion(conn, principal, body.conversation_id, "followup:write", bloquear=True)
            repetido = self._repetido(conn, principal, c["ambito"], clave, huella)
            if repetido:
                return repetido
            existente = conn.execute(
                "SELECT * FROM tarea_seguimiento WHERE ambito=%s AND source_operation_id=%s",
                (c["ambito"], body.source_operation_id),
            ).fetchone()
            if existente is None:
                if body.vencimiento <= ahora():
                    raise ErrorDominio("vencimiento_invalido", "El vencimiento debe ser futuro", 422)
                if conn.execute(
                    "SELECT 1 FROM supresion WHERE ambito=%s AND interlocutor=%s",
                    (c["ambito"], c["interlocutor"]),
                ).fetchone():
                    raise ErrorDominio("sujeto_suprimido", "La persona pidió la baja; no se crea seguimiento")
                if body.responsable is not None:
                    self._responsable(conn, c, body.responsable)
                existente = (
                    conn.execute(
                        """INSERT INTO tarea_seguimiento(id,ambito,conversacion_id,contacto_crm,
                    source_operation_id,responsable,vencimiento,estado,evidencia,payload_hash,actor)
                    VALUES(%s,%s,%s,NULL,%s,%s,%s,%s,%s,%s,%s)
                    ON CONFLICT(ambito,source_operation_id) DO NOTHING RETURNING *""",
                        (
                            nuevo_id(),
                            c["ambito"],
                            c["id"],
                            body.source_operation_id,
                            body.responsable,
                            body.vencimiento,
                            "ASIGNADA" if body.responsable else "PENDIENTE",
                            Jsonb({"texto": body.evidencia, "actor": str(principal["id"])}),
                            digest(cuerpo),
                            str(principal["id"]),
                        ),
                    ).fetchone()
                    or conn.execute(
                        "SELECT * FROM tarea_seguimiento WHERE ambito=%s AND source_operation_id=%s",
                        (c["ambito"], body.source_operation_id),
                    ).fetchone()
                )
            # Reintento de la misma operación origen con otra clave: misma tarea, nunca una segunda.
            if existente["payload_hash"] != digest(cuerpo):
                raise ErrorDominio("idempotencia_conflicto", "La operación origen ya creó otra tarea")
            result = _seguimiento(existente)
            self._registrar(
                conn,
                principal,
                c,
                existente["id"],
                clave,
                huella,
                result,
                "seguimiento:crear",
                {
                    "tarea_id": str(existente["id"]),
                    "source_operation_id": str(body.source_operation_id),
                    "estado": result.estado,
                    "responsable": str(result.responsable) if result.responsable else None,
                    "revision": result.revision,
                },
            )
            return result

    def cambiar(self, principal: dict, tarea_id: UUID, body: SeguimientoCambio, clave: str) -> Seguimiento:
        _clave(clave)
        huella = digest({"accion": "CAMBIAR", "tarea": str(tarea_id), "body": body.model_dump(mode="json")})
        with self.almacen.conexion() as conn:
            t = conn.execute("SELECT * FROM tarea_seguimiento WHERE id=%s", (tarea_id,)).fetchone()
            if not t:
                raise ErrorDominio("seguimiento_no_disponible", "Seguimiento no disponible", 404)
            c = cargar_conversacion(conn, principal, t["conversacion_id"], "followup:write", bloquear=True)
            repetido = self._repetido(conn, principal, c["ambito"], clave, huella)
            if repetido:
                return repetido
            t = conn.execute("SELECT * FROM tarea_seguimiento WHERE id=%s FOR UPDATE", (tarea_id,)).fetchone()
            if t["revision"] != body.expected_revision:
                raise ErrorDominio("revision_obsoleta", "El seguimiento cambió; actualice la lista")
            if t["estado"] not in ABIERTOS:
                raise ErrorDominio("seguimiento_cerrado", "El seguimiento ya está resuelto o cancelado")
            if body.estado not in TRANSICIONES[t["estado"]]:
                raise ErrorDominio(
                    "transicion_invalida", "Primero asigne el seguimiento a un responsable", 422
                )
            if body.estado == "PENDIENTE" and body.responsable is not None:
                raise ErrorDominio("responsable_invalido", "Un pendiente no tiene responsable", 422)
            if body.estado == "ASIGNADA":
                if body.responsable is None:
                    raise ErrorDominio("responsable_requerido", "Asignar exige responsable", 422)
                if body.responsable != t["responsable"]:
                    self._responsable(conn, c, body.responsable)
            if body.estado in ("RESUELTA", "CANCELADA"):
                if body.responsable != t["responsable"] or body.vencimiento != t["vencimiento"]:
                    raise ErrorDominio(
                        "cierre_con_cambios", "Al cerrar no se cambia responsable ni vencimiento", 422
                    )
                if (
                    body.estado == "RESUELTA"
                    and not principal.get("_servicio")
                    and principal["id"] != t["responsable"]
                ):
                    raise ErrorDominio(
                        "responsable_ajeno", "Solo el responsable resuelve el seguimiento", 403
                    )
            elif body.vencimiento != t["vencimiento"] and body.vencimiento <= ahora():
                raise ErrorDominio("vencimiento_invalido", "El vencimiento debe ser futuro", 422)
            actualizado = conn.execute(
                """UPDATE tarea_seguimiento SET estado=%s,responsable=%s,vencimiento=%s,revision=revision+1
                WHERE id=%s RETURNING *""",
                (body.estado, body.responsable, body.vencimiento, tarea_id),
            ).fetchone()
            result = _seguimiento(actualizado)
            self._registrar(
                conn,
                principal,
                c,
                tarea_id,
                clave,
                huella,
                result,
                "seguimiento:" + body.estado.lower(),
                {
                    "tarea_id": str(tarea_id),
                    "anterior": t["estado"],
                    "estado": body.estado,
                    "responsable": str(body.responsable) if body.responsable else None,
                    "revision": result.revision,
                },
            )
            return result

    def listar(
        self,
        principal: dict,
        account_id: UUID,
        limit: int = 50,
        cursor: str | None = None,
        conversation_id: UUID | None = None,
        abiertos: bool = False,
    ) -> dict:
        """`conversation_id` y `abiertos` (spec 011, R4) filtran; el cursor queda ligado a esos filtros."""
        filtros = {"conversation": str(conversation_id) if conversation_id else None, "abiertos": abiertos}
        contexto = digest(
            {"actor": str(principal["id"]), "account": str(account_id), "type": "followups"}
            | ({"filtros": filtros} if conversation_id or abiertos else {})
        )
        posicion = self.paginas._posicion(cursor, contexto)
        anterior = None
        if posicion is not None:
            try:
                vence, ident = posicion
                anterior = (datetime.fromisoformat(vence), UUID(ident))
            except (ValueError, TypeError):
                raise ErrorDominio("cursor_invalido", "Cursor inválido", 422) from None
        with self.almacen.conexion() as conn:
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (account_id,)).fetchone()
            if not cuenta:
                raise ErrorDominio("cuenta_no_disponible", "Cuenta no disponible", 404)
            Autenticacion.vigente(conn, principal, "followup:read", account_id, cuenta["ambito"])
            rows = conn.execute(
                """SELECT t.* FROM tarea_seguimiento t JOIN conversacion c ON c.id=t.conversacion_id
                WHERE c.cuenta_id=%s AND t.ambito=%s
                AND (%s::uuid IS NULL OR t.conversacion_id=%s::uuid)
                AND (NOT %s OR t.estado IN ('PENDIENTE','ASIGNADA'))
                AND (%s::timestamptz IS NULL OR (t.vencimiento,t.id)>(%s::timestamptz,%s::uuid))
                ORDER BY t.vencimiento,t.id LIMIT %s""",
                (
                    account_id,
                    cuenta["ambito"],
                    conversation_id,
                    conversation_id,
                    abiertos,
                    anterior and anterior[0],
                    anterior and anterior[0],
                    anterior and anterior[1],
                    limit + 1,
                ),
            ).fetchall()
            ultimo = rows[limit - 1] if len(rows) > limit else None
            return {
                "items": [_seguimiento(t) for t in rows[:limit]],
                "next_cursor": self.paginas._cursor(
                    contexto, [ultimo["vencimiento"].isoformat(), str(ultimo["id"])]
                )
                if ultimo
                else None,
            }
