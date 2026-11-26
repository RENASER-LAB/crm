"""Elegir cómo pagar (spec 022): Yape, transferencia o banca (CIP de PagoEfectivo) y tarjeta.

Todo es determinista: la persona elige con botones, el CRM arma cada instrucción y el bot la repite tal
cual.
El modelo
no interviene nunca, y menos con el código de Yape.

**El código de Yape es sensible.** Se pide en un mensaje (`celular código`), pero:

- el ingreso lo oculta ANTES de guardar el mensaje (`enmascarar_entrada`): en `mensaje`, en el historial y
para la IA
  solo queda «[datos de Yape ocultos]». Se oculta CUALQUIER mensaje de texto con seis dígitos (aunque vengan
  separados por espacios o guiones, con o sin celular, con «código:» delante) mientras dure la ventana de un
  pago por Yape: desde que el bot pide el código hasta 15 minutos después del último intento;
- el valor real espera, CIFRADO con AES-GCM, en `pago_yape_espera.secreto` hasta que el turno lo toma, lo
  descifra, lo vacía y lo manda al CRM; el worker vacía cualquiera que se haya quedado (`workers.pagos`).
  La clave sale de `CONVERSATION_PAGOS_YAPE_CLAVE` (el API y el worker corren en procesos distintos, así que
  una clave solo en memoria no serviría) y, sin ella, se deriva del secreto de la app de Meta, que ambos
  ya comparten;
- no se escribe en ningún log, ni aquí ni en el cliente del CRM, y el CRM tampoco lo guarda.
"""

import asyncio
import base64
import hashlib
import logging
import re
from datetime import timedelta
from uuid import UUID

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio import grupos
from renaser_conversacion.dominio.captura_pago import CapturasDePago
from renaser_conversacion.dominio.contratos import ContenidoInteractivo, ResolverIdentidad
from renaser_conversacion.dominio.dia_nombrado import sin_tildes
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, ahora
from renaser_conversacion.portero.cifrado import ErrorCifrado, cifrar, descifrar

logger = logging.getLogger("renaser.pagos")

# El mensaje de la persona: celular de 9 dígitos (con o sin +51) y el código de 6, separados.
YAPE_DATOS = re.compile(r"^\s*(?:\+?51[\s-]?)?(9\d{8})[\s,.;:/-]{1,5}(\d{6})\s*$")
OTRO = re.compile(r"^\W*(otro|otra|cancelar|cancela|tarjeta|transferencia|banco|no)\b", re.IGNORECASE)
MASCARA = "[datos de Yape ocultos]"
ESPERA_YAPE = timedelta(minutes=15)

TITULOS = {"YAPE": "Yape", "CIP": "Transferencia/banca", "TARJETA": "Tarjeta"}
EXPLICACION = {
    "YAPE": "Yape: pagas con el código de tu app.",
    "CIP": (
        "Transferencia o banca: te doy un código para pagar desde la app o la banca por internet de "
        "cualquier banco, o en un agente."
    ),
    "TARJETA": "Tarjeta: te mando un enlace de pago.",
}

ENTRADA_LLEGA = "Apenas se confirme tu pago te llega tu entrada por aquí."
SIN_RECORDATORIOS = " No te enviaremos recordatorios."
PEDIR_YAPE = (
    "Para pagar con Yape, escríbeme en un solo mensaje tu celular de Yape y el código de 6 dígitos que "
    "genera tu app, "
    "por ejemplo: 987654321 123456. Tu código no se guarda. Si prefieres otra forma de pago, escribe "
    "«otro»."
)
FORMATO_YAPE = (
    "No pude leer los datos. Escríbeme en un solo mensaje tu celular de Yape (9 dígitos) y el código "
    "de 6 "
    "dígitos, "
    "por ejemplo: 987654321 123456. O escribe «otro» para elegir otra forma de pago."
)
REINTENTO_YAPE = (
    "\n\nEscríbeme otra vez tu celular de Yape y el código nuevo, o escribe «otro» para elegir otra "
    "forma "
    "de pago."
)
PAGO_LLEGO = "¡Tu pago de {importe} llegó con éxito! ✅"
PAGO_LLEGO_SIN_IMPORTE = "¡Tu pago llegó con éxito! ✅"
YAPE_PAGADO = " En un momento te llega tu entrada por aquí."
YA_PAGADO = "Tu pago ya está confirmado ✅. Tu entrada te llega por aquí."
CAPTURA = (
    "Recibimos tu imagen 🙌. Estamos verificando tu pago con el banco; apenas nos llegue la confirmación "
    "te aviso por aquí."
)
ENTRE_CAPTURAS = timedelta(minutes=5)
TIPOS_DE_CAPTURA = ("image", "document")


def texto_de_captura(turno: dict) -> str:
    """Con qué texto se contesta una captura: el editable de la marca (`captura_recibida`) o el de siempre."""
    textos = (((turno.get("marca") or {}).get("agente") or {}).get("textos")) or {}
    propio = str(textos.get("captura_recibida") or "").strip()
    nombre = (turno.get("marca") or {}).get("nombre") or "la marca"
    return propio.replace("{marca}", nombre) if propio else CAPTURA


# Una afirmación de que el pago ya llegó solo la puede hacer el código, con el hecho del CRM (orden
# PAGADA).
_SOBRE_EL_PAGO = re.compile(r"(?i)\b(pago|pagos|abono|dep[oó]sito|transferencia|yape|dinero|plata)\b")
# Verbos de recepción, confirmación o acreditación en pasado o perfecto: lo que solo el CRM puede afirmar.
# No incluye el subjuntivo («cuando se confirme tu pago») ni el gerundio («estamos verificando»).
_VERBOS_DE_PAGO = re.compile(
    r"(?i)\b(recib[ií]|recibi[oó]|recibimos|recibieron|recibido|recibida"
    r"|lleg[oó]|llegaron|llegado|llegada"
    r"|confirm[eé]|confirm[oó]|confirmamos|confirmaron|confirmado|confirmada"
    r"|acredit[oó]|acreditamos|acreditaron|acreditado|acreditada"
    r"|verific[oó]|verificamos|verificado|verificada"
    r"|registr[oó]|registramos|registrado|registrada"
    r"|aprob[oó]|aprobamos|aprobado|aprobada"
    r"|proces[oó]|procesamos|procesado|procesada"
    r"|abon[oó]|abonamos|abonado|abonada|efectu[oó]|efectuado|efectuada"
    r"|exitos[oa]|completad[oa]|realizad[oa]|pagad[oa]|correctamente)\b"
)
# Lo que vuelve condicional, negativo o pregunta a una frase: ahí no se afirma nada.
_NO_AFIRMA = re.compile(
    r"(?i)(\bno\b|todav[ií]a|\ba[uú]n\b|\bsi\b|\bcuando\b|\bapenas\b|en cuanto|hasta que|[?¿]"
    r"|\bpodr[aá]|\bpuede|\bdeber[ií]a|\bespera|verificando|revisa|revisando)"
)
_YA_PAGASTE = re.compile(r"(?i)(?<!si )\bya\s+pagaste|\bpagaste\s+correctamente")


class _AfirmaPago:
    """Invertida (spec 023, revisión): se bloquea CUALQUIER frase que hable del pago con un verbo de
    recepción, confirmación o acreditación («recibí tu pago», «tu pago se acreditó», «pago verificado»…),
    salvo que sea condicional, negativa o una pregunta. Afirmar que el pago ya llegó solo lo puede hacer el
    código, con el hecho del CRM."""

    @staticmethod
    def search(texto: str):
        for frase in re.split(r"[.!\n]+", texto or ""):
            if _NO_AFIRMA.search(frase) and not _YA_PAGASTE.search(frase):
                continue
            if _YA_PAGASTE.search(frase) or (_SOBRE_EL_PAGO.search(frase) and _VERBOS_DE_PAGO.search(frase)):
                return frase
        return None


AFIRMA_PAGO = _AfirmaPago()
SIN_CONFIRMACION = (
    "Todavía no tengo la confirmación de tu pago. Apenas llegue te aviso por aquí; "
    "si ya pagaste, puedes seguir esperando o escribir «persona» para hablar con el equipo."
)
SIN_COBRO = (
    "No pude generar tu forma de pago en este momento. Alguien del equipo te escribe por aquí para ayudarte."
)
SIN_CUPO = "Ya no hay cupo o tu reserva venció, y no se te cobró nada."
NO_RESPONDE = "No pude conectarme con el medio de pago en este momento. Inténtalo de nuevo en unos minutos."
SIN_CONFIRMAR = (
    "No pudimos confirmar tu pago de Yape. No pagues otra vez: una persona del equipo lo revisa y te "
    "avisa "
    "por aquí."
)
RECORDATORIO = "Tu entrada sigue esperando tu pago{monto}."


# ---- elegir el método ESCRIBIENDO (spec 022, revisión): lo decide el código, no la IA ----
_VOCABULARIO = {
    "YAPE": re.compile(r"\b(yap(e|ear|eo|ee|eando|eamos|ea|eas)|yape)\b"),
    "CIP": re.compile(
        r"\b(banco|bancos|banca|transferencia|transferencias|transferir|agente|agentes|app del banco"
        r"|pagoefectivo|pago efectivo|cip|bcp|interbank|bbva|scotiabank|codigo para pagar"
        r"|codigo de pago)\b"
    ),
    "TARJETA": re.compile(r"\b(tarjeta|tarjetas|credito|debito|visa|mastercard|link|enlace)\b"),
}
_PLIN = re.compile(r"\bplin\b")
# «hablar con un agente» pide a una persona, no un método de pago.
_PIDE_PERSONA = re.compile(
    r"\b(hablar|comunicar\w*|pasa\w*)\b.{0,25}\b(agente|asesor|persona|humano|alguien)\b"
)
_NEGADO = re.compile(r"\b(no|ni|tampoco|sin)\b")
_MAXIMO_TEXTO = 220


class MetodoEscrito:
    """Lo que la persona dijo del método: `metodos` (los que nombra), `plin`, `negado` (dijo «no»…)."""

    def __init__(self, metodos: list[str], plin: bool, negado: bool):
        self.metodos, self.plin, self.negado = metodos, plin, negado


def metodo_escrito(texto: str | None) -> MetodoEscrito | None:
    """Detector determinista (sin IA) del método de pago que nombra un texto libre, con el vocabulario
    peruano: yape/yapear/yapeo; banco, banca, transferencia, agente, app del banco, PagoEfectivo, BCP,
    Interbank, BBVA, Scotiabank, «código para pagar»; tarjeta, crédito, débito, visa, mastercard, link,
    enlace; y Plin (que no existe). None si no nombra ninguno."""
    plano = sin_tildes((texto or "").lower()).strip()
    if not plano or len(plano) > _MAXIMO_TEXTO:
        return None
    if _PIDE_PERSONA.search(plano):
        return None
    metodos = [m for m in ("YAPE", "CIP", "TARJETA") if _VOCABULARIO[m].search(plano)]
    plin = bool(_PLIN.search(plano))
    if not metodos and not plin:
        return None
    return MetodoEscrito(metodos, plin, bool(_NEGADO.search(plano)))


# «¿ya me llegó el pago?», «¿y mi entrada?», «ya pagué»: la respuesta es el estado real del CRM.
_PREGUNTA_PAGO = re.compile(
    r"\b(ya\s+(me\s+)?(llego|llegaron|pague|pagamos|page|deposite|transferi|yapee|cancele|abone|hice|realice|envie)"
    r"|(llego|llegaron|recibieron|reciben|recibio|confirmaron|confirmo|vieron|ven)\b.{0,20}\b(pago|yape|deposito|plata|dinero|transferencia)"
    r"|(mi|la|su)\s+entrada|(ya\s+)?(estoy|esta|quede|queda)\s+(confirmad[oa]|inscrit[oa]|list[oa])"
    r"|confirmacion\s+(del|de)\s+(pago|banco)|ya\s+(esta|quedo)\s+(mi\s+)?(pago|todo)"
    r"|mande\s+(el\s+)?(comprobante|voucher|captura)|me\s+(mandas|envias|pasas)\s+(mi\s+)?entrada)\b"
)


def pregunta_por_el_pago(texto: str | None) -> bool:
    """True si la persona pregunta si ya se registró su pago o dónde está su entrada."""
    plano = sin_tildes((texto or "").lower())
    return len(plano) <= _MAXIMO_TEXTO and bool(_PREGUNTA_PAGO.search(plano))


TODAVIA_NO = (
    "Todavía no vemos tu pago. Apenas nos llegue la confirmación del banco te aviso por aquí y te mando tu "
    "entrada."
)
VARIOS_METODOS = "Me nombraste más de una forma de pago; elige una con los botones. "
NO_DISPONIBLE_METODO = "Por ahora no tenemos {metodo} disponible. Elige una de estas opciones. "
SIN_PLIN = "Por ahora Plin no está disponible. Puedes pagar con Yape u otra opción. "
NOMBRE_METODO = {"YAPE": "Yape", "CIP": "transferencia o banca", "TARJETA": "tarjeta"}


class PropuestaSilenciosa(Propuesta):
    """Un turno que se da por atendido sin escribirle a la persona (`Cola.completar` no manda nada)."""

    silencio: bool = True


def sin_afirmar_pago(propuesta: Propuesta) -> Propuesta:
    """Guardia: ninguna respuesta que no venga de la confirmación del CRM puede decir que el pago ya
    llegó.

    La IA (o cualquier texto libre) no tiene ese dato; solo los textos deterministas con motivo
    `pago_confirmado…`
    lo afirman, y solo después de que el CRM tiene la orden en PAGADA."""
    if propuesta.motivo.startswith("pago_confirmado") or not AFIRMA_PAGO.search(propuesta.respuesta):
        return propuesta
    cambios: dict = {"respuesta": SIN_CONFIRMACION, "motivo": "pago_sin_afirmar:" + propuesta.motivo}
    contenido = getattr(propuesta, "contenido", None)
    if contenido is not None:
        cambios["contenido"] = contenido.model_copy(update={"body": SIN_CONFIRMACION})
    return propuesta.model_copy(update=cambios)


class PropuestaMenuPago(Propuesta):
    """Botones armados por el código con lo que el CRM dice que la cuenta ofrece; nunca por el modelo."""

    contenido: ContenidoInteractivo
    # Lo que se guarda para el recordatorio de una sola vez: los mismos botones y el importe.
    recordatorio: dict | None = None


def _monto(monto: str | None, moneda: str | None) -> str:
    if not monto:
        return ""
    return f" (S/ {monto})" if (moneda or "PEN") == "PEN" else f" ({moneda} {monto})"


def menu(
    registro_id: UUID,
    campana_id: UUID | None,
    metodos: list[str],
    intro: str,
    monto: str | None = None,
    moneda: str | None = None,
    motivo: str = "pago_elegir_metodo",
) -> PropuestaMenuPago:
    """«¿Cómo prefieres pagar?» con un botón por método que la cuenta de cobro ofrece (hasta 3: caben en
    botones)."""
    orden = [m for m in ("YAPE", "CIP", "TARJETA") if m in metodos]
    sufijo = f":{campana_id}" if campana_id else ""
    cuerpo = f"{intro}¿Cómo prefieres pagar{_monto(monto, moneda)}?"
    if len(orden) > 1:
        cuerpo += "\n\n" + "\n".join("• " + EXPLICACION[m] for m in orden)
    contenido = ContenidoInteractivo(
        type="interactive",
        body=cuerpo[:1024],
        buttons=[{"id": f"pago:{m}:{registro_id}{sufijo}", "title": TITULOS[m]} for m in orden],
    )
    return PropuestaMenuPago(
        respuesta=contenido.body,
        contenido=contenido,
        motivo=motivo,
        recordatorio={
            "buttons": [b.model_dump() for b in contenido.buttons],
            "monto": _monto(monto, moneda),
            "importe": f"S/ {monto}" if monto and (moneda or "PEN") == "PEN" else None,
        },
    )


def anotar_menu(
    conn, conversacion_id: UUID, registro_id: UUID, campana_id: UUID | None, menu_: PropuestaMenuPago
) -> None:
    """Se le mostró el menú: queda pendiente de elegir (para el recordatorio de una sola vez)."""
    conn.execute(
        """INSERT INTO pago_eleccion(conversacion_id,registro_id,campana_id,contenido) VALUES(%s,%s,%s,%s)
        ON CONFLICT(conversacion_id) DO UPDATE SET registro_id=EXCLUDED.registro_id,
        campana_id=EXCLUDED.campana_id,contenido=EXCLUDED.contenido,estado='ELEGIR',creada_en=now(),recordada_en=NULL""",
        (conversacion_id, registro_id, campana_id, Jsonb(menu_.recordatorio)),
    )


CELULAR_EN_TEXTO = re.compile(r"(?<!\d)(?:\+?51[\s-]?)?(9\d{8})(?!\d)")
# Seis dígitos, pegados o separados por un espacio o un guion («123456», «123 456», «12-34-56»);
# nunca parte de un número más largo.
SEIS_DIGITOS = re.compile(r"(?<!\d)(\d(?:[ \-]?\d){5})(?!\d)")


def extraer_yape(texto: str) -> tuple[str | None, str | None]:
    """El celular de Yape (si viene) y los seis dígitos del código (si vienen), en cualquier formato."""
    celular, resto = None, texto
    m = CELULAR_EN_TEXTO.search(texto)
    if m:
        celular, resto = m.group(1), texto[: m.start()] + " " + texto[m.end() :]
    c = SEIS_DIGITOS.search(resto)
    return celular, re.sub(r"\D", "", c.group(1)) if c else None


def _clave(settings) -> str:
    explicita = settings.pagos_yape_clave.get_secret_value()
    if explicita:
        return explicita
    base = settings.meta_app_secret.get_secret_value().encode()
    return base64.b64encode(hashlib.sha256(b"renaser-yape:" + base).digest()).decode()


def sellar(settings, celular: str | None, codigo: str) -> str:
    """El celular y el código cifrados (AES-GCM) para guardarlos hasta que el turno los use."""
    return base64.b64encode(cifrar(_clave(settings), f"{celular or ''}|{codigo}")).decode()


def abrir(settings, sellado: str) -> tuple[str, str] | None:
    """Lo contrario de `sellar`. @return (celular, código), o None si no se puede abrir."""
    try:
        celular, codigo = descifrar(_clave(settings), base64.b64decode(sellado)).split("|")
    except (ErrorCifrado, ValueError):
        return None
    return celular, codigo


def enmascarar_entrada(conn, conversacion_id: UUID, entrada, settings) -> tuple[str, dict] | None:
    """Llamada por el ingreso, antes de guardar el mensaje. Mientras haya un pago por Yape en curso (desde que
    el bot pide el código hasta 15 minutos después del último intento), cualquier mensaje de texto con seis
    dígitos se guarda sin ellos (en `mensaje`, en el historial y para la IA solo queda «[datos de Yape
    ocultos]»); el valor real queda CIFRADO en `pago_yape_espera.secreto` solo hasta que el turno lo use. Si
    no, devuelve None y el mensaje se guarda como siempre."""
    if entrada.tipo != "text" or not entrada.texto:
        return None
    celular, codigo = extraer_yape(entrada.texto)
    if codigo is None:
        return None
    sellado = sellar(settings, celular, codigo)
    guardado = conn.execute(
        """UPDATE pago_yape_espera SET secreto=%s,secreto_en=now(),expira_en=now()+interval '15 minutes'
        WHERE conversacion_id=%s AND expira_en>now() RETURNING 1""",
        (sellado, conversacion_id),
    ).fetchone()
    if not guardado:
        # Sin ventana de Yape abierta pero con un cobro pendiente (vio el menú o ya eligió otra forma de
        # pago): ese grupo de seis dígitos también se oculta, y el celular + código se leen como la
        # intención de pagar con Yape (el turno decide si Yape está activo).
        guardado = conn.execute(
            """INSERT INTO pago_yape_espera(conversacion_id,registro_id,campana_id,expira_en,secreto,
            secreto_en,abierta)
            SELECT conversacion_id,registro_id,campana_id,now()+interval '15 minutes',%s,now(),true
            FROM pago_eleccion WHERE conversacion_id=%s AND estado<>'PAGADO'
            ON CONFLICT(conversacion_id) DO UPDATE SET registro_id=EXCLUDED.registro_id,
            campana_id=EXCLUDED.campana_id,creada_en=now(),expira_en=EXCLUDED.expira_en,
            secreto=EXCLUDED.secreto,secreto_en=EXCLUDED.secreto_en,abierta=true
            RETURNING 1""",
            (sellado, conversacion_id),
        ).fetchone()
    if not guardado:
        return None
    return MASCARA, _sustituir(entrada.contenido, entrada.texto)


def _sustituir(valor, original: str):
    if isinstance(valor, dict):
        return {k: _sustituir(v, original) for k, v in valor.items()}
    if isinstance(valor, list):
        return [_sustituir(v, original) for v in valor]
    if isinstance(valor, str) and valor == original:
        return MASCARA
    return valor


class MetodosDePago:
    """El paso del turno que atiende los botones `pago:…` y la respuesta con los datos de Yape."""

    MODELO = "pago-metodos-v1"

    def __init__(self, almacen, herramientas, capturas=None):
        self.almacen = almacen
        self.herramientas = herramientas
        # Spec 042: las capturas de pago se registran aquí; sin canal ni almacén privado, sin imagen.
        self.capturas = capturas or CapturasDePago(almacen)

    async def atender(self, turno) -> Propuesta | None:
        if (
            getattr(self.herramientas, "crm", None) is None
            or not turno["entradas"]
            or turno.get("proveedor", "whatsapp") != "whatsapp"
        ):
            return None
        mensaje = turno["entradas"][-1]
        if turno["cuenta_id"] not in self.herramientas.crm.cuentas:
            return None
        boton = grupos.opcion_elegida(mensaje["contenido"])
        if boton.startswith("pago:"):
            return await self._elegido(turno, mensaje, boton)
        if mensaje["tipo"] == "text":
            propuesta = await self._respuesta_a_yape(turno, mensaje)
            if propuesta is not None:
                return propuesta
            return await self._texto_con_cobro_pendiente(turno, mensaje)
        return None

    # ---- texto libre con un cobro pendiente ----
    def _eleccion(self, turno) -> dict | None:
        with self.almacen.conexion() as conn:
            return conn.execute(
                "SELECT registro_id,campana_id,estado,contenido FROM pago_eleccion WHERE conversacion_id=%s",
                (turno["id"],),
            ).fetchone()

    async def _texto_con_cobro_pendiente(self, turno, mensaje) -> Propuesta | None:
        """Lo que la persona escribe con un cobro pendiente: «¿ya me llegó el pago?» o «mi entrada» se
        contestan con el estado real del CRM; un texto que nombra un método, con el menú a la vista, vale como
        el botón; y «quiero inscribirme» de quien ya se inscribió no vuelve a ofrecer la inscripción. Todo
        determinista: el modelo no decide nada de esto."""
        texto = mensaje["texto"] or ""
        fila = await asyncio.to_thread(self._eleccion, turno)
        if pregunta_por_el_pago(texto):
            return await self._estado_del_pago(turno, mensaje, fila)
        if fila is None or fila["estado"] == "PAGADO":
            return None
        dicho = metodo_escrito(texto)
        if dicho is not None:
            return await self._elegido_escribiendo(turno, mensaje, fila, dicho)
        if turno.get("intencion") == "inscribir":
            # Ya está inscrita: nada de volver al aviso de consentimiento.
            return await self._estado_del_pago(turno, mensaje, fila, ya_inscrita=True)
        return None

    async def ya_inscrita_con_pago_pendiente(self, turno) -> Propuesta | None:
        """Pidió inscribirse (con palabras, no con un botón) quien ya se inscribió y debe su pago: se le
        recuerda cómo pagar en vez de repetirle el aviso de consentimiento. None si no aplica."""
        if (
            getattr(self.herramientas, "crm", None) is None
            or not turno["entradas"]
            or turno.get("proveedor", "whatsapp") != "whatsapp"
            or turno["cuenta_id"] not in self.herramientas.crm.cuentas
        ):
            return None
        mensaje = turno["entradas"][-1]
        if mensaje["tipo"] != "text" or grupos.opcion_elegida(mensaje["contenido"]):
            return None
        fila = await asyncio.to_thread(self._eleccion, turno)
        if fila is None or fila["estado"] == "PAGADO":
            return None
        return await self._estado_del_pago(turno, mensaje, fila, ya_inscrita=True)

    async def _pendientes(self, turno, mensaje):
        """(identidad, registros) del CRM, o None si no se pudo saber."""
        try:
            async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                identidad = await self.herramientas.crm.resolver_identidad(
                    ResolverIdentidad(
                        subject_ref=self.herramientas._sujeto(turno, mensaje), proposito="CONSULTAR_REGISTRO"
                    )
                )
                if identidad.estado != "VINCULADA":
                    return None
                return identidad, (await self.herramientas.crm.registros(identidad, limit=100))["items"]
        except (ErrorDominio, TimeoutError):
            return None

    async def _estado_del_pago(self, turno, mensaje, fila, ya_inscrita: bool = False) -> Propuesta | None:
        sabido = await self._pendientes(turno, mensaje)
        if sabido is None:
            return None
        identidad, registros = sabido
        if fila is not None and fila["registro_id"] in [r.registro_id for r in registros]:
            registros = [r for r in registros if r.registro_id == fila["registro_id"]]
        pendiente = next((r for r in registros if r.pago_pendiente), None)
        if pendiente is not None:
            return await self._todavia_no(turno, identidad, pendiente, fila, ya_inscrita)
        if ya_inscrita:
            return None
        pagado = next((r for r in registros if r.pago_confirmado), None)
        if pagado is None and (fila is None or fila["estado"] != "PAGADO"):
            return None
        return await self._ya_pagado(turno, mensaje)

    async def _ya_pagado(self, turno, mensaje) -> Propuesta:
        """Pagó: se le confirma (el CRM lo dice) y se le ofrece su entrada con el botón, sin derivar."""
        oferta = None
        try:
            oferta = await self.herramientas._ofrecer_entrada(turno, mensaje)
        except Exception:  # noqa: BLE001 - la entrada es un extra: la confirmación sale igual
            logger.warning("pagos.oferta_entrada_fallo conversacion=%s", turno["id"])
        if oferta is not None and getattr(oferta, "contenido", None) is not None:
            cuerpo = "Tu pago ya está confirmado ✅. " + oferta.contenido.body
            return oferta.model_copy(
                update={
                    "respuesta": cuerpo[:1024],
                    "contenido": oferta.contenido.model_copy(update={"body": cuerpo[:1024]}),
                    "motivo": "pago_confirmado_consulta",
                }
            )
        return Propuesta(respuesta=YA_PAGADO, motivo="pago_confirmado_consulta")

    async def _todavia_no(self, turno, identidad, registro, fila, ya_inscrita: bool) -> Propuesta:
        """Pago pendiente: «todavía no vemos tu pago» + cómo pagar (la instrucción con su vencimiento) o el
        menú si aún no eligió."""
        cabeza = ("Ya estás inscrita en el evento: solo falta tu pago. " if ya_inscrita else "") + TODAVIA_NO
        contenido = (fila or {}).get("contenido") or {}
        if fila is not None and fila["estado"] == "ELEGIDO" and contenido.get("instruccion"):
            return Propuesta(
                respuesta=f"{cabeza}\n\n{contenido['instruccion']}"[:1024],
                motivo="pago_pendiente_consulta",
            )
        if fila is not None:
            return await self._menu_otra_vez(
                turno, None, fila["registro_id"], fila["campana_id"], cabeza + "\n\n", identidad=identidad
            )
        return Propuesta(respuesta=cabeza, motivo="pago_pendiente_consulta")

    async def _elegido_escribiendo(self, turno, mensaje, fila, dicho: MetodoEscrito) -> Propuesta | None:
        """Un texto que nombra un método, con el menú ofrecido: vale como pulsar ese botón (si la cuenta lo
        tiene activo). Dos métodos, una negación o uno que no existe vuelven a mostrar el menú."""
        registro_id, campana_id = fila["registro_id"], fila["campana_id"]
        try:
            async with asyncio.timeout(min(8, self.almacen.settings.lease_seconds - 3)):
                identidad, registro = await self.herramientas._registro(
                    self.herramientas._sujeto(turno, mensaje), registro_id
                )
                if not getattr(registro, "pago_pendiente", None):
                    return None
                cobro = await self.herramientas.crm.cobro(identidad, registro_id, campana_id)
        except (ErrorDominio, TimeoutError):
            return None
        activos = [m for m in cobro.metodos if m in ("YAPE", "CIP", "TARJETA")]
        if not activos:
            return None
        intro = ""
        elegido = None
        if dicho.plin and not dicho.metodos:
            intro = SIN_PLIN
        elif dicho.plin or len(dicho.metodos) > 1 or dicho.negado:
            intro = VARIOS_METODOS
        elif dicho.metodos[0] not in activos:
            intro = NO_DISPONIBLE_METODO.format(metodo=NOMBRE_METODO[dicho.metodos[0]])
        else:
            elegido = dicho.metodos[0]
        if elegido is not None:
            sufijo = f":{campana_id}" if campana_id else ""
            return await self._elegido(turno, mensaje, f"pago:{elegido}:{registro_id}{sufijo}")
        propuesta = menu(registro_id, campana_id, activos, intro, cobro.monto, cobro.moneda)
        await asyncio.to_thread(self._anotar, turno, registro_id, campana_id, propuesta)
        return propuesta

    # ---- botones ----
    async def _elegido(self, turno, mensaje, boton: str) -> Propuesta:
        partes = boton.split(":")
        try:
            metodo, registro_id = partes[1], UUID(partes[2])
            campana_id = UUID(partes[3]) if len(partes) > 3 else None
            if metodo not in ("YAPE", "CIP", "TARJETA"):
                raise ValueError(metodo)
        except (ValueError, IndexError):
            return Propuesta(respuesta=SIN_COBRO, derivar=True, motivo="pago_boton_invalido")
        try:
            async with asyncio.timeout(min(8, self.almacen.settings.lease_seconds - 3)):
                identidad, registro = await self.herramientas._registro(
                    self.herramientas._sujeto(turno, mensaje), registro_id
                )
                if metodo == "YAPE":
                    await asyncio.to_thread(self._esperar_yape, turno, registro_id, campana_id)
                    return Propuesta(respuesta=PEDIR_YAPE, motivo="pago_pide_yape")
                pago = await self.herramientas.crm.cobro_metodo(identidad, registro_id, metodo, campana_id)
        except (ErrorDominio, TimeoutError):
            return Propuesta(respuesta=SIN_COBRO, derivar=True, motivo="pago_sin_crm")
        return await self._respuesta(turno, identidad, registro, registro_id, campana_id, pago, metodo)

    def _esperar_yape(self, turno, registro_id: UUID, campana_id: UUID | None) -> None:
        with self.almacen.conexion() as conn:
            conn.execute(
                """INSERT INTO pago_yape_espera(conversacion_id,registro_id,campana_id,expira_en)
                VALUES(%s,%s,%s,%s) ON CONFLICT(conversacion_id) DO UPDATE SET
                registro_id=EXCLUDED.registro_id,
                campana_id=EXCLUDED.campana_id,creada_en=now(),expira_en=EXCLUDED.expira_en,secreto=NULL,secreto_en=NULL,
                abierta=true""",
                (turno["id"], registro_id, campana_id, ahora() + ESPERA_YAPE),
            )
            conn.execute(
                "UPDATE pago_eleccion SET estado='ELEGIDO' WHERE conversacion_id=%s AND estado<>'PAGADO'",
                (turno["id"],),
            )

    # ---- el mensaje con los datos de Yape ----
    def _tomar_espera(self, turno) -> dict | None:
        """La espera vigente de esta conversación y, si ya llegó, el secreto (que se vacía al tomarlo)."""
        with self.almacen.conexion() as conn:
            conn.execute(
                "DELETE FROM pago_yape_espera WHERE conversacion_id=%s AND expira_en<=now()", (turno["id"],)
            )
            fila = conn.execute(
                """UPDATE pago_yape_espera SET secreto=NULL,secreto_en=NULL,
                expira_en=GREATEST(expira_en,now()+interval '15 minutes')
                WHERE conversacion_id=%s AND abierta
                RETURNING registro_id,campana_id,
                (SELECT secreto FROM pago_yape_espera WHERE conversacion_id=%s) AS secreto""",
                (turno["id"], turno["id"]),
            ).fetchone()
        return fila

    def _cerrar_espera(self, turno) -> None:
        with self.almacen.conexion() as conn:
            # Queda cerrada, no se borra: marca los 15 min tras el último intento en que se sigue ocultando.
            conn.execute(
                """UPDATE pago_yape_espera SET abierta=false,secreto=NULL,secreto_en=NULL,
                expira_en=now()+interval '15 minutes' WHERE conversacion_id=%s""",
                (turno["id"],),
            )

    async def _respuesta_a_yape(self, turno, mensaje) -> Propuesta | None:
        espera = await asyncio.to_thread(self._tomar_espera, turno)
        if espera is None:
            return None
        registro_id, campana_id = espera["registro_id"], espera["campana_id"]
        if not espera["secreto"]:
            if OTRO.match(mensaje["texto"] or ""):
                await asyncio.to_thread(self._cerrar_espera, turno)
                return await self._menu_otra_vez(turno, mensaje, registro_id, campana_id, "")
            # Solo se insiste si parece un intento de dar el código; lo demás sigue su camino normal.
            if re.search(r"\d{6}", mensaje["texto"] or ""):
                return Propuesta(respuesta=FORMATO_YAPE, motivo="pago_yape_formato")
            return None
        abierto = abrir(self.almacen.settings, espera["secreto"])
        if abierto is None or not abierto[0]:
            # Llegó el código sin el celular (o no se pudo abrir): se pide todo junto, en un solo mensaje.
            return Propuesta(respuesta=FORMATO_YAPE, motivo="pago_yape_formato")
        celular, codigo = abierto
        try:
            async with asyncio.timeout(self.almacen.settings.lease_seconds - 3):
                identidad, registro = await self.herramientas._registro(
                    self.herramientas._sujeto(turno, mensaje), registro_id
                )
                pago = await self.herramientas.crm.cobro_metodo(
                    identidad, registro_id, "YAPE", campana_id, yape=(celular, codigo)
                )
        except (ErrorDominio, TimeoutError):
            # No sabemos si el CRM llegó a cobrar: no se repite solo ni se pide el código otra vez.
            await asyncio.to_thread(self._cerrar_espera, turno)
            logger.error("pagos.yape_sin_confirmar conversacion=%s", turno["id"])
            return Propuesta(respuesta=SIN_CONFIRMAR, derivar=True, motivo="pago_yape_sin_confirmar")
        finally:
            celular = codigo = None  # noqa: F841 - el código no se queda en memoria más de lo necesario
        return await self._respuesta(turno, identidad, registro, registro_id, campana_id, pago, "YAPE")

    # ---- qué se le dice según el CRM ----
    async def _respuesta(
        self, turno, identidad, registro, registro_id, campana_id, pago, metodo
    ) -> Propuesta:
        sin_mensajes = bool(getattr(registro, "sin_mensajes", False))
        extra = SIN_RECORDATORIOS if sin_mensajes else ""
        if pago.estado == "PAGADO":
            await asyncio.to_thread(self._cerrar_espera, turno)
            importe = await asyncio.to_thread(self._marcar_pagado, turno)
            if metodo == "YAPE":
                llego = PAGO_LLEGO.format(importe=importe) if importe else PAGO_LLEGO_SIN_IMPORTE
                texto = llego + YAPE_PAGADO
            else:
                texto = YA_PAGADO
            return Propuesta(respuesta=texto + extra, motivo="pago_confirmado_yape")
        if pago.estado == "LISTA" and pago.texto:
            await asyncio.to_thread(self._elegido_ya, turno, pago.texto)
            return Propuesta(
                respuesta=f"{pago.texto}\n\n{ENTRADA_LLEGA}{extra}",
                motivo=f"pago_{metodo.lower()}_instruccion",
            )
        if pago.estado == "RECHAZADO" and pago.puede_reintentar:
            return Propuesta(
                respuesta=(pago.texto or FORMATO_YAPE) + REINTENTO_YAPE, motivo="pago_yape_rechazado"
            )
        if pago.estado in ("RECHAZADO", "INTENTOS_AGOTADOS", "METODO_NO_DISPONIBLE"):
            await asyncio.to_thread(self._cerrar_espera, turno)
            return await self._menu_otra_vez(
                turno,
                None,
                registro_id,
                campana_id,
                (pago.texto + "\n\n") if pago.texto else "",
                identidad=identidad,
                sin=metodo,
            )
        if pago.estado == "EN_REVISION":
            await asyncio.to_thread(self._cerrar_espera, turno)
            return Propuesta(respuesta=pago.texto or SIN_CONFIRMAR, derivar=True, motivo="pago_en_revision")
        if pago.estado == "SIN_CUPO":
            # Sin cupo o con la reserva vencida: no se cobró nada ni se ofrece otra forma de pagar esa
            # orden.
            await asyncio.to_thread(self._cerrar_espera, turno)
            await asyncio.to_thread(self._elegido_ya, turno)
            from renaser_conversacion.dominio.operaciones import texto_sin_aforo_de  # noqa: PLC0415 - ciclo

            # Un solo «no hay aforo» para todo el bot (spec 023): con los datos del CRM o el texto de siempre.
            texto = texto_sin_aforo_de(pago) if (pago.campana or pago.nombre) else (pago.texto or SIN_CUPO)
            return Propuesta(respuesta=texto, motivo="pago_sin_cupo")
        if pago.estado == "PROVEEDOR_NO_RESPONDE":
            return Propuesta(respuesta=NO_RESPONDE, motivo="pago_proveedor_no_responde")
        return Propuesta(respuesta=SIN_COBRO, derivar=True, motivo="pago_" + pago.estado.lower())

    def _marcar_pagado(self, turno) -> str | None:
        """El CRM confirmó el pago: se avisa una sola vez (el worker no lo repite). @return el importe,
        si se mostró."""
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                "UPDATE pago_eleccion SET estado='PAGADO' WHERE conversacion_id=%s RETURNING contenido",
                (turno["id"],),
            ).fetchone()
        return ((fila or {}).get("contenido") or {}).get("importe")

    # ---- capturas de pantalla ----
    async def captura(self, turno) -> Propuesta | None:
        """Una imagen o un documento con un pago pendiente: se registra y pasa a una persona. NUNCA confirma
        el pago, ni amplía la reserva ni el vencimiento; las capturas repetidas no generan más mensajes. Sin
        pago pendiente: flujo normal."""
        if (
            getattr(self.herramientas, "crm", None) is None
            or not turno["entradas"]
            or turno.get("proveedor", "whatsapp") != "whatsapp"
        ):
            return None
        mensaje = turno["entradas"][-1]
        if (
            mensaje.get("tipo") not in ("image", "document")
            or turno["cuenta_id"] not in self.herramientas.crm.cuentas
        ):
            return None
        try:
            async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                identidad = await self.herramientas.crm.resolver_identidad(
                    ResolverIdentidad(
                        subject_ref=self.herramientas._sujeto(turno, mensaje), proposito="CONSULTAR_REGISTRO"
                    )
                )
                if identidad.estado != "VINCULADA":
                    return None
                registros = (await self.herramientas.crm.registros(identidad, limit=100))["items"]
        except (ErrorDominio, TimeoutError):
            return None
        if not any(r.pago_pendiente for r in registros):
            return None
        for adjunto in (e for e in turno["entradas"] if e.get("tipo") in TIPOS_DE_CAPTURA):
            await self.capturas.registrar(turno, adjunto)
        if await asyncio.to_thread(self._tocar_captura, turno):
            # Spec 042 (R22): la captura siempre pasa a una persona; el bot nunca la valida.
            return Propuesta(respuesta=texto_de_captura(turno), derivar=True, motivo="captura_pago")
        return PropuestaSilenciosa(respuesta="-", motivo="pago_captura_repetida")

    def _tocar_captura(self, turno) -> bool:
        """True si hay que contestar (la primera, o pasados unos minutos de la última contestación)."""
        with self.almacen.conexion() as conn:
            fila = conn.execute(
                """INSERT INTO pago_captura(conversacion_id) VALUES(%s) ON CONFLICT(conversacion_id)
                DO UPDATE SET respondida_en=now() WHERE pago_captura.respondida_en < now() -
                make_interval(secs => %s)
                RETURNING 1""",
                (turno["id"], ENTRE_CAPTURAS.total_seconds()),
            ).fetchone()
        return fila is not None

    def _elegido_ya(self, turno, instruccion: str | None = None) -> None:
        """Eligió: se guarda la instrucción que se le dio (con su vencimiento) para repetírsela."""
        with self.almacen.conexion() as conn:
            conn.execute(
                """UPDATE pago_eleccion SET estado='ELEGIDO',
                contenido=coalesce(contenido,'{}'::jsonb) || %s::jsonb
                WHERE conversacion_id=%s AND estado<>'PAGADO'""",
                (Jsonb({"instruccion": instruccion} if instruccion else {}), turno["id"]),
            )

    async def _menu_otra_vez(self, turno, mensaje, registro_id, campana_id, intro, identidad=None, sin=None):
        """Muestra de nuevo las formas de pago (menos la que acaba de fallar) con los datos que da el
        CRM."""
        try:
            async with asyncio.timeout(min(6, self.almacen.settings.lease_seconds - 3)):
                if identidad is None:
                    identidad, _ = await self.herramientas._registro(
                        self.herramientas._sujeto(turno, mensaje or turno["entradas"][-1]), registro_id
                    )
                cobro = await self.herramientas.crm.cobro(identidad, registro_id, campana_id)
        except (ErrorDominio, TimeoutError):
            return Propuesta(respuesta=SIN_COBRO, derivar=True, motivo="pago_sin_crm")
        metodos = [m for m in cobro.metodos if m != sin] or ["TARJETA"]
        propuesta = menu(registro_id, campana_id, metodos, intro, cobro.monto, cobro.moneda)
        await asyncio.to_thread(self._anotar, turno, registro_id, campana_id, propuesta)
        return propuesta

    def _anotar(self, turno, registro_id, campana_id, propuesta) -> None:
        with self.almacen.conexion() as conn:
            anotar_menu(conn, turno["id"], registro_id, campana_id, propuesta)


__all__ = [
    "MetodosDePago",
    "enmascarar_entrada",
    "menu",
    "anotar_menu",
    "PropuestaMenuPago",
    "ResolverIdentidad",
]
