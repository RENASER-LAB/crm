"""Números de WhatsApp del bot (spec 025): alta por el registro integrado, edición y revisión.

Cada número es una `cuenta_canal`. El token del negocio que entrega Meta se guarda cifrado en
`cuenta_canal.token_cifrado` y NO sale de este módulo: ni en las respuestas, ni en los logs, ni en la
auditoría. El número principal (el de Renaser) sigue con el token global y su columna queda vacía.

    POR_CONECTAR ──(comprobar en verde + primer aviso)──▶ ACTIVO
    ACTIVO ──(Pausar)──▶ PAUSADO ──(Reanudar, con «comprobar» en verde)──▶ ACTIVO
    ACTIVO|PAUSADO ──(account_offboarded / PARTNER_REMOVED)──▶ DESCONECTADO ──(account_reconnected)──▶ ACTIVO

Solo `ACTIVO` contesta. Pausar y reanudar es lo único que cambia la consola; los demás estados los fija el
sistema.
"""

import logging
import re
from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.modelos import ErrorDominio, nuevo_id
from renaser_conversacion.dominio.publicaciones import vigente_en_ambito
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, cifrar, token_de_cuenta
from renaser_conversacion.infraestructura.meta_registro import ErrorMeta, solo_digitos

logger = logging.getLogger("renaser.numeros")

SCOPE_ADMIN = "numeros:admin"
CAMPOS_EDITABLES = (
    "nombre",
    "numero_visible",
    "proposito",
    "bienvenida",
    "guia",
    "asistente_nombre",
    "asistente_tono",
    "asistente_foto",
    "asistente_notas_voz",
    # Spec 041: el agente con IA de este número (apagado por defecto).
    "agente_ia",
    "agente_espera_s",
    "agente_tope_dia",
    "agente_instrucciones",
    # Incidente I-008: espera antes de la primera respuesta de un chat y el mensaje de cierre que la sigue.
    "primera_espera_s",
    "cierre",
    # Solo habla si el mensaje es del evento (lista vacía: responde todo).
    "palabras_activacion",
    # Minutos que el bot se calla cuando el dueño contesta desde el celular (NULL: la general).
    "pausa_celular_min",
    # Bot de respaldo: la persona del número contesta primero (0 = apagado).
    "espera_humano_s",
    "espera_seguimiento_s",
)
# Estos propósitos responden por su guía y el cerebro de su marca: sin guía no hay qué responder (spec 038).
PROPOSITOS_CON_GUIA = ("VENTAS", "SEGUIMIENTO", "SOPORTE")
MAX_NOTAS_DE_VOZ = 5
OBLIGATORIOS_EN_VERDE = ("token", "app_suscrita", "conectado")


def vista(c: dict) -> dict:
    """El número como lo ve la consola. Nunca incluye el token, ni siquiera cifrado."""
    return {
        "id": c["id"],
        "phone_number_id": c["cuenta_externa"],
        "nombre": c["nombre"],
        "numero_visible": c["numero_visible"],
        "proposito": c["proposito"],
        "bienvenida": c["bienvenida"],
        "guia": c["guia"],
        "asistente_nombre": c.get("asistente_nombre"),
        "asistente_tono": c.get("asistente_tono"),
        "asistente_foto": c.get("asistente_foto"),
        "asistente_notas_voz": c.get("asistente_notas_voz") or [],
        "agente_ia": c.get("agente_ia", False),
        "agente_espera_s": c.get("agente_espera_s", 8),
        "agente_tope_dia": c.get("agente_tope_dia", 20),
        "agente_instrucciones": c.get("agente_instrucciones"),
        "primera_espera_s": c.get("primera_espera_s", 0),
        "cierre": c.get("cierre"),
        "palabras_activacion": c.get("palabras_activacion") or [],
        "pausa_celular_min": c.get("pausa_celular_min"),
        "espera_humano_s": c.get("espera_humano_s", 0),
        "espera_seguimiento_s": c.get("espera_seguimiento_s", 0),
        "estado": c["estado"],
        "principal": c["principal"],
        "coexistencia": c["coexistencia"],
        "ultimo_aviso": c["ultimo_aviso"],
        "revision": c["revision"],
    }


def _auditar(conn, cuenta: dict, actor: dict, accion: str, datos: dict) -> None:
    conn.execute(
        "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,%s,%s,%s,%s)",
        (nuevo_id(), cuenta["ambito"], str(actor["id"]), accion, str(cuenta["id"]), Jsonb(datos)),
    )


def _con_acceso(conn, cuenta_id: UUID, scope: str, actor: dict) -> dict:
    """La cuenta bloqueada para escribir; con el permiso revalidado bajo lock."""
    cuenta = conn.execute(
        "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp' FOR UPDATE", (cuenta_id,)
    ).fetchone()
    if not cuenta:
        raise ErrorDominio("numero_no_disponible", "Número no disponible", 404)
    Autenticacion.vigente(conn, actor, scope, cuenta["id"], cuenta["ambito"])
    return cuenta


def _agregar_cuenta_al_acceso(conn, ambito: str, cuenta_id: UUID, actor: dict) -> None:
    """El número nuevo entra en las `cuentas` de quien lo dio de alta y del operador «consola»: sin eso la
    Bandeja y los siguientes PATCH le responderían 403 hasta el próximo aprovisionamiento (un minuto)."""
    tabla = "credencial_servicio" if actor.get("_servicio") else "operador"
    conn.execute(
        f"UPDATE {tabla} SET cuentas=array_append(cuentas,%s),revision=revision+1 "
        "WHERE id=%s AND NOT (%s=ANY(cuentas))",
        (cuenta_id, actor["id"], cuenta_id),
    )
    conn.execute(
        """UPDATE operador SET cuentas=array_append(cuentas,%s),revision=revision+1
        WHERE login='consola' AND ambito=%s AND activo AND NOT (%s=ANY(cuentas))""",
        (cuenta_id, ambito, cuenta_id),
    )


def dar_de_alta_ycloud(almacen, ambito: str, numero: str, nombre: str | None = None) -> dict:
    """Deja un número de WhatsApp conectado por YCloud, listo para contestar (`via='ycloud'`, ACTIVO).

    `numero` es el E.164 con o sin «+»; se guarda sin él como `cuenta_externa` (YCloud no usa
    `phone_number_id`).
    Idempotente: si la cuenta ya existe solo la pasa a YCloud. No guarda ninguna clave: la de la API y el
    secreto del webhook viven en el entorno del bot. La cuenta entra en las `cuentas` del operador
    «consola»."""
    externa = solo_digitos(numero)
    if not re.fullmatch(r"[1-9][0-9]{7,14}", externa):
        raise ErrorDominio("numero_invalido", "Número en E.164 inválido", 422)
    with almacen.conexion() as conn:
        previa = conn.execute(
            "SELECT * FROM cuenta_canal WHERE proveedor='whatsapp' AND cuenta_externa=%s FOR UPDATE",
            (externa,),
        ).fetchone()
        if previa:
            if previa["ambito"] != ambito:
                raise ErrorDominio("numero_de_otro_ambito", "Ese número ya existe en otro ámbito", 409)
            cuenta = conn.execute(
                "UPDATE cuenta_canal SET via='ycloud',revision=revision+1 WHERE id=%s RETURNING *",
                (previa["id"],),
            ).fetchone()
        else:
            cuenta = conn.execute(
                """INSERT INTO cuenta_canal(id,ambito,proveedor,cuenta_externa,fase,estado,nombre,
                numero_visible,via) VALUES(%s,%s,'whatsapp',%s,'NUEVO','ACTIVO',%s,%s,'ycloud') RETURNING
                *""",
                (nuevo_id(), ambito, externa, nombre, externa),
            ).fetchone()
        conn.execute(
            """UPDATE operador SET cuentas=array_append(cuentas,%s),revision=revision+1
            WHERE login='consola' AND ambito=%s AND activo AND NOT (%s=ANY(cuentas))""",
            (cuenta["id"], ambito, cuenta["id"]),
        )
    return cuenta


class Numeros:
    def __init__(self, almacen, settings, registro):
        self.almacen, self.settings, self.registro = almacen, settings, registro

    # --- Lectura --------------------------------------------------------------------------------

    def listar(self, actor: dict) -> dict:
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """SELECT * FROM cuenta_canal WHERE id=ANY(%s::uuid[]) AND proveedor='whatsapp'
                ORDER BY principal DESC, created_at, id""",
                (list(actor["cuentas"]),),
            ).fetchall()
            for fila in filas:
                Autenticacion.vigente(conn, actor, "chat:read", fila["id"], fila["ambito"])
        return {"items": [vista(f) for f in filas]}

    # --- Alta -----------------------------------------------------------------------------------

    def conectar(self, actor: dict, body: dict, clave: str) -> dict:
        if not clave or len(clave) > 128:
            raise ErrorDominio("clave_invalida", "Idempotency-Key requerida (hasta 128 caracteres)", 422)
        clave_tokens = self.settings.clave_tokens.get_secret_value()
        if not clave_tokens:
            raise ErrorDominio(
                "clave_tokens_no_configurada",
                "El bot no tiene CONVERSATION_CLAVE_TOKENS: no puede guardar el token de un número nuevo",
                503,
            )
        with self.almacen.conexion() as conn:
            vigente_en_ambito(conn, actor, SCOPE_ADMIN, actor["ambito"])
        waba_id, pedido = body["waba_id"], body.get("phone_number_id")
        try:
            token = self.registro.cambiar_code(body["code"])
            numeros = self.registro.numeros_de_la_waba(waba_id, token)
            elegido = self._elegir(numeros, pedido)
            self.registro.suscribir_app(waba_id, token)
        except ErrorMeta as exc:
            raise self._error_meta(exc) from None
        try:
            cifrado = cifrar(clave_tokens, token)
        except ErrorCifrado:
            raise ErrorDominio(
                "clave_tokens_invalida", "CONVERSATION_CLAVE_TOKENS no es válida", 503
            ) from None
        with self.almacen.conexion() as conn:
            vigente_en_ambito(conn, actor, SCOPE_ADMIN, actor["ambito"])
            cuenta, reconectado = self._guardar(conn, actor, waba_id, elegido, cifrado)
            _auditar(
                conn,
                cuenta,
                actor,
                "numero:conectar",
                {
                    "phone_number_id": cuenta["cuenta_externa"],
                    "numero_visible": cuenta["numero_visible"],
                    "waba_id": waba_id,
                    "coexistencia": cuenta["coexistencia"],
                    "reconectado": reconectado,
                },
            )
            _agregar_cuenta_al_acceso(conn, cuenta["ambito"], cuenta["id"], actor)
            return vista(cuenta)

    @staticmethod
    def _elegir(numeros: list[dict], pedido: str | None) -> dict:
        if not numeros:
            raise ErrorMeta("sin_numeros", "La cuenta de WhatsApp no tiene números")
        if pedido:
            elegido = next((n for n in numeros if str(n.get("id")) == pedido), None)
            if elegido is None:
                raise ErrorMeta("sin_numeros", "Ese número no está en la cuenta de WhatsApp")
            return elegido
        if len(numeros) > 1:
            raise ErrorDominio(
                "varios_numeros_en_la_cuenta",
                "La cuenta tiene varios números: indique phone_number_id",
                409,
            )
        return numeros[0]

    @staticmethod
    def _error_meta(exc: ErrorMeta) -> ErrorDominio:
        if exc.codigo == "meta_no_disponible":
            return ErrorDominio("meta_no_disponible", exc.motivo, 503, True)
        return ErrorDominio(exc.codigo, exc.motivo, 422)

    def _guardar(self, conn, actor: dict, waba_id: str, numero: dict, cifrado: bytes) -> tuple[dict, bool]:
        phone_id = str(numero["id"])
        visible = solo_digitos(numero.get("display_phone_number")) or None
        if visible and not (8 <= len(visible) <= 15 and visible[0] != "0"):
            visible = None
        nombre = (numero.get("verified_name") or "").strip()[:60] or None
        biz = numero.get("is_on_biz_app") is True
        conn.execute(
            "SELECT pg_advisory_xact_lock(hashtextextended(current_schema()||':numero:'||%s,0))", (phone_id,)
        )
        previa = conn.execute(
            "SELECT * FROM cuenta_canal WHERE proveedor='whatsapp' AND cuenta_externa=%s FOR UPDATE",
            (phone_id,),
        ).fetchone()
        if previa:
            if previa["ambito"] != actor["ambito"]:
                raise ErrorDominio("numero_de_otro_ambito", "Ese número ya pertenece a otro ámbito", 409)
            # Reconectar cambia el token. Un número que Meta había desconectado vuelve a pedir su revisión.
            estado = "POR_CONECTAR" if previa["estado"] == "DESCONECTADO" else previa["estado"]
            actual = conn.execute(
                """UPDATE cuenta_canal SET token_cifrado=%s,waba_id=%s,coexistencia=%s,estado=%s,
                nombre=coalesce(nombre,%s),numero_visible=coalesce(numero_visible,%s),revision=revision+1
                WHERE id=%s RETURNING *""",
                (cifrado, waba_id, biz, estado, nombre, visible, previa["id"]),
            ).fetchone()
            return actual, True
        creada = conn.execute(
            """INSERT INTO cuenta_canal(id,ambito,proveedor,cuenta_externa,fase,estado,nombre,numero_visible,
            waba_id,coexistencia,token_cifrado)
            VALUES(%s,%s,'whatsapp',%s,'NUEVO','POR_CONECTAR',%s,%s,%s,%s,%s) RETURNING *""",
            (nuevo_id(), actor["ambito"], phone_id, nombre, visible, waba_id, biz, cifrado),
        ).fetchone()
        return creada, False

    # --- Edición --------------------------------------------------------------------------------

    def editar(self, actor: dict, cuenta_id: UUID, cambios: dict, revision: int) -> dict:
        if not cambios:
            raise ErrorDominio("sin_cambios", "Indique al menos un campo", 422)
        reanuda = cambios.get("estado") == "ACTIVO"
        if reanuda:
            # La revisión llama a Meta: se hace antes de abrir la transacción que bloquea la cuenta.
            self._exigir_en_verde(actor, cuenta_id)
        with self.almacen.conexion() as conn:
            cuenta = _con_acceso(conn, cuenta_id, SCOPE_ADMIN, actor)
            if cuenta["revision"] != revision:
                raise ErrorDominio("revision_desactualizada", "El número cambió; vuelva a cargarlo", 409)
            nuevos = {k: cambios[k] for k in CAMPOS_EDITABLES if k in cambios}
            proposito = nuevos.get("proposito", cuenta["proposito"])
            guia = nuevos["guia"] if "guia" in nuevos else cuenta["guia"]
            if proposito == "MARCA":  # el nombre anterior de VENTAS (la API ya lo normaliza)
                proposito = nuevos["proposito"] = "VENTAS"
            if proposito in PROPOSITOS_CON_GUIA and not (guia or "").strip():
                raise ErrorDominio("proposito_sin_guia", "Un número de este propósito necesita su guía", 422)
            notas = nuevos.get("asistente_notas_voz")
            if notas is not None and len(notas) > MAX_NOTAS_DE_VOZ:
                raise ErrorDominio("demasiadas_notas", "Un número admite hasta 5 notas de voz", 409)
            for campo in ("asistente_foto", "asistente_notas_voz"):
                # Son jsonb: el valor viaja como JSON; quitar la foto es NULL de SQL, no un `null` de JSON.
                if nuevos.get(campo) is not None:
                    nuevos[campo] = Jsonb(nuevos[campo])
            for campo in (
                "nombre",
                "bienvenida",
                "guia",
                "asistente_nombre",
                "asistente_tono",
                "agente_instrucciones",
                "cierre",
            ):
                if isinstance(nuevos.get(campo), str):
                    nuevos[campo] = nuevos[campo].strip() or None
            if isinstance(nuevos.get("palabras_activacion"), list):
                # Sin espacios de más ni repetidas; el orden se conserva para mostrarlo igual en la consola.
                limpias = [p.strip() for p in nuevos["palabras_activacion"] if p and p.strip()]
                nuevos["palabras_activacion"] = list(dict.fromkeys(limpias))
            estado = cambios.get("estado")
            if estado and estado != cuenta["estado"]:
                if cuenta["estado"] not in ("ACTIVO", "PAUSADO"):
                    raise ErrorDominio(
                        "estado_no_editable",
                        "Este número lo maneja el sistema: use «Comprobar conexión»",
                        422,
                    )
                nuevos["estado"] = estado
            if not nuevos:
                return vista(cuenta)
            columnas = ",".join(f"{c}=%s" for c in nuevos)
            actual = conn.execute(
                f"UPDATE cuenta_canal SET {columnas},revision=revision+1 WHERE id=%s RETURNING *",
                (*nuevos.values(), cuenta["id"]),
            ).fetchone()
            _auditar(
                conn,
                cuenta,
                actor,
                "numero:editar",
                {"campos": sorted(k for k in nuevos if k != "estado"), "estado": actual["estado"]}
                # Quién encendió o apagó el agente y cuándo queda en la auditoría (spec 041, FR-02).
                | ({"agente_ia": actual["agente_ia"]} if "agente_ia" in nuevos else {}),
            )
            return vista(actual)

    def _exigir_en_verde(self, actor: dict, cuenta_id: UUID) -> None:
        with self.almacen.conexion() as conn:
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp'", (cuenta_id,)
            ).fetchone()
            if not cuenta:
                raise ErrorDominio("numero_no_disponible", "Número no disponible", 404)
            Autenticacion.vigente(conn, actor, SCOPE_ADMIN, cuenta["id"], cuenta["ambito"])
            if cuenta["estado"] == "ACTIVO":
                return
            finalidades = self._finalidades(conn, cuenta)
        resultado = self._revisar(cuenta, finalidades)
        if not resultado["listo"]:
            faltan = [
                p["clave"] for p in resultado["puntos"] if p["clave"] in OBLIGATORIOS_EN_VERDE and not p["ok"]
            ]
            raise ErrorDominio(
                "no_se_puede_activar", "La conexión no está en verde (" + ", ".join(faltan) + ")", 422
            )

    # --- Revisión -------------------------------------------------------------------------------

    @staticmethod
    def _finalidades(conn, cuenta: dict) -> set[str]:
        filas = conn.execute(
            """SELECT DISTINCT finalidad FROM plantilla_autorizada
            WHERE ambito=%s AND cuenta_id=%s AND estado='APROBADA' AND valid_until>now()""",
            (cuenta["ambito"], cuenta["id"]),
        ).fetchall()
        return {f["finalidad"] for f in filas}

    def _revisar(self, cuenta: dict, finalidades: set[str]) -> dict:
        token = None
        try:
            token = token_de_cuenta(cuenta, self.settings)
        except ErrorCifrado:
            logger.warning("Número %s: el token guardado no se pudo descifrar", cuenta["id"])
        if not token:
            puntos = [
                {
                    "clave": c,
                    "ok": False,
                    "detalle": "El número no tiene un token usable: vuelva a conectarlo.",
                }
                for c in ("token", "app_suscrita", "conectado", "coexistencia", "calidad")
            ]
            from renaser_conversacion.infraestructura.meta_registro import puntos_locales  # noqa: PLC0415

            puntos += puntos_locales(cuenta, finalidades)
            orden = (
                "token",
                "app_suscrita",
                "conectado",
                "coexistencia",
                "calidad",
                "plantillas",
                "ultimo_aviso",
            )
            puntos.sort(key=lambda p: orden.index(p["clave"]))
        else:
            puntos = self.registro.comprobar(cuenta, token, finalidades)
        listo = all(p["ok"] for p in puntos if p["clave"] in OBLIGATORIOS_EN_VERDE)
        return {"listo": listo, "puntos": puntos}

    # --- Plantillas en la cuenta de WhatsApp de este número (spec 032, FR-013) ------------------

    def _waba_y_token(self, actor: dict, cuenta_id: UUID, scope: str) -> tuple[str, str]:
        """La WABA del número y su token ya descifrado, para hablar con Meta por ESA cuenta. Ni uno ni otro
        salen de aquí: ni en la respuesta, ni en los registros, ni en los errores. El principal (sin WABA
        propia) usa la cuenta por defecto del CRM y no pasa por aquí."""
        with self.almacen.conexion() as conn:
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp'", (cuenta_id,)
            ).fetchone()
            if not cuenta:
                raise ErrorDominio("numero_no_disponible", "Número no disponible", 404)
            Autenticacion.vigente(conn, actor, scope, cuenta["id"], cuenta["ambito"])
        if not cuenta["waba_id"]:
            raise ErrorDominio(
                "numero_sin_waba",
                "Este número no tiene cuenta de WhatsApp propia: usa la cuenta por defecto del CRM",
                422,
            )
        try:
            token = token_de_cuenta(cuenta, self.settings)
        except ErrorCifrado:
            logger.warning("Número %s: el token guardado no se pudo descifrar", cuenta["id"])
            token = None
        if not token:
            raise ErrorDominio(
                "token_no_usable", "El número no tiene un token usable: vuelva a conectarlo.", 422
            )
        return cuenta["waba_id"], token

    def plantillas(self, actor: dict, cuenta_id: UUID) -> dict:
        waba, token = self._waba_y_token(actor, cuenta_id, "chat:read")
        try:
            return {"items": self.registro.plantillas_de_la_waba(waba, token)}
        except ErrorMeta as exc:
            raise self._error_meta(exc) from None

    def crear_plantilla(self, actor: dict, cuenta_id: UUID, plantilla: dict) -> dict:
        waba, token = self._waba_y_token(actor, cuenta_id, SCOPE_ADMIN)
        try:
            creada = self.registro.crear_plantilla(waba, token, plantilla)
        except ErrorMeta as exc:
            raise self._error_meta(exc) from None
        with self.almacen.conexion() as conn:
            cuenta = conn.execute("SELECT * FROM cuenta_canal WHERE id=%s", (cuenta_id,)).fetchone()
            _auditar(
                conn,
                cuenta,
                actor,
                "numero:plantilla_crear",
                {"nombre": plantilla.get("name"), "idioma": plantilla.get("language")},
            )
        return {"id": str(creada.get("id") or ""), "status": str(creada.get("status") or "PENDING")}

    def comprobar(self, actor: dict, cuenta_id: UUID) -> dict:
        with self.almacen.conexion() as conn:
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s AND proveedor='whatsapp'", (cuenta_id,)
            ).fetchone()
            if not cuenta:
                raise ErrorDominio("numero_no_disponible", "Número no disponible", 404)
            Autenticacion.vigente(conn, actor, "chat:read", cuenta["id"], cuenta["ambito"])
            finalidades = self._finalidades(conn, cuenta)
        resultado = self._revisar(cuenta, finalidades)
        # POR_CONECTAR pasa a ACTIVO con la revisión en verde y el primer aviso válido de Meta.
        if resultado["listo"] and cuenta["estado"] == "POR_CONECTAR" and cuenta["ultimo_aviso"] is not None:
            with self.almacen.conexion() as conn:
                activada = conn.execute(
                    """UPDATE cuenta_canal SET estado='ACTIVO',revision=revision+1
                    WHERE id=%s AND estado='POR_CONECTAR' RETURNING *""",
                    (cuenta["id"],),
                ).fetchone()
                if activada:
                    _auditar(conn, activada, actor, "numero:activar", {"motivo": "comprobar_en_verde"})
        return resultado
