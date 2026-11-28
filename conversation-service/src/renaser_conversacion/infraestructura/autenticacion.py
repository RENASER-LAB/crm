import hashlib
import hmac
import secrets
from datetime import timedelta
from uuid import UUID

from argon2 import PasswordHasher
from argon2.exceptions import InvalidHashError, VerificationError

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id

HASHER = PasswordHasher()
DUMMY_HASH = HASHER.hash("usuario-inexistente-ficticio")
SCOPES = frozenset(
    {
        "chat:read",
        "chat:assign",
        "chat:send",
        "channel:send",
        "channel:read",
        "knowledge:publish",
        "policy:write",
        "integration:read",
        "followup:read",
        "followup:write",
        "metrics:read",
        "numeros:admin",
        "crm:capturas",
        "crm:coach",
    }
)


def huella(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


class Autenticacion:
    def __init__(self, almacen):
        self.almacen = almacen

    def validar_alta(self, conn, ambito, scopes, cuentas):
        if not scopes or not set(scopes) <= SCOPES or not cuentas:
            raise ValueError("Se requieren permisos conocidos y cuentas explícitas")
        n = conn.execute(
            "SELECT count(*) AS n FROM cuenta_canal WHERE ambito=%s AND id=ANY(%s::uuid[])", (ambito, cuentas)
        ).fetchone()["n"]
        if n != len(set(cuentas)):
            raise ValueError("Cuenta fuera del ámbito")

    def alta_operador(self, ambito: str, login: str, password: str, scopes: list[str], cuentas: list[UUID]):
        if len(password) < 12 or not login.strip() or len(login) > 100:
            raise ValueError("Login requerido; contraseña de al menos 12 caracteres")
        password_hash = HASHER.hash(password)
        with self.almacen.conexion() as conn:
            self.validar_alta(conn, ambito, scopes, cuentas)
            return conn.execute(
                """INSERT INTO operador(id,ambito,login,password_hash,scopes,cuentas)
                VALUES(%s,%s,%s,%s,%s,%s) RETURNING id,ambito,login,scopes,cuentas""",
                (nuevo_id(), ambito, login.strip().lower(), password_hash, scopes, cuentas),
            ).fetchone()

    def login(self, login: str, password: str, ip: str) -> dict:
        clave = huella(login.strip().lower() + ":" + ip)
        # Confirmar el contador incluso si la contraseña es inválida.
        with self.almacen.conexion() as conn:
            intento = conn.execute(
                """INSERT INTO intento_login(clave,contador,reset_at)
                VALUES(%s,1,now()+interval '15 minutes') ON CONFLICT(clave) DO UPDATE
                SET contador=CASE WHEN intento_login.reset_at<now() THEN 1 ELSE intento_login.contador+1 END,
                reset_at=CASE WHEN intento_login.reset_at<now() THEN now()+interval '15 minutes'
                    ELSE intento_login.reset_at END RETURNING contador""",
                (clave,),
            ).fetchone()
        if intento["contador"] > 5:
            raise ErrorDominio("login_limitado", "Demasiados intentos de acceso", 429)
        with self.almacen.conexion() as conn:
            operador = conn.execute(
                "SELECT * FROM operador WHERE login=%s AND activo", (login.strip().lower(),)
            ).fetchone()
            try:
                HASHER.verify(operador["password_hash"] if operador else DUMMY_HASH, password)
            except (VerificationError, InvalidHashError):
                raise ErrorDominio("acceso_invalido", "Credenciales inválidas", 401) from None
            if not operador:
                raise ErrorDominio("acceso_invalido", "Credenciales inválidas", 401)
            token, csrf = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
            vence = ahora() + timedelta(hours=self.almacen.settings.session_hours)
            conn.execute(
                """INSERT INTO sesion(token_hash,ambito,operador_id,csrf_hash,expires_at)
                VALUES(%s,%s,%s,%s,%s)""",
                (huella(token), operador["ambito"], operador["id"], huella(csrf), vence),
            )
            conn.execute("DELETE FROM intento_login WHERE clave=%s", (clave,))
            return {
                "token": token,
                "csrf_token": csrf,
                "expires_at": vence,
                "operador_id": operador["id"],
                "scopes": operador["scopes"],
            }

    def sesion(self, token: str, csrf: str | None = None) -> dict:
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT o.*,s.csrf_hash FROM sesion s JOIN operador o ON o.id=s.operador_id
                WHERE s.token_hash=%s AND NOT s.revocada AND s.expires_at>now() AND o.activo""",
                (huella(token),),
            ).fetchone()
        if not row:
            raise ErrorDominio("sesion_invalida", "Sesión inválida o expirada", 401)
        if csrf is not None and not hmac.compare_digest(row["csrf_hash"], huella(csrf)):
            raise ErrorDominio("csrf_invalido", "Token CSRF requerido", 403)
        return {k: row[k] for k in ("id", "ambito", "login", "scopes", "cuentas")} | {
            "_sesion_hash": huella(token)
        }

    def logout(self, token: str, csrf: str):
        self.sesion(token, csrf)
        with self.almacen.conexion() as conn:
            conn.execute("UPDATE sesion SET revocada=true WHERE token_hash=%s", (huella(token),))

    def revocar_operador(self, operador_id: UUID):
        with self.almacen.conexion() as conn:
            conn.execute("UPDATE operador SET activo=false,revision=revision+1 WHERE id=%s", (operador_id,))
            conn.execute("UPDATE sesion SET revocada=true WHERE operador_id=%s", (operador_id,))

    def roles(self, operador_id: UUID, scopes: list[str], cuentas: list[UUID]):
        with self.almacen.conexion() as conn:
            operador = conn.execute(
                "SELECT ambito FROM operador WHERE id=%s FOR UPDATE", (operador_id,)
            ).fetchone()
            if not operador:
                raise ValueError("Operador inexistente")
            self.validar_alta(conn, operador["ambito"], scopes, cuentas)
            conn.execute(
                "UPDATE operador SET scopes=%s,cuentas=%s,revision=revision+1 WHERE id=%s",
                (scopes, cuentas, operador_id),
            )
            conn.execute("UPDATE sesion SET revocada=true WHERE operador_id=%s", (operador_id,))

    def alta_servicio(self, ambito: str, scopes: list[str], cuentas: list[UUID]) -> str:
        token = secrets.token_urlsafe(32)
        with self.almacen.conexion() as conn:
            self.validar_alta(conn, ambito, scopes, cuentas)
            conn.execute(
                """INSERT INTO credencial_servicio(id,ambito,token_hash,scopes,cuentas,expires_at)
                VALUES(%s,%s,%s,%s,%s,%s)""",
                (nuevo_id(), ambito, huella(token), scopes, cuentas, ahora() + timedelta(days=30)),
            )
        return token

    def servicio(self, token: str) -> dict:
        with self.almacen.conexion() as conn:
            row = conn.execute(
                """SELECT id,ambito,scopes,cuentas FROM credencial_servicio
                WHERE token_hash=%s AND NOT revocada AND expires_at>now()""",
                (huella(token),),
            ).fetchone()
        if not row:
            raise ErrorDominio("credencial_invalida", "Credencial de servicio inválida", 401)
        return row | {"_servicio": True}

    @staticmethod
    def vigente(conn, principal: dict, scope: str, cuenta_id: UUID, ambito: str) -> dict:
        """Revalidar bajo lock antes del efecto; la revocación no depende de la caché del cliente."""
        if principal.get("_servicio"):
            actual = conn.execute(
                """SELECT id,ambito,scopes,cuentas FROM credencial_servicio
                WHERE id=%s AND NOT revocada AND expires_at>now() FOR SHARE""",
                (principal["id"],),
            ).fetchone()
        else:
            actual = conn.execute(
                "SELECT id,ambito,scopes,cuentas FROM operador WHERE id=%s AND activo FOR SHARE",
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
        Autenticacion.exigir(actual, scope, cuenta_id, ambito)
        return actual

    def revocar_servicio(self, token: str):
        with self.almacen.conexion() as conn:
            conn.execute(
                "UPDATE credencial_servicio SET revocada=true,revision=revision+1 WHERE token_hash=%s",
                (huella(token),),
            )

    @staticmethod
    def exigir(principal: dict, scope: str, cuenta_id: UUID, ambito: str):
        if (
            scope not in principal["scopes"]
            or cuenta_id not in principal["cuentas"]
            or ambito != principal["ambito"]
        ):
            raise ErrorDominio("fuera_de_ambito", "Permiso o cuenta no autorizados", 403)
