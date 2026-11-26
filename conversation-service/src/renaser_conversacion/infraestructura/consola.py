"""La Consola del equipo (spec 011) se aprovisiona sola: sin script, sin contraseñas en claro.

El CRM ya llama al bot con su credencial de servicio de envíos (`RENASER_CONVERSACION_ENVIOS_TOKEN`). Esa
misma credencial es la de la consola: el worker, al arrancar y luego cada minuto, se asegura de que

- exista el operador fijo `consola` («Consola del equipo») en las cuentas de `CONVERSATION_CRM_CUENTAS`, con
  una contraseña aleatoria que no se guarda (nadie entra como «consola»; solo el CRM actúa en su nombre);
- la credencial del CRM tenga los permisos de la bandeja y esas cuentas, y no venza (365 días, renovada
  cuando le quedan menos de 300).

Cuál es la credencial del CRM: la de `CONVERSATION_CONSOLA_TOKEN` (compose le pasa la de envíos; si no existe
en la base, se crea); sin esa variable, la única vigente con `channel:send` en esas cuentas (la que deja
`sombra`). Con varias candidatas no toca nada. Un operador o una credencial revocados no se reactivan.

Idempotente: solo escribe (y audita) cuando algo cambia; un candado de transacción evita dos altas a la vez.
"""

import logging
import secrets
from datetime import timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, nuevo_id
from renaser_conversacion.infraestructura.autenticacion import HASHER, huella

logger = logging.getLogger("renaser.consola")

LOGIN = "consola"
NOMBRE = "Consola del equipo"
SCOPES_OPERADOR = ("chat:read", "chat:assign", "chat:send", "followup:read", "followup:write")
SCOPES_CREDENCIAL = (
    *SCOPES_OPERADOR,
    "metrics:read",
    "policy:write",
    "numeros:admin",
    "crm:capturas",
    "crm:coach",
)
VIGENCIA = timedelta(days=365)
RENOVAR_ANTES = timedelta(days=300)
ACTOR = "sistema:consola"


def _union(actual, extra):
    return list(actual) + [x for x in extra if x not in actual]


def _auditar(conn, ambito, accion, entidad, datos):
    conn.execute(
        "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
        (nuevo_id(), ambito, ACTOR, accion, str(entidad), Jsonb(datos)),
    )


def aprovisionar(almacen, settings) -> dict | None:
    """Deja lista la consola. Devuelve {operador_id, credencial_id, cuentas} o None si aún no se puede."""
    if not settings.crm_cuentas:
        return None
    token = settings.consola_token.get_secret_value()
    with almacen.conexion() as conn:
        conn.execute("SELECT pg_advisory_xact_lock(hashtext('renaser:consola-del-equipo'))")
        filas = conn.execute(
            "SELECT id,ambito FROM cuenta_canal WHERE id=ANY(%s::uuid[]) ORDER BY id",
            (sorted(settings.crm_cuentas),),
        ).fetchall()
        if not filas:
            return None  # la cuenta del número aún no existe (primer `sombra`): el próximo minuto
        ambito = filas[0]["ambito"]
        cuentas = [f["id"] for f in filas if f["ambito"] == ambito]
        # Los demás números de WhatsApp del ámbito (spec 025) entran solos, detrás de los de CRM_CUENTAS:
        # «la cuenta de la consola» sigue siendo la primera.
        cuentas += [
            r["id"]
            for r in conn.execute(
                """SELECT id FROM cuenta_canal WHERE ambito=%s AND proveedor='whatsapp'
                ORDER BY principal DESC,created_at,id""",
                (ambito,),
            ).fetchall()
            if r["id"] not in cuentas
        ]
        # Las cuentas de redes (Instagram, Messenger) del mismo ámbito entran solas, DESPUÉS de las de
        # WhatsApp (la cuenta «de la consola» sigue siendo la primera): la Bandeja las ve y atiende.
        cuentas += [
            r["id"]
            for r in conn.execute(
                """SELECT id FROM cuenta_canal WHERE ambito=%s AND proveedor<>'whatsapp'
                ORDER BY created_at,id""",
                (ambito,),
            ).fetchall()
            if r["id"] not in cuentas
        ]

        credencial = _credencial(conn, token, ambito, cuentas)
        if credencial is None:
            return None
        operador = _operador(conn, ambito, cuentas)
        if operador is None:
            return None

        scopes = _union(credencial["scopes"], SCOPES_CREDENCIAL)
        cuentas_cred = _union(credencial["cuentas"], cuentas)
        renovar = credencial["expires_at"] < ahora() + RENOVAR_ANTES
        if scopes != list(credencial["scopes"]) or cuentas_cred != list(credencial["cuentas"]) or renovar:
            vence = max(credencial["expires_at"], ahora() + VIGENCIA)
            conn.execute(
                """UPDATE credencial_servicio SET scopes=%s,cuentas=%s,expires_at=%s,revision=revision+1
                WHERE id=%s""",
                (scopes, cuentas_cred, vence, credencial["id"]),
            )
            _auditar(
                conn,
                ambito,
                "consola:credencial",
                credencial["id"],
                {
                    "scopes_agregados": [s for s in scopes if s not in credencial["scopes"]],
                    "cuentas_agregadas": [str(c) for c in cuentas_cred if c not in credencial["cuentas"]],
                    "vence": vence.isoformat(),
                },
            )
            logger.info("Consola del equipo: credencial del CRM al día (vence %s)", vence.date())
        return {"operador_id": operador["id"], "credencial_id": credencial["id"], "cuentas": cuentas}


def _credencial(conn, token, ambito, cuentas):
    if token:
        fila = conn.execute(
            "SELECT * FROM credencial_servicio WHERE token_hash=%s FOR UPDATE", (huella(token),)
        ).fetchone()
        if fila is None:
            # La del .env aún no existe en esta base (instalación nueva o base restaurada): se crea con
            # lo que el CRM necesita para sus envíos y para la consola. El token solo vive en el .env.
            fila = conn.execute(
                """INSERT INTO credencial_servicio(id,ambito,token_hash,scopes,cuentas,expires_at)
                VALUES(%s,%s,%s,%s,%s,%s) RETURNING *""",
                (nuevo_id(), ambito, huella(token), ["channel:send"], cuentas, ahora() + VIGENCIA),
            ).fetchone()
            _auditar(
                conn, ambito, "consola:credencial_alta", fila["id"], {"cuentas": [str(c) for c in cuentas]}
            )
            logger.info("Consola del equipo: credencial del CRM creada")
        if fila["revocada"] or fila["ambito"] != ambito:
            logger.warning("Consola del equipo: la credencial del CRM está revocada o es de otro ámbito")
            return None
        return fila
    filas = conn.execute(
        """SELECT * FROM credencial_servicio WHERE NOT revocada AND expires_at>now() AND ambito=%s
        AND 'channel:send'=ANY(scopes) AND cuentas && %s::uuid[] FOR UPDATE""",
        (ambito, cuentas),
    ).fetchall()
    if len(filas) != 1:
        if filas:
            logger.warning(
                "Consola del equipo: %d credenciales con channel:send; configure CONVERSATION_CONSOLA_TOKEN",
                len(filas),
            )
        return None
    return filas[0]


def _operador(conn, ambito, cuentas):
    fila = conn.execute("SELECT * FROM operador WHERE login=%s FOR UPDATE", (LOGIN,)).fetchone()
    if fila is None:
        # Contraseña aleatoria descartada: el hash no corresponde a nada que alguien conozca.
        fila = conn.execute(
            """INSERT INTO operador(id,ambito,login,password_hash,scopes,cuentas)
            VALUES(%s,%s,%s,%s,%s,%s) RETURNING *""",
            (
                nuevo_id(),
                ambito,
                LOGIN,
                HASHER.hash(secrets.token_urlsafe(48)),
                list(SCOPES_OPERADOR),
                cuentas,
            ),
        ).fetchone()
        _auditar(conn, ambito, "consola:operador_alta", fila["id"], {"cuentas": [str(c) for c in cuentas]})
        logger.info("Consola del equipo: operador «consola» creado")
        return fila
    if not fila["activo"] or fila["ambito"] != ambito:
        logger.warning("Consola del equipo: el operador «consola» está revocado o es de otro ámbito")
        return None
    scopes, cuentas_op = _union(fila["scopes"], SCOPES_OPERADOR), _union(fila["cuentas"], cuentas)
    if scopes != list(fila["scopes"]) or cuentas_op != list(fila["cuentas"]):
        conn.execute(
            "UPDATE operador SET scopes=%s,cuentas=%s,revision=revision+1 WHERE id=%s",
            (scopes, cuentas_op, fila["id"]),
        )
        _auditar(
            conn,
            ambito,
            "consola:operador_permisos",
            fila["id"],
            {
                "scopes_agregados": [s for s in scopes if s not in fila["scopes"]],
                "cuentas_agregadas": [str(c) for c in cuentas_op if c not in fila["cuentas"]],
            },
        )
    return fila


def aprovisionar_sin_romper(almacen, settings):
    """Para el worker: un fallo aquí se registra y se reintenta al minuto, sin frenar lo demás."""
    try:
        return aprovisionar(almacen, settings)
    except Exception:
        logger.warning("Consola del equipo: no se pudo aprovisionar; reintento en un minuto", exc_info=True)
        return None


def quien_soy(almacen, actor) -> dict:
    """`GET /v1/consola`: en nombre de quién actúa la credencial del CRM y en qué cuenta."""
    if not actor.get("_servicio"):
        raise ErrorDominio("solo_servicio", "Solo para la credencial de servicio del CRM", 403)
    with almacen.conexion() as conn:
        vigente = conn.execute(
            """SELECT scopes,cuentas FROM credencial_servicio
            WHERE id=%s AND NOT revocada AND expires_at>now()""",
            (actor["id"],),
        ).fetchone()
        if not vigente:
            raise ErrorDominio("acceso_revocado", "Acceso revocado o expirado", 401)
        if not set(SCOPES_CREDENCIAL) <= set(vigente["scopes"]):
            raise ErrorDominio("fuera_de_ambito", "La credencial no tiene los permisos de la consola", 403)
        operador = conn.execute(
            "SELECT id,cuentas FROM operador WHERE login=%s AND ambito=%s AND activo",
            (LOGIN, actor["ambito"]),
        ).fetchone()
        comunes = [c for c in vigente["cuentas"] if operador and c in operador["cuentas"]]
        if not comunes:
            raise ErrorDominio("consola_no_configurada", "La consola del equipo aún no está lista", 404)
        return {"operador_id": operador["id"], "account_id": comunes[0], "nombre": NOMBRE}
