from uuid import UUID


def id_medio(contenido: dict) -> str | None:
    """El medio privado que acompaña al envío: la imagen suelta o la cabecera de una plantilla."""
    if contenido.get("type") == "image":
        return contenido.get("private_media_id")
    if contenido.get("type") == "template" and contenido.get("header_image"):
        return contenido["header_image"].get("private_media_id")
    return None


def cuerpo_escribiendo(mensaje_entrante: str) -> dict:
    """El indicador «escribiendo…» de WhatsApp Cloud: va ligado al mensaje que la persona escribió (lo marca
    como leído) y dura hasta que sale la respuesta o pasan 25 segundos. Solo para texto."""
    return {
        "messaging_product": "whatsapp",
        "status": "read",
        "message_id": mensaje_entrante,
        "typing_indicator": {"type": "text"},
    }


class MetaFake:
    """Canal de ensayo. Nunca llama a Meta ni utiliza un teléfono real."""

    def __init__(self, fallar: bool = False):
        self.fallar = fallar
        # «Escribiendo…» pedidos al canal de ensayo (spec 041): los ids de los mensajes que se atendían.
        self.escribiendo_a: list[str] = []
        self.enviados = {}
        # Imágenes privadas recibidas por el canal de ensayo: bytes, nunca URL.
        self.imagenes = {}

    def enviar(self, envio: dict) -> str:
        if self.fallar:
            raise TimeoutError("Resultado externo desconocido")
        provider_id = f"fake-{UUID(str(envio['id']))}"
        if id_medio(envio["contenido"]):
            medio = envio.get("medio") or {}
            if (
                {"link", "url"} & set(envio["contenido"])
                or str(medio.get("id")) != str(id_medio(envio["contenido"]))
                or not medio.get("contenido")
            ):
                raise ValueError("Imagen sin medio privado resuelto")
            self.imagenes[provider_id] = medio
        self.enviados[provider_id] = envio["contenido"]
        return provider_id

    def escribiendo(self, envio: dict) -> None:
        self.escribiendo_a.append(envio["entrante"])


class RechazoCanal(Exception):
    """Meta rechazó el mensaje de forma definitiva: no salió y repetirlo no cambia el resultado."""

    def __init__(self, motivo: str):
        self.motivo = motivo
        super().__init__(motivo)


# Errores de Graph que significan «no se envió»; cualquier otro resultado se trata como incierto.
RECHAZOS_DEFINITIVOS = {
    131047: "ventana_24h_cerrada",
    131026: "destinatario_no_disponible",
    131051: "tipo_no_soportado",
    # WhatsApp no pudo bajar o no aceptó el archivo: el mensaje no salió (spec 053).
    131052: "archivo_no_descargado",
    131053: "archivo_no_aceptado",
    132000: "plantilla_parametros",
    132012: "plantilla_parametros",
    132001: "plantilla_inexistente",
    132005: "plantilla_texto_largo",
    132007: "plantilla_politica",
    132015: "plantilla_pausada",
    132016: "plantilla_deshabilitada",
    131049: "limite_marketing_meta",
    131050: "destinatario_bloqueo_marketing",
    100: "parametro_invalido",
}


def medio_por_enlace(medio: dict, caption: str | None = None) -> dict:
    """El objeto de Cloud API para un medio que Meta descarga del enlace firmado del CRM (spec 019)."""
    objeto = {"link": medio["link"]}
    if caption:
        objeto["caption"] = caption
    if medio.get("filename"):
        objeto["filename"] = medio["filename"]
    if medio.get("voice"):
        objeto["voice"] = True
    return objeto


def cuerpo_mensaje(envio: dict, media_id: str | None = None) -> dict:
    """Traduce el contenido validado del contrato al cuerpo de Cloud API.

    Las imágenes privadas (la entrada QR) van por id de medio subido; solo la bienvenida (spec 019) va por el
    enlace firmado y vencible del CRM.
    """
    contenido = envio["contenido"]
    base = {
        "messaging_product": "whatsapp",
        "recipient_type": "individual",
        "to": envio["interlocutor"],
        # Meta devuelve este dato en cada acuse: permite conciliar un envío INCIERTO sin repetirlo.
        "biz_opaque_callback_data": str(envio["id"]),
    }
    tipo = contenido["type"]
    if tipo == "text":
        return base | {"type": "text", "text": {"body": contenido["body"], "preview_url": False}}
    if tipo == "template":
        variables = contenido.get("variables") or {}
        orden = sorted(variables, key=lambda k: (not k.isdigit(), int(k) if k.isdigit() else 0, k))
        plantilla = {"name": contenido["name"], "language": {"code": contenido["language"]}}
        componentes = []
        if contenido.get("header_image"):
            if not media_id:
                raise ValueError("Cabecera sin medio subido")
            componentes.append(
                {"type": "header", "parameters": [{"type": "image", "image": {"id": media_id}}]}
            )
        elif contenido.get("header_media"):
            medio = contenido["header_media"]
            componentes.append(
                {
                    "type": "header",
                    "parameters": [{"type": medio["kind"], medio["kind"]: medio_por_enlace(medio)}],
                }
            )
        if orden:
            parametros = [
                {"type": "text", "text": variables[k]} | ({} if k.isdigit() else {"parameter_name": k})
                for k in orden
            ]
            componentes.append({"type": "body", "parameters": parametros})
        # Botones de respuesta rápida con su payload: es lo que vuelve al tocarlos (la entrada de cada día).
        for indice, payload in enumerate(contenido.get("quick_replies") or ()):
            componentes.append(
                {
                    "type": "button",
                    "sub_type": "quick_reply",
                    "index": str(indice),
                    "parameters": [{"type": "payload", "payload": payload}],
                }
            )
        # El botón de URL dinámica va después de las respuestas rápidas (en `continuar_postulacion` es el
        # único): Meta pega el sufijo a la URL aprobada.
        if sufijo := contenido.get("url_button"):
            componentes.append(
                {
                    "type": "button",
                    "sub_type": "url",
                    "index": str(len(contenido.get("quick_replies") or ())),
                    "parameters": [{"type": "text", "text": sufijo}],
                }
            )
        if componentes:
            plantilla["components"] = componentes
        return base | {"type": "template", "template": plantilla}
    if tipo == "image":
        if not media_id:
            raise ValueError("Imagen sin medio subido")
        imagen = {"id": media_id} | ({"caption": contenido["caption"]} if contenido.get("caption") else {})
        return base | {"type": "image", "image": imagen}
    if tipo == "media":
        medio = medio_por_enlace(contenido, contenido.get("caption"))
        return base | {"type": contenido["kind"], contenido["kind"]: medio}
    if tipo == "location":
        campos = ("latitude", "longitude", "name", "address")
        return base | {"type": "location", "location": {k: contenido[k] for k in campos}}
    if tipo == "interactive":
        if contenido.get("rows"):
            filas = [
                {"id": f["id"], "title": f["title"]}
                | ({"description": f["description"]} if f.get("description") else {})
                for f in contenido["rows"]
            ]
            return base | {
                "type": "interactive",
                "interactive": {
                    "type": "list",
                    "body": {"text": contenido["body"]},
                    # Una sola sección sin título: Meta solo exige título cuando hay varias.
                    "action": {"button": contenido["button_text"], "sections": [{"rows": filas}]},
                },
            }
        botones = [
            {"type": "reply", "reply": {"id": b["id"], "title": b["title"]}} for b in contenido["buttons"]
        ]
        return base | {
            "type": "interactive",
            "interactive": {
                "type": "button",
                "body": {"text": contenido["body"]},
                "action": {"buttons": botones},
            },
        }
    raise ValueError("Tipo de contenido no soportado")


class MetaCloud:
    """Canal real de WhatsApp Cloud API. Sólo se construye con channel_mode=meta y token explícito.

    Respeta el contrato del despachador: devuelve el wamid si Meta aceptó; lanza RechazoCanal si
    Meta respondió que no lo enviará; cualquier otra falla (timeout, 5xx, respuesta rara) sube como
    excepción y el envío queda INCIERTO, sin reintento ciego. Las imágenes se suben como bytes
    privados (`/media`) y se envían por id; nunca por enlace público.
    """

    def __init__(self, token: str, version: str, http, timeout_s: float = 10):
        import re

        if not token or not re.fullmatch(r"v\d{1,3}\.\d", version or ""):
            raise ValueError("Canal Meta sin token o versión de API")
        self.token, self.version, self.http, self.timeout = token, version, http, timeout_s

    def _url(self, phone_number_id: str, recurso: str) -> str:
        if not phone_number_id.isdigit():
            raise ValueError("phone_number_id inválido")
        return f"https://graph.facebook.com/{self.version}/{phone_number_id}/{recurso}"

    def _revisar(self, respuesta) -> dict:
        try:
            datos = respuesta.json()
        except ValueError:
            datos = {}
        if respuesta.status_code in (400, 403, 404) and isinstance(datos.get("error"), dict):
            codigo = datos["error"].get("code")
            if codigo in RECHAZOS_DEFINITIVOS:
                raise RechazoCanal(RECHAZOS_DEFINITIVOS[codigo])
        if respuesta.status_code != 200:
            raise RuntimeError(f"Respuesta de canal no concluyente: HTTP {respuesta.status_code}")
        return datos

    def _subir(self, phone_number_id: str, medio: dict, token: str) -> str:
        respuesta = self.http.post(
            self._url(phone_number_id, "media"),
            headers={"Authorization": f"Bearer {token}"},
            data={"messaging_product": "whatsapp", "type": medio["mime"]},
            files={"file": ("entrada.png", medio["contenido"], medio["mime"])},
            timeout=self.timeout,
        )
        media_id = self._revisar(respuesta).get("id")
        if not media_id:
            raise RuntimeError("Subida de medio sin id")
        return media_id

    def enviar(self, envio: dict) -> str:
        phone_number_id = envio["cuenta_externa"]
        # Cada número puede traer su propio token (spec 025); sin él, el global.
        token = envio.get("token") or self.token
        media_id = None
        if id_medio(envio["contenido"]):
            medio = envio.get("medio") or {}
            if str(medio.get("id")) != str(id_medio(envio["contenido"])) or not medio.get("contenido"):
                raise RechazoCanal("medio_no_disponible")
            # Si la subida falla aún no se envió nada: el error es definitivo para este intento.
            try:
                media_id = self._subir(phone_number_id, medio, token)
            except RechazoCanal:
                raise
            except Exception as exc:
                raise RechazoCanal("subida_medio_fallida") from exc
        respuesta = self.http.post(
            self._url(phone_number_id, "messages"),
            headers={"Authorization": f"Bearer {token}"},
            json=cuerpo_mensaje(envio, media_id),
            timeout=self.timeout,
        )
        mensajes = self._revisar(respuesta).get("messages") or []
        if not mensajes or not mensajes[0].get("id"):
            raise RuntimeError("Meta aceptó sin devolver wamid")
        return mensajes[0]["id"]

    def escribiendo(self, envio: dict) -> None:
        """Mejor esfuerzo: si Meta no lo acepta no pasa nada (la pausa de la burbuja sigue ahí)."""
        token = envio.get("token") or self.token
        try:
            self.http.post(
                self._url(envio["cuenta_externa"], "messages"),
                headers={"Authorization": f"Bearer {token}"},
                json=cuerpo_escribiendo(envio["entrante"]),
                timeout=min(self.timeout, 3),
            )
        except Exception:  # noqa: S110
            pass


def canal_configurado(settings, timeout_s=None):
    """MetaFake salvo configuración explícita del canal real. `timeout_s`: otra espera que la de siempre."""
    if settings.channel_mode != "meta":
        return MetaFake()
    import httpx

    from renaser_conversacion.infraestructura.ycloud import SelectorWhatsApp, ycloud_configurado

    espera = timeout_s or settings.meta_timeout_s
    meta = MetaCloud(
        settings.meta_token.get_secret_value(),
        settings.meta_api_version,
        httpx.Client(),
        espera,
    )
    # Cada número sale por su intermediario (`cuenta_canal.via`): Meta directo o YCloud.
    return SelectorWhatsApp(meta, ycloud_configurado(settings, timeout_s=espera))
