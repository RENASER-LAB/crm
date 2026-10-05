"""Conocimiento publicado: cada cambio o retirada es una revisión nueva, aprobada y deduplicada."""

from psycopg import errors
from psycopg.types.json import Jsonb
from pydantic import ValidationError

from renaser_conversacion.dominio.contratos import Publicacion, ResultadoAplicacion, SobreIntegracion
from renaser_conversacion.dominio.modelos import ErrorDominio, digest, nuevo_id

TIPO = "conocimiento.publicado"


def vigente_en_ambito(conn, principal: dict, scope: str, ambito: str) -> dict:
    """Revalida bajo lock la credencial o sesión para permisos de ámbito, no de una cuenta."""
    if principal.get("_servicio"):
        actual = conn.execute(
            """SELECT id,ambito,scopes FROM credencial_servicio
            WHERE id=%s AND NOT revocada AND expires_at>now() FOR SHARE""",
            (principal["id"],),
        ).fetchone()
    else:
        actual = conn.execute(
            "SELECT id,ambito,login,scopes FROM operador WHERE id=%s AND activo FOR SHARE",
            (principal["id"],),
        ).fetchone()
        if actual and principal.get("_sesion_hash"):
            sesion = conn.execute(
                """SELECT 1 FROM sesion WHERE token_hash=%s AND operador_id=%s
                AND NOT revocada AND expires_at>now() FOR SHARE""",
                (principal["_sesion_hash"], principal["id"]),
            ).fetchone()
            if not sesion:
                actual = None
    if not actual:
        raise ErrorDominio("acceso_revocado", "Acceso revocado o expirado", 401)
    if scope not in actual["scopes"] or actual["ambito"] != ambito:
        raise ErrorDominio("fuera_de_ambito", "Permiso o ámbito no autorizados", 403)
    return actual


class Publicaciones:
    def __init__(self, almacen):
        self.almacen = almacen

    @staticmethod
    def _validar(sobre: SobreIntegracion, clave: str) -> Publicacion:
        if clave != str(sobre.event_id):
            raise ErrorDominio("clave_invalida", "Idempotency-Key debe ser el event_id del sobre", 422)
        try:
            publicacion = Publicacion.model_validate(sobre.payload)
        except ValidationError:
            raise ErrorDominio("publicacion_invalida", "Publicación fuera de contrato", 422) from None
        if (
            sobre.type != TIPO
            or sobre.entity_type != "publicacion"
            or sobre.entity_version != publicacion.revision
            or sobre.origin != publicacion.source
        ):
            raise ErrorDominio("publicacion_invalida", "Tipo, fuente o revisión del sobre no coinciden", 422)
        return publicacion

    def ingresar(self, principal: dict, sobre: SobreIntegracion, clave: str) -> ResultadoAplicacion:
        publicacion = self._validar(sobre, clave)
        huella = digest(sobre.model_dump(mode="json"))
        with self.almacen.conexion() as conn:
            actual = vigente_en_ambito(conn, principal, "knowledge:publish", sobre.ambito)
            # Una sesión aprueba en nombre propio; el servicio acredita la aprobación de su fuente.
            if not principal.get("_servicio") and publicacion.approved_by != actual["login"]:
                raise ErrorDominio("aprobacion_ajena", "La aprobación debe ser del operador autenticado", 403)
            conn.execute(
                "SELECT pg_advisory_xact_lock(hashtextextended(%s,0))",
                ("|".join(("publicacion", sobre.ambito, publicacion.source, publicacion.external_entity)),),
            )
            previo = conn.execute(
                "SELECT * FROM evento_recibido WHERE ambito=%s AND event_id=%s",
                (sobre.ambito, sobre.event_id),
            ).fetchone()
            if previo:
                if previo["envelope_hash"] != huella:
                    raise ErrorDominio("idempotencia_conflicto", "Mismo evento con contenido distinto")
                return ResultadoAplicacion.model_validate(previo["resultado"])
            estado, motivo = self._aplicar(conn, principal, sobre, publicacion)
            resultado = ResultadoAplicacion(
                event_id=sobre.event_id, estado=estado, revision=publicacion.revision, reason=motivo
            )
            try:
                with conn.transaction():
                    conn.execute(
                        """INSERT INTO evento_recibido(id,ambito,event_id,tipo,origen,actor,
                        envelope_hash,resultado) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
                        (
                            nuevo_id(),
                            sobre.ambito,
                            sobre.event_id,
                            sobre.type,
                            sobre.origin,
                            str(principal["id"]),
                            huella,
                            Jsonb(resultado.model_dump(mode="json")),
                        ),
                    )
            except errors.UniqueViolation:
                # Mismo event_id para otra entidad: no comparte lock y no puede ser el mismo sobre.
                raise ErrorDominio("idempotencia_conflicto", "Mismo evento con contenido distinto") from None
            conn.execute(
                "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
                (
                    nuevo_id(),
                    sobre.ambito,
                    str(principal["id"]),
                    "publicacion:" + ("retirar" if publicacion.retired else "publicar"),
                    f"{publicacion.source}/{publicacion.external_entity}",
                    Jsonb(
                        {
                            "event_id": str(sobre.event_id),
                            "revision": publicacion.revision,
                            "estado": estado,
                            "reason": motivo,
                            "approved_by": publicacion.approved_by,
                        }
                    ),
                ),
            )
            return resultado

    @staticmethod
    def _aplicar(conn, principal, sobre, publicacion: Publicacion) -> tuple[str, str | None]:
        contenido_hash = digest(publicacion.model_dump(mode="json"))
        filas = conn.execute(
            """SELECT revision,retirada,entidad_id,contenido_hash FROM publicacion
            WHERE ambito=%s AND fuente=%s AND entidad_externa=%s ORDER BY revision DESC""",
            (sobre.ambito, publicacion.source, publicacion.external_entity),
        ).fetchall()
        if any(f["entidad_id"] is not None and f["entidad_id"] != sobre.entity_id for f in filas):
            return "CONFLICTO", "entidad_distinta"
        ultima = filas[0] if filas else None
        if ultima and ultima["revision"] > publicacion.revision:
            # Una revisión anterior nunca reemplaza a la vigente ni revive una retirada.
            return "RECHAZADO", "publicacion_retirada" if ultima["retirada"] else "revision_anterior"
        if ultima and ultima["revision"] == publicacion.revision:
            if ultima["contenido_hash"] == contenido_hash:
                return "APLICADO", "duplicado"
            return "CONFLICTO", "revision_distinta"
        conn.execute(
            """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,published_at,
            valid_until,retirada,approved_by,event_id,entidad_id,actor,contenido_hash)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
            (
                nuevo_id(),
                sobre.ambito,
                publicacion.source,
                publicacion.external_entity,
                publicacion.revision,
                Jsonb(publicacion.content.model_dump(mode="json")),
                publicacion.published_at,
                publicacion.valid_until,
                publicacion.retired,
                publicacion.approved_by,
                sobre.event_id,
                sobre.entity_id,
                str(principal["id"]),
                contenido_hash,
            ),
        )
        return "APLICADO", None
