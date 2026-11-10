"""Alta y revisión de los números de WhatsApp en Meta (spec 025, R8): registro integrado con coexistencia.

Cuatro operaciones, todas por HTTP directo a Graph (sin SDK de terceros):

- `cambiar_code`: el `code` que devuelve la ventana del registro integrado se cambia por el token del negocio
  (`GET /oauth/access_token`);
- `numeros_de_la_waba`: los números de la cuenta de WhatsApp, con `is_on_biz_app` y `platform_type`;
- `suscribir_app`: la app del bot recibe los avisos de esa cuenta (`POST /{waba}/subscribed_apps`);
- `comprobar`: revisión de solo lectura de un número ya dado de alta, en puntos para la consola.

Nunca se llama `/register`: en coexistencia el número ya está registrado en la app del celular. El token del
negocio solo viaja en la cabecera `Authorization`; ningún mensaje de error ni de «comprobar» lo incluye.
"""

import re

PUNTOS = ("token", "app_suscrita", "conectado", "coexistencia", "calidad", "plantillas", "ultimo_aviso")
CAMPOS_PLANTILLA = "id,name,language,status,category,rejected_reason,components"
MAX_PAGINAS_PLANTILLAS = 20
CAMPOS_NUMERO = "id,display_phone_number,verified_name,quality_rating,status,platform_type,is_on_biz_app"


class ErrorMeta(Exception):
    """Meta no hizo lo pedido. `codigo`: `code_invalido`, `meta_rechazo` o `meta_no_disponible`."""

    def __init__(self, codigo: str, motivo: str):
        self.codigo, self.motivo = codigo, motivo
        super().__init__(motivo)


def solo_digitos(texto: str | None) -> str:
    return re.sub(r"\D", "", texto or "")


def _punto(clave: str, ok: bool, detalle: str) -> dict:
    return {"clave": clave, "ok": bool(ok), "detalle": detalle[:300]}


def puntos_locales(cuenta: dict, finalidades: set[str]) -> list[dict]:
    """Los puntos que salen de la base del bot, sin llamar a Meta: plantillas aprobadas y último aviso."""
    faltan = [f for f in ("TRAMITE", "CAMPANA") if f not in finalidades]
    plantillas = _punto(
        "plantillas",
        not faltan,
        "Hay plantillas aprobadas de trámite y de campaña."
        if not faltan
        else "Faltan plantillas aprobadas en esta cuenta (" + ", ".join(faltan).lower() + "): el pase y los "
        "recordatorios quedan pendientes hasta crearlas y aprobarlas en su cuenta de WhatsApp.",
    )
    aviso = cuenta.get("ultimo_aviso")
    ultimo = _punto(
        "ultimo_aviso",
        aviso is not None,
        f"Último aviso de Meta: {aviso:%d/%m/%Y %H:%M} UTC."
        if aviso
        else "Meta todavía no ha enviado ningún aviso de este número: escríbale un mensaje de prueba.",
    )
    return [plantillas, ultimo]


class RegistroMeta:
    """Cliente real. Se construye siempre; si falta `meta_app_id` o el secreto, cada operación lo dice."""

    def __init__(self, app_id: str, app_secret: str, version: str, http, timeout_s: float = 10):
        self.app_id, self.app_secret, self.version = app_id, app_secret, version
        self.http, self.timeout = http, timeout_s

    # --- HTTP -----------------------------------------------------------------------------------

    def _url(self, ruta: str) -> str:
        return f"https://graph.facebook.com/{self.version}/{ruta}"

    def _pedir(
        self,
        metodo: str,
        ruta: str,
        token: str | None = None,
        params: dict | None = None,
        cuerpo: dict | None = None,
    ):
        cabeceras = {"Authorization": f"Bearer {token}"} if token else {}
        extra = {"json": cuerpo} if cuerpo is not None else {}
        try:
            respuesta = self.http.request(
                metodo, self._url(ruta), headers=cabeceras, params=params, timeout=self.timeout, **extra
            )
        except Exception as exc:
            raise ErrorMeta(
                "meta_no_disponible", "Meta no respondió; intente de nuevo en unos minutos"
            ) from exc
        try:
            datos = respuesta.json()
        except ValueError:
            datos = {}
        if respuesta.status_code >= 500:
            raise ErrorMeta("meta_no_disponible", "Meta no respondió; intente de nuevo en unos minutos")
        if respuesta.status_code != 200:
            error = datos.get("error") if isinstance(datos, dict) else None
            motivo = str((error or {}).get("message") or f"HTTP {respuesta.status_code}")
            if token:
                motivo = motivo.replace(token, "***")
            raise ErrorMeta("meta_rechazo", motivo[:200])
        return datos if isinstance(datos, dict) else {}

    # --- Alta -----------------------------------------------------------------------------------

    def cambiar_code(self, code: str) -> str:
        """El token del negocio a cambio del `code` del registro integrado."""
        if not self.app_id or not self.app_secret:
            raise ErrorMeta("meta_no_disponible", "Falta CONVERSATION_META_APP_ID para el registro integrado")
        try:
            datos = self._pedir(
                "GET",
                "oauth/access_token",
                params={"client_id": self.app_id, "client_secret": self.app_secret, "code": code},
            )
        except ErrorMeta as exc:
            if exc.codigo == "meta_rechazo":
                raise ErrorMeta("code_invalido", "Meta no aceptó el código del registro integrado") from None
            raise
        token = datos.get("access_token")
        if not isinstance(token, str) or not token:
            raise ErrorMeta("code_invalido", "Meta no entregó el token del negocio")
        return token

    def numeros_de_la_waba(self, waba_id: str, token: str) -> list[dict]:
        datos = self._pedir("GET", f"{waba_id}/phone_numbers", token, {"fields": CAMPOS_NUMERO})
        return [n for n in datos.get("data") or [] if isinstance(n, dict) and n.get("id")]

    def suscribir_app(self, waba_id: str, token: str) -> None:
        self._pedir("POST", f"{waba_id}/subscribed_apps", token)

    # --- Plantillas de la cuenta de WhatsApp (WABA) de un número (spec 032, FR-013) -------------

    def plantillas_de_la_waba(self, waba_id: str, token: str) -> list[dict]:
        """Las plantillas de ESA cuenta (`GET /{waba}/message_templates`), con el token de esa cuenta."""
        todas: list[dict] = []
        despues = None
        for _ in range(MAX_PAGINAS_PLANTILLAS):
            params = {"fields": CAMPOS_PLANTILLA, "limit": "100"}
            if despues:
                params["after"] = despues
            datos = self._pedir("GET", f"{waba_id}/message_templates", token, params)
            todas += [p for p in datos.get("data") or [] if isinstance(p, dict) and p.get("name")]
            paging = datos.get("paging") if isinstance(datos.get("paging"), dict) else {}
            despues = (paging.get("cursors") or {}).get("after") if paging.get("next") else None
            if not despues:
                break
        return todas

    def crear_plantilla(self, waba_id: str, token: str, plantilla: dict) -> dict:
        """Manda la plantilla a revisión en ESA cuenta (`POST /{waba}/message_templates`): `id` y `status`."""
        return self._pedir("POST", f"{waba_id}/message_templates", token, cuerpo=plantilla)

    # --- Revisión -------------------------------------------------------------------------------

    def comprobar(self, cuenta: dict, token: str, finalidades: set[str]) -> list[dict]:
        """Los puntos de la revisión. Nunca lanza: lo que Meta no contesta queda en rojo con su motivo."""
        puntos: dict[str, dict] = {}
        numero: dict = {}
        try:
            numero = self._pedir(
                "GET", cuenta["cuenta_externa"], token, {"fields": CAMPOS_NUMERO.replace("id,", "", 1)}
            )
            puntos["token"] = _punto("token", True, "Meta acepta el token de este número.")
        except ErrorMeta as exc:
            puntos["token"] = _punto("token", False, f"Meta no acepta el token: {exc.motivo}")
        puntos["conectado"] = _punto(
            "conectado",
            numero.get("status") == "CONNECTED",
            "El número está conectado."
            if numero.get("status") == "CONNECTED"
            else f"El número no está conectado (estado: {numero.get('status') or 'desconocido'}).",
        )
        biz = numero.get("is_on_biz_app") is True
        puntos["coexistencia"] = _punto(
            "coexistencia",
            biz,
            "El número sigue en la app WhatsApp Business del celular."
            if biz
            else "El número solo está en la API: el dueño no puede usar la app del celular con él.",
        )
        calidad = numero.get("quality_rating") or "desconocida"
        puntos["calidad"] = _punto(
            "calidad",
            calidad != "RED",
            f"Calidad del número: {calidad}." if numero else "Sin datos de calidad.",
        )
        puntos["app_suscrita"] = self._app_suscrita(cuenta, token)
        locales = {p["clave"]: p for p in puntos_locales(cuenta, finalidades)}
        return [puntos.get(c) or locales[c] for c in PUNTOS]

    def _app_suscrita(self, cuenta: dict, token: str) -> dict:
        waba = cuenta.get("waba_id")
        if not waba:
            # El principal de hoy no se dio de alta por el registro integrado: usa la configuración global.
            return _punto(
                "app_suscrita", True, "Número sin cuenta de WhatsApp registrada: usa la configuración global."
            )
        try:
            apps = self._pedir("GET", f"{waba}/subscribed_apps", token).get("data") or []
        except ErrorMeta as exc:
            return _punto("app_suscrita", False, f"No se pudo leer las apps suscritas: {exc.motivo}")
        ids = {
            str((a.get("whatsapp_business_api_data") or a).get("id") or "")
            for a in apps
            if isinstance(a, dict)
        }
        ok = not self.app_id or self.app_id in ids
        return _punto(
            "app_suscrita",
            ok,
            "La app del bot recibe los avisos de la cuenta."
            if ok
            else "La app del bot no está suscrita a los avisos de esta cuenta: vuelva a conectar el número.",
        )


class RegistroMetaFake:
    """Meta de ensayo para `dev` y las pruebas: nunca sale a internet.

    `codes` (code -> token del negocio) y `numeros` (waba_id -> números como los entrega Graph) se pueden
    sobrescribir. Un `code` que empiece con «malo» se rechaza; `rojo` lista los puntos de `comprobar` que
    salen en rojo."""

    def __init__(self, numeros: dict | None = None, rojo: set[str] | None = None):
        self.numeros = numeros if numeros is not None else {}
        self.rojo = rojo or set()
        self.suscritas: list[str] = []
        self.codes_cambiados: list[str] = []
        # Plantillas de ensayo: lo que se pidió crear, con la WABA y el token con los que se pidió (spec 032).
        self.plantillas_creadas: list[tuple[str, str, dict]] = []
        self.plantillas_leidas: list[tuple[str, str]] = []

    def cambiar_code(self, code: str) -> str:
        if code.startswith("malo"):
            raise ErrorMeta("code_invalido", "Meta no aceptó el código del registro integrado")
        self.codes_cambiados.append(code)
        return "token-de-ensayo-" + code[-8:]

    def numeros_de_la_waba(self, waba_id: str, token: str) -> list[dict]:
        if waba_id in self.numeros:
            return list(self.numeros[waba_id])
        return [
            {
                "id": "9" + waba_id,
                "display_phone_number": "+51 969 485 100",
                "verified_name": "Número de ensayo",
                "is_on_biz_app": True,
                "platform_type": "CLOUD_API",
                "quality_rating": "GREEN",
                "status": "CONNECTED",
            }
        ]

    def suscribir_app(self, waba_id: str, token: str) -> None:
        self.suscritas.append(waba_id)

    def plantillas_de_la_waba(self, waba_id: str, token: str) -> list[dict]:
        self.plantillas_leidas.append((waba_id, token))
        return [
            {
                "id": f"fake-{waba_id}-{i}",
                "name": c["name"],
                "language": c["language"],
                "status": "PENDING",
                "category": c["category"],
                "components": c.get("components", []),
            }
            for i, (w, _t, c) in enumerate(self.plantillas_creadas)
            if w == waba_id
        ]

    def crear_plantilla(self, waba_id: str, token: str, plantilla: dict) -> dict:
        if "RECHAZAR" in str(plantilla):
            raise ErrorMeta("meta_rechazo", "Plantilla de ensayo rechazada")
        self.plantillas_creadas.append((waba_id, token, plantilla))
        return {"id": f"fake-{waba_id}-{len(self.plantillas_creadas) - 1}", "status": "PENDING"}

    def comprobar(self, cuenta: dict, token: str, finalidades: set[str]) -> list[dict]:
        detalle = {
            "token": "Meta acepta el token de este número.",
            "app_suscrita": "La app del bot recibe los avisos de la cuenta.",
            "conectado": "El número está conectado.",
            "coexistencia": "El número sigue en la app WhatsApp Business del celular.",
            "calidad": "Calidad del número: GREEN.",
        }
        locales = {p["clave"]: p for p in puntos_locales(cuenta, finalidades)}
        return [
            _punto(c, False, f"Punto en rojo de ensayo ({c}).")
            if c in self.rojo
            else (_punto(c, True, detalle[c]) if c in detalle else locales[c])
            for c in PUNTOS
        ]


def registro_configurado(settings):
    """El de ensayo salvo `channel_mode=meta`: en `dev` el botón «Conectar número» no sale a internet."""
    if settings.channel_mode != "meta":
        return RegistroMetaFake()
    import httpx

    return RegistroMeta(
        settings.meta_app_id,
        settings.meta_app_secret.get_secret_value(),
        settings.meta_api_version,
        httpx.Client(),
        settings.meta_timeout_s,
    )
