"""Lo que el CRM hace con las capturas de pago del bot (spec 042, R22): listar, bajar la imagen y resolver.

El bot no valida: solo registra lo que el CRM le dice. Quien confirma el pago es el CRM, con la pasarela
(A-07); aquí se cierra la captura, se borra la imagen y la conversación sigue su camino. Todo es idempotente:
resolver dos veces lo mismo deja el mismo estado; cambiar de idea es un conflicto.
"""

from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.captura_pago import CAPTURA_RECHAZADA, texto_editable
from renaser_conversacion.dominio.contratos import CapturaPendiente, ResultadoCaptura
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.pases import PasesPostgres, pases
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto
from renaser_conversacion.infraestructura.responsables import ResponsablesPublicados

SCOPE = "crm:capturas"
LIMITE = 100


def _exigir_credencial_del_crm(principal: dict) -> None:
    if not principal.get("_servicio"):
        raise ErrorDominio("credencial_servicio_requerida", "Ruta exclusiva del CRM", 403)
    if SCOPE not in principal["scopes"]:
        raise ErrorDominio("fuera_de_ambito", "Permiso o cuenta no autorizados", 403)


def _primer_nombre(nombre: str | None) -> str | None:
    return (nombre or "").strip().split(" ")[0][:80] or None


class RevisionDeCapturas:
    def __init__(self, almacen, privado=None):
        self.almacen, self.privado = almacen, privado

    def listar(self, principal: dict, estado: str) -> list[CapturaPendiente]:
        _exigir_credencial_del_crm(principal)
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT r.*,m.mime,(m.clave_privada IS NOT NULL) AS tiene_imagen
                FROM pago_captura_revision r LEFT JOIN medio m ON m.id=r.medio_id
                WHERE r.estado=%s AND r.cuenta_id=ANY(%s::uuid[]) AND r.ambito=%s
                ORDER BY r.creada_en LIMIT %s""",
                (estado, principal["cuentas"], principal["ambito"], LIMITE),
            ).fetchall()
            return [
                CapturaPendiente(
                    capture_id=f["id"],
                    conversation_id=f["conversacion_id"],
                    account_id=f["cuenta_id"],
                    estado=f["estado"],
                    creada_en=f["creada_en"],
                    registro_id=f["registro_id"],
                    campana_id=f["campana_id"],
                    nombre=_primer_nombre(PasesPostgres.nombre_de(conn, f["conversacion_id"])),
                    tiene_imagen=f["tiene_imagen"] or False,
                    mime=f["mime"] if f["tiene_imagen"] else None,
                )
                for f in filas
            ]

    def archivo(self, principal: dict, captura_id) -> tuple[bytes, str]:
        _exigir_credencial_del_crm(principal)
        with self.almacen.conexion() as conn:
            f = self._captura(conn, principal, captura_id)
            medio = conn.execute(
                "SELECT clave_privada,mime FROM medio WHERE id=%s", (f["medio_id"],)
            ).fetchone()
        if not (medio and medio["clave_privada"] and self.privado):
            raise ErrorDominio("captura_sin_imagen", "La captura no tiene imagen guardada", 404)
        return self.privado.leer(medio["clave_privada"]), medio["mime"] or "application/octet-stream"

    def resolver(self, principal: dict, captura_id, estado: str, por: str, nota: str | None, clave: str):
        _exigir_credencial_del_crm(principal)
        if not clave or len(clave) > 256:
            raise ErrorDominio("clave_invalida", "Clave de idempotencia requerida", 422)
        with self.almacen.conexion() as conn:
            f = self._captura(conn, principal, captura_id)
            c = conn.execute(
                """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE c.id=%s""",
                (f["conversacion_id"],),
            ).fetchone()
            # Orden común: sujeto -> cuenta -> conversación -> captura.
            bloquear_sujeto(conn, c["ambito"], c["interlocutor"])
            conn.execute("SELECT 1 FROM cuenta_canal WHERE id=%s FOR UPDATE", (c["cuenta_id"],))
            c = conn.execute(
                """SELECT c.*,i.interlocutor FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
                WHERE c.id=%s FOR UPDATE OF c""",
                (c["id"],),
            ).fetchone()
            f = conn.execute(
                "SELECT * FROM pago_captura_revision WHERE id=%s FOR UPDATE", (captura_id,)
            ).fetchone()
            if f["estado"] != "PENDIENTE":
                return self._repetida(f, estado)
            f = conn.execute(
                """UPDATE pago_captura_revision SET estado=%s,resuelta_en=now(),resuelta_por=%s,nota=%s
                WHERE id=%s RETURNING *""",
                (estado, por, nota, captura_id),
            ).fetchone()
            self._borrar_imagen(conn, f)
            if estado == "VALIDADA":
                self._validada(conn, c, por)
            else:
                self._rechazada(conn, c)
            auditar(conn, c, por, "captura:" + estado.lower(), {"captura": str(captura_id)})
            return self._resultado(f)

    @staticmethod
    def _captura(conn, principal: dict, captura_id) -> dict:
        f = conn.execute("SELECT * FROM pago_captura_revision WHERE id=%s", (captura_id,)).fetchone()
        if not f:
            raise ErrorDominio("captura_no_disponible", "Captura no disponible", 404)
        Autenticacion.vigente(conn, principal, SCOPE, f["cuenta_id"], f["ambito"])
        return f

    @staticmethod
    def _resultado(f: dict) -> ResultadoCaptura:
        return ResultadoCaptura(
            capture_id=f["id"],
            estado=f["estado"],
            resuelta_en=f["resuelta_en"],
            resuelta_por=f["resuelta_por"],
        )

    def _repetida(self, f: dict, estado: str) -> ResultadoCaptura:
        if f["estado"] != estado:
            raise ErrorDominio("captura_ya_resuelta", f"La captura ya está {f['estado'].lower()}", 409)
        return self._resultado(f)

    def _borrar_imagen(self, conn, f: dict) -> None:
        """Al resolver, la imagen se borra: ya no hace falta y es un dato personal."""
        medio = conn.execute(
            """UPDATE medio SET clave_privada=NULL,eliminado_at=now(),revision=revision+1
            WHERE id=%s AND clave_privada IS NOT NULL RETURNING (SELECT m.clave_privada FROM medio m
            WHERE m.id=%s) AS clave""",
            (f["medio_id"], f["medio_id"]),
        ).fetchone()
        if medio and medio["clave"] and self.privado:
            self.privado.eliminar(medio["clave"])

    @staticmethod
    def _validada(conn, c: dict, por: str) -> None:
        """El pago está validado: el pase se cierra y, si nadie tomó la conversación, vuelve al bot, que avisa
        «¡Tu pago llegó!» y manda el acceso."""
        if c["atencion"] == "PENDIENTE_HUMANO" and c["operador_id"] is None:
            conn.execute(
                "UPDATE conversacion SET atencion='AUTOMATICA',revision=revision+1 WHERE id=%s", (c["id"],)
            )
        pases().cerrar(conn, c, por)

    @staticmethod
    def _rechazada(conn, c: dict) -> None:
        """Se le pide otra captura o los datos del pago (dentro de las 24 h); el pase sigue abierto."""
        from renaser_conversacion.dominio.vinculo_red import suprimida
        from renaser_conversacion.workers.pagos import Pagos

        if c["ultima_entrada"] is None or suprimida(conn, c["ambito"], c["interlocutor"]):
            return
        if (ahora() - c["ultima_entrada"]).total_seconds() > 24 * 3600:
            return  # sin ventana no hay texto libre
        cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (c["cuenta_id"],)).fetchone()
        texto = texto_editable(
            ResponsablesPublicados.marca_de(conn, cuenta), "captura_rechazada", CAPTURA_RECHAZADA
        )
        Pagos._encolar(
            conn,
            c | {"conversacion_id": c["id"]},
            {"type": "text", "body": texto},
            "captura-rechazada",
            "captura_rechazada",
            derivacion=True,
        )
