"""Redes sociales en el bot (spec 014): ingreso de eventos del portero y acuse de sus envíos.

El portero recibe los webhooks de Instagram/Messenger, resuelve los comentarios con sus reglas y solo
le pasa al bot lo que abre o continúa una conversación (`MENSAJE`, `BOTON`, `DISPARO`). El bot sigue
siendo el único emisor:
decide con la política común y escribe un `envio` con `destino_remoto='portero'`; el portero lo ejecuta.
WhatsApp no pasa por aquí.
"""

from datetime import timedelta

from psycopg.types.json import Jsonb

from renaser_conversacion.dominio.atencion import auditar
from renaser_conversacion.dominio.campanas import CODIGO_CAMPANA, codigo_en, registrar_atribucion
from renaser_conversacion.dominio.contratos import (
    AcuseRemoto,
    EventoRed,
    HistorialRed,
    ResultadoAcuse,
    ResultadoHistorial,
)
from renaser_conversacion.dominio.envios_crm import EnviosCRM
from renaser_conversacion.dominio.modelos import ErrorDominio, ahora, digest, nuevo_id
from renaser_conversacion.dominio.politica import es_baja
from renaser_conversacion.dominio.vinculo_red import revocar_por_aviso, suprimida, telefono_vinculado
from renaser_conversacion.infraestructura.autenticacion import Autenticacion
from renaser_conversacion.infraestructura.postgres import bloquear_sujeto, eliminado_despues

VENTANA_PRIVADA = timedelta(days=7)
MAX_TEXTO_RED = 1000  # tope de un mensaje directo de Instagram/Messenger
VENTANA_MENSAJE = timedelta(hours=24)
VIGENCIA_ENVIO = timedelta(minutes=10)


def interlocutor_red(red: str, id_externo: str) -> str:
    """Las personas de redes se guardan como `<red>:<id>`: nunca chocan con un número de teléfono."""
    return f"{red.lower()}:{id_externo}"


def adaptar_contenido(contenido: dict) -> dict:
    """Capacidades de las redes: hasta 3 botones de 20 caracteres, sin listas ni plantillas."""
    tipo = contenido.get("type")
    if tipo == "text":
        return {"type": "text", "body": contenido["body"][:MAX_TEXTO_RED]}
    if tipo == "interactive":
        if contenido.get("buttons"):
            botones = [{"id": b["id"], "title": b["title"][:20]} for b in contenido["buttons"][:3]]
            return {"type": "interactive", "body": contenido["body"][:MAX_TEXTO_RED], "buttons": botones}
        lineas = [f"{i}. {r['title']}" for i, r in enumerate(contenido.get("rows") or [], 1)]
        return {"type": "text", "body": "\n".join([contenido["body"], *lineas])[:MAX_TEXTO_RED]}
    return {
        "type": "text",
        "body": str(contenido.get("body") or contenido.get("caption") or "")[:MAX_TEXTO_RED],
    }


def contenido_de_disparo(texto: str, botones: list[dict]) -> dict:
    """Respuesta privada tras un comentario: botones de respuesta si los hay; un botón de enlace se vuelve
    texto con el enlace (el portero no promete botones de URL)."""
    respuestas = [b for b in botones if b.get("payload")]
    enlaces = [b for b in botones if b.get("url") and not b.get("payload")]
    cuerpo = "\n".join([texto, *[f"{b['titulo']}: {b['url']}" for b in enlaces]])
    if respuestas and len(cuerpo) <= 1024:
        return {
            "type": "interactive",
            "body": cuerpo,
            "buttons": [{"id": b["payload"][:256], "title": b["titulo"][:20]} for b in respuestas[:3]],
        }
    return {"type": "text", "body": cuerpo[:MAX_TEXTO_RED]}


def _codigo_de_la_cuenta(conn, convo, evento, texto: str) -> str | None:
    """La campaña de la cuenta (spec 016) como evidencia de campaña, la primera vez que esta conversación la
    ve.

    Es como si la persona hubiera escrito `(c:código)`: el recorrido de la spec 012 arranca y el enlace a
    WhatsApp lleva el código. Una sola vez por campaña: repetirla en cada mensaje reiniciaría el recorrido.
    Un código que la persona escribió ella misma manda; uno que no tiene la forma de una campaña no se usa
    (nunca rompe el ingreso)."""
    if evento.tipo != "MENSAJE" or not evento.campana_codigo or codigo_en(texto):
        return None
    codigo = evento.campana_codigo.strip().lower()
    if not CODIGO_CAMPANA.fullmatch(codigo):
        return None
    ya = conn.execute(
        "SELECT 1 FROM atribucion_campana WHERE conversacion_id=%s AND codigo=%s LIMIT 1",
        (convo["id"], codigo),
    ).fetchone()
    return None if ya else codigo


class IngresoRedes:
    def __init__(self, almacen):
        self.almacen = almacen

    def recibir(self, principal: dict, evento: EventoRed, clave: str | None) -> dict:
        if clave is not None and clave != evento.evento_id:
            raise ErrorDominio("idempotencia_invalida", "La clave debe ser el evento_id", 422)
        proveedor = evento.red.lower()
        interlocutor = interlocutor_red(proveedor, evento.persona.id_externo)
        # El nombre no entra en la huella: un reintento del mismo evento puede traerlo (o no).
        huella = digest(evento.model_dump(mode="json", exclude={"persona": {"nombre"}}))
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                "SELECT * FROM cuenta_canal WHERE proveedor=%s AND cuenta_externa=%s ORDER BY id",
                (proveedor, evento.cuenta_externa),
            ).fetchall()
            if len(filas) != 1:
                raise ErrorDominio("cuenta_no_autorizada", "Cuenta de canal no autorizada", 403)
            Autenticacion.vigente(conn, principal, "channel:send", filas[0]["id"], filas[0]["ambito"])
            ambito = filas[0]["ambito"]
            bloquear_sujeto(conn, ambito, interlocutor)
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (filas[0]["id"],)
            ).fetchone()
            previo = conn.execute(
                """SELECT i.payload_hash, m.procedencia FROM inbox i JOIN mensaje m ON m.id=i.mensaje_id
                WHERE i.cuenta_id=%s AND i.provider_message_id=%s""",
                (cuenta["id"], evento.evento_id),
            ).fetchone()
            if previo:
                # Un mensaje que ya se trajo como historia no se duplica: el aviso en vivo se da por repetido
                # (su contenido no se compara: la historia lo guardó con otra forma).
                if previo["payload_hash"] != huella and previo["procedencia"] != "IMPORTADO":
                    raise ErrorDominio("idempotencia_conflicto", "Misma clave con contenido distinto")
                return {"aceptados": 0, "duplicados": 1}
            if evento.tipo == "LEIDO":
                return {"aceptados": 0, "duplicados": 0, "descartados": 1}
            if (evento.ocurrio_en - ahora()).total_seconds() > 300:
                raise ErrorDominio("fecha_invalida", "Fecha de entrada inválida", 422)
            if eliminado_despues(conn, ambito, interlocutor, evento.ocurrio_en) or suprimida(
                conn, ambito, interlocutor
            ):
                # Una persona eliminada o dada de baja no abre conversación nueva por un comentario.
                return {"aceptados": 0, "duplicados": 0, "descartados": 1}
            convo = EnviosCRM._conversacion(conn, cuenta, interlocutor)
            if evento.persona.nombre:
                guardar_nombre(conn, convo["identidad_id"], evento.persona.nombre)
            if evento.persona.usuario:
                # El usuario público (para «¿Eres @usuario?»).
                conn.execute(
                    """UPDATE identidad_canal SET evidencia=coalesce(evidencia,'{}'::jsonb)||%s,
                    revision=revision+1
                    WHERE id=%s AND coalesce(evidencia->>'usuario','')<>%s""",
                    (
                        Jsonb({"usuario": evento.persona.usuario[:64]}),
                        convo["identidad_id"],
                        evento.persona.usuario[:64],
                    ),
                )
            if evento.tipo == "DISPARO":
                self._disparo(conn, cuenta, convo, evento, huella)
            else:
                self._entrada(conn, cuenta, convo, evento, huella)
            return {"aceptados": 1, "duplicados": 0}

    # --- mensaje o botón de la persona -------------------------------------------------------------------
    def _entrada(self, conn, cuenta, convo, evento, huella) -> None:
        texto = (evento.texto or "") if evento.tipo == "MENSAJE" else evento.payload
        contenido = evento.model_dump(mode="json", exclude_none=True, exclude={"persona": {"nombre"}})
        tipo = "text" if texto else "unsupported"
        secuencia = convo["secuencia"] + 1
        mid = nuevo_id()
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,
            provider_message_id,tipo,texto,contenido,payload_hash,occurred_at)
            VALUES(%s,%s,%s,%s,%s,'ENTRANTE',%s,%s,%s,%s,%s,%s)""",
            (
                mid,
                cuenta["ambito"],
                cuenta["id"],
                convo["id"],
                secuencia,
                evento.evento_id,
                tipo,
                texto,
                Jsonb(contenido),
                huella,
                evento.ocurrio_en,
            ),
        )
        conn.execute(
            """INSERT INTO inbox(id,ambito,cuenta_id,provider_message_id,payload_hash,mensaje_id)
            VALUES(%s,%s,%s,%s,%s,%s)""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], evento.evento_id, huella, mid),
        )
        guardado = {
            "id": mid,
            "tipo": tipo,
            "texto": texto,
            "contenido": contenido,
            "interlocutor": convo["interlocutor"],
            "provider_message_id": evento.evento_id,
            "occurred_at": evento.ocurrio_en,
            "payload_hash": huella,
        }
        # Solo un `(c:código)` que la persona escribió es evidencia de campaña. Lo que viene del comentario
        # (campaña de la regla) lo informa el portero al CRM junto con la interacción, no el bot.
        registrar_atribucion(
            conn,
            self.almacen,
            cuenta,
            convo,
            guardado,
            codigo_dado=_codigo_de_la_cuenta(conn, convo, evento, texto),
        )
        if convo["atencion"] == "CERRADA":
            conn.execute(
                """UPDATE conversacion SET atencion='AUTOMATICA',operador_id=NULL,worker_token=NULL,
                lease_until=NULL,revision=revision+1 WHERE id=%s""",
                (convo["id"],),
            )
            auditar(
                conn, convo, "canal", "atencion:reabrir", {"estado": "AUTOMATICA", "message_id": str(mid)}
            )
        conn.execute(
            """UPDATE conversacion SET secuencia=%s,ultima_entrada_secuencia=%s,
            ultima_entrada=greatest(ultima_entrada,%s),revision=revision+1 WHERE id=%s""",
            (secuencia, secuencia, min(evento.ocurrio_en, ahora()), convo["id"]),
        )
        if es_baja(texto):
            _dar_de_baja(conn, cuenta, convo, evento)
        elif evento.tipo == "MENSAJE" and revocar_por_aviso(conn, cuenta, convo, texto):
            # «NO» al aviso de vínculo: se desvinculó; el turno siguiente se lo confirma a la persona.
            auditar(conn, convo, "persona", "vinculo:revocar", {"origen": "respuesta_no_al_aviso"})
        elif evento.tipo == "MENSAJE" and evento.derivar_humano:
            # Una regla de DM del portero pidió una persona: la conversación deja de ser automática.
            conn.execute(
                """UPDATE conversacion SET atencion='PENDIENTE_HUMANO',operador_id=NULL,worker_token=NULL,
                lease_until=NULL,revision=revision+1 WHERE id=%s""",
                (convo["id"],),
            )
            auditar(conn, convo, "portero", "atencion:derivar", {"origen": "regla_dm"})

    # --- el portero abrió conversación: tras un comentario, un DM, una mención o una historia ---
    def _disparo(self, conn, cuenta, convo, evento, huella) -> None:
        t = ahora()
        con_comentario = evento.comentario_id is not None
        vence = evento.ocurrio_en + (VENTANA_PRIVADA if con_comentario else VENTANA_MENSAJE)
        contenido = contenido_de_disparo(
            evento.contenido_inicial.texto,
            [b.model_dump(exclude_none=True) for b in evento.contenido_inicial.botones],
        )
        secuencia = convo["secuencia"] + 1
        if not con_comentario:
            # La persona escribió (DM, mención, respuesta a historia): queda en el historial, ya atendida por
            # la regla (no abre un turno de IA) y abre la ventana de 24 h.
            if evento.texto_origen:
                self._guardar_origen(conn, cuenta, convo, evento, huella, secuencia)
                secuencia += 1
            conn.execute(
                """UPDATE conversacion SET secuencia=%s,ultima_entrada_secuencia=%s,procesada_hasta=%s,
                ultima_entrada=greatest(ultima_entrada,%s) WHERE id=%s""",
                (secuencia, secuencia, secuencia, min(evento.ocurrio_en, t), convo["id"]),
            )
            if convo["atencion"] != "AUTOMATICA":
                # Una persona del equipo tiene la conversación (o la pidió): la regla no habla encima.
                return
            secuencia += 1
        revision = convo["revision"] + 1
        mid, eid, grant = nuevo_id(), nuevo_id(), nuevo_id()
        conn.execute(
            """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,
            valid_until) VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
            (
                grant,
                cuenta["ambito"],
                cuenta["id"],
                convo["interlocutor"],
                Jsonb(
                    {
                        "origen": cuenta["proveedor"].upper(),
                        "proposito": "respuesta_privada_a_comentario"
                        if con_comentario
                        else "respuesta_a_mensaje",
                        "comentario_id": evento.comentario_id,
                        "regla_id": str(evento.regla_id),
                    }
                ),
                max(vence, t),
            ),
        )
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
            (
                mid,
                cuenta["ambito"],
                cuenta["id"],
                convo["id"],
                secuencia,
                contenido["type"],
                contenido["body"],
                Jsonb(contenido),
                digest(contenido),
                t,
            ),
        )
        conn.execute(
            """INSERT INTO inbox(id,ambito,cuenta_id,provider_message_id,payload_hash,mensaje_id)
            VALUES(%s,%s,%s,%s,%s,%s)""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], evento.evento_id, huella, mid),
        )
        conn.execute(
            """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,payload_hash,
            origen,contenido,autorizacion,expected_revision,valid_until,destino_remoto,contexto)
            VALUES(%s,%s,%s,%s,%s,%s,%s,'RESPUESTA',%s,%s,%s,%s,'portero',%s)""",
            (
                eid,
                cuenta["ambito"],
                cuenta["id"],
                convo["id"],
                mid,
                f"disparo:{evento.evento_id}",
                digest(contenido),
                Jsonb(contenido),
                Jsonb({"id": str(grant), "revision": 1}),
                revision,
                t + VIGENCIA_ENVIO,
                Jsonb(
                    {
                        "comentario_id": evento.comentario_id,
                        "comentario_en": evento.ocurrio_en.isoformat() if con_comentario else None,
                        "ventana": evento.ventana,
                        "regla_id": str(evento.regla_id),
                        "publicacion": evento.publicacion,
                    }
                ),
            ),
        )
        conn.execute(
            "UPDATE conversacion SET secuencia=%s,revision=%s WHERE id=%s", (secuencia, revision, convo["id"])
        )

    def _guardar_origen(self, conn, cuenta, convo, evento, huella, secuencia) -> None:
        """Lo que escribió la persona, en el historial, sin abrir un turno."""
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'ENTRANTE','text',%s,%s,%s,%s)""",
            (
                nuevo_id(),
                cuenta["ambito"],
                cuenta["id"],
                convo["id"],
                secuencia,
                evento.texto_origen,
                Jsonb({"type": "text", "body": evento.texto_origen}),
                huella,
                evento.ocurrio_en,
            ),
        )


def guardar_nombre(conn, identidad_id, nombre: str) -> None:
    """El nombre público de la persona, en su identidad (que se borra con ella). Ya viene limpio."""
    conn.execute(
        """UPDATE identidad_canal SET evidencia=coalesce(evidencia,'{}'::jsonb)||%s,
        revision=revision+1 WHERE id=%s AND coalesce(evidencia->>'nombre','')<>%s""",
        (Jsonb({"nombre": nombre[:80]}), identidad_id, nombre[:80]),
    )


class ImportacionHistorial:
    """Historia de una cuenta de red traída de Meta (Conversations API) para verla en la Bandeja.

    SOLO HISTORIA. Aquí no se abre ningún turno del bot (no se toca `ultima_entrada_secuencia` ni
    `procesada_hasta`), no se crea `envio`, `autorizacion_envio` ni atribución, no se abre la ventana de 24 h
    (`ultima_entrada` queda como estaba) y no se da de baja a nadie. Cada mensaje queda con
    `procedencia='IMPORTADO'` y su fecha original; las consultas de turnos, recorridos y atribución piden
    `procedencia='VIVO'`. Idempotente por id de mensaje de Meta (la misma clave del webhook, vía `inbox`).
    Una conversación que ya tiene tráfico en vivo no se toca: sus mensajes quedarían fuera de orden.
    """

    def __init__(self, almacen):
        self.almacen = almacen

    def importar(self, principal: dict, historial: HistorialRed) -> ResultadoHistorial:
        proveedor = historial.red.lower()
        total = dict.fromkeys(
            (
                "conversaciones",
                "mensajes_nuevos",
                "mensajes_repetidos",
                "omitidas_con_trafico",
                "descartados",
            ),
            0,
        )
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                "SELECT * FROM cuenta_canal WHERE proveedor=%s AND cuenta_externa=%s ORDER BY id",
                (proveedor, historial.cuenta_externa),
            ).fetchall()
            if len(filas) != 1:
                raise ErrorDominio("cuenta_no_autorizada", "Cuenta de canal no autorizada", 403)
            Autenticacion.vigente(conn, principal, "channel:send", filas[0]["id"], filas[0]["ambito"])
            cuenta = conn.execute(
                "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (filas[0]["id"],)
            ).fetchone()
            for conversacion in historial.conversaciones:
                interlocutor = interlocutor_red(proveedor, conversacion.persona.id_externo)
                bloquear_sujeto(conn, cuenta["ambito"], interlocutor)
                self._conversacion(conn, cuenta, proveedor, interlocutor, conversacion, total)
            conn.execute(
                """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
                VALUES(%s,%s,'portero','IMPORTAR_HISTORIAL_RED',%s,%s)""",
                (nuevo_id(), cuenta["ambito"], str(cuenta["id"]), Jsonb(total)),
            )
        return ResultadoHistorial(**total)

    def _conversacion(self, conn, cuenta, proveedor, interlocutor, conversacion, total) -> None:
        ambito = cuenta["ambito"]
        pedidos = {}
        for m in conversacion.mensajes:
            if eliminado_despues(conn, ambito, interlocutor, m.ocurrio_en):
                total["descartados"] += 1  # la persona pidió borrar sus datos después de este mensaje
                continue
            pedidos[f"{proveedor}:{cuenta['cuenta_externa']}:{m.mensaje_id}"] = m
        ya = {
            f["provider_message_id"]
            for f in conn.execute(
                "SELECT provider_message_id FROM inbox WHERE cuenta_id=%s AND provider_message_id=ANY(%s)",
                (cuenta["id"], list(pedidos)),
            ).fetchall()
        }
        total["mensajes_repetidos"] += len(ya)
        nuevos = sorted(
            ((pid, m) for pid, m in pedidos.items() if pid not in ya), key=lambda x: (x[1].ocurrio_en, x[0])
        )
        if not nuevos:
            return
        convo = EnviosCRM._conversacion(conn, cuenta, interlocutor)
        previos = conn.execute(
            """SELECT count(*) FILTER (WHERE procedencia='VIVO') AS vivos, max(occurred_at) AS ultimo
            FROM mensaje WHERE conversacion_id=%s""",
            (convo["id"],),
        ).fetchone()
        if previos["vivos"]:
            total["omitidas_con_trafico"] += 1
            return
        if previos["ultimo"] is not None:
            # Una importación anterior ya dejó mensajes: solo se agrega lo posterior, para no desordenar.
            antes = [x for x in nuevos if x[1].ocurrio_en <= previos["ultimo"]]
            total["descartados"] += len(antes)
            nuevos = [x for x in nuevos if x[1].ocurrio_en > previos["ultimo"]]
            if not nuevos:
                return
        secuencia = convo["secuencia"]
        ultima_persona = max((m.ocurrio_en for _, m in nuevos if m.de == "PERSONA"), default=None)
        for pid, m in nuevos:
            secuencia += 1
            texto = m.texto or ""
            tipo = "text" if texto else "unsupported"
            contenido = {
                "type": tipo,
                "body": texto or "(mensaje sin texto: foto, audio u otro adjunto)",
                "importado": True,
                "de": m.de,
            }
            mid = nuevo_id()
            huella = digest({"id": pid, "texto": texto, "de": m.de, "en": m.ocurrio_en.isoformat()})
            conn.execute(
                """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,
                provider_message_id,tipo,texto,contenido,payload_hash,occurred_at,procedencia)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,'IMPORTADO')""",
                (
                    mid, ambito, cuenta["id"], convo["id"], secuencia,
                    "ENTRANTE" if m.de == "PERSONA" else "SALIENTE",
                    pid, tipo, texto, Jsonb(contenido), huella, m.ocurrio_en,
                ),
            )  # fmt: skip
            conn.execute(
                """INSERT INTO inbox(id,ambito,cuenta_id,provider_message_id,payload_hash,mensaje_id)
                VALUES(%s,%s,%s,%s,%s,%s)""",
                (nuevo_id(), ambito, cuenta["id"], pid, huella, mid),
            )
        total["conversaciones"] += 1
        total["mensajes_nuevos"] += len(nuevos)
        # La secuencia, la revisión y la fecha REAL del último mensaje de la persona (`ultima_persona`:
        # la ventana de 24 h para que el EQUIPO responda a mano). Ni entradas pendientes, ni `ultima_entrada`
        # (la ventana del bot), ni atención: el bot no abre ningún turno.
        conn.execute(
            """UPDATE conversacion SET secuencia=%s,revision=revision+1,
            ultima_persona=greatest(ultima_persona,%s) WHERE id=%s""",
            (secuencia, ultima_persona, convo["id"]),
        )
        if conversacion.persona.nombre:
            guardar_nombre(conn, convo["identidad_id"], conversacion.persona.nombre)
        usuario = conversacion.persona.usuario
        if usuario:
            conn.execute(
                """UPDATE identidad_canal SET evidencia=coalesce(evidencia,'{}'::jsonb)||%s,
                revision=revision+1 WHERE id=%s AND coalesce(evidencia->>'usuario','')<>%s""",
                (Jsonb({"usuario": usuario[:64]}), convo["identidad_id"], usuario[:64]),
            )


def crear_saliente_remoto(
    conn, cuenta: dict, convo: dict, contenido: dict, *, clave: str, ventana: str, proposito: str
) -> None:
    """Un mensaje del bot a una persona de red, por el portero, en la transacción en curso.

    Lo usan los avisos que el bot origina sin que la persona acabe de escribir (p. ej. el aviso de vínculo):
    siguen la política de siempre (ventana, baja, atención) y el portero solo ejecuta."""
    t = ahora()
    contenido = adaptar_contenido(contenido)
    ya = conn.execute(
        "SELECT 1 FROM envio WHERE cuenta_id=%s AND idempotency_key=%s", (cuenta["id"], clave)
    ).fetchone()
    if ya:
        return
    actual = conn.execute(
        "SELECT secuencia,revision FROM conversacion WHERE id=%s FOR UPDATE", (convo["id"],)
    ).fetchone()
    secuencia, revision = actual["secuencia"] + 1, actual["revision"] + 1
    mid, eid, grant = nuevo_id(), nuevo_id(), nuevo_id()
    conn.execute(
        """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,finalidad,evidencia,valid_until)
        VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
        (
            grant,
            cuenta["ambito"],
            cuenta["id"],
            convo["interlocutor"],
            Jsonb({"origen": cuenta["proveedor"].upper(), "proposito": proposito}),
            t + VENTANA_MENSAJE,
        ),
    )
    conn.execute(
        """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
        contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
        (
            mid,
            cuenta["ambito"],
            cuenta["id"],
            convo["id"],
            secuencia,
            contenido["type"],
            contenido["body"],
            Jsonb(contenido),
            digest(contenido),
            t,
        ),
    )
    conn.execute(
        """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,payload_hash,
        origen,contenido,autorizacion,expected_revision,valid_until,destino_remoto,contexto)
        VALUES(%s,%s,%s,%s,%s,%s,%s,'RESPUESTA',%s,%s,%s,%s,'portero',%s)""",
        (
            eid,
            cuenta["ambito"],
            cuenta["id"],
            convo["id"],
            mid,
            clave,
            digest(contenido),
            Jsonb(contenido),
            Jsonb({"id": str(grant), "revision": 1}),
            revision,
            t + VIGENCIA_ENVIO,
            Jsonb({"ventana": ventana}),
        ),
    )
    conn.execute(
        "UPDATE conversacion SET secuencia=%s,revision=%s WHERE id=%s", (secuencia, revision, convo["id"])
    )


def _dar_de_baja(conn, cuenta, convo, evento) -> None:
    ambito, interlocutor = cuenta["ambito"], convo["interlocutor"]
    objetivos = {interlocutor}
    identidad = conn.execute("SELECT * FROM identidad_canal WHERE id=%s", (convo["identidad_id"],)).fetchone()
    if telefono := telefono_vinculado(identidad):
        objetivos.add(telefono)  # la baja vale para el WhatsApp de la misma persona
    for objetivo in objetivos:
        conn.execute(
            """INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)
            VALUES(%s,%s,%s,'BAJA',%s) ON CONFLICT(ambito,interlocutor) DO NOTHING""",
            (nuevo_id(), ambito, objetivo, cuenta["proveedor"]),
        )
        conn.execute(
            """UPDATE envio e SET estado='RECHAZADO',motivo='baja',revision=e.revision+1
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE e.conversacion_id=c.id AND e.ambito=%s AND i.interlocutor=%s AND e.estado='PENDIENTE'""",
            (ambito, objetivo),
        )
        conn.execute(
            """UPDATE tarea_seguimiento t SET estado='CANCELADA',revision=t.revision+1
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE t.conversacion_id=c.id AND t.ambito=%s AND i.interlocutor=%s
            AND t.estado IN ('PENDIENTE','ASIGNADA')""",
            (ambito, objetivo),
        )


class AcusesRemotos:
    """El portero informa cómo terminó un envío que el bot le delegó. Idempotente: repetir no cambia nada."""

    ESTADO = {"ENTREGADO": "ACEPTADO", "RECHAZADO": "RECHAZADO", "INCIERTO": "INCIERTO"}

    def __init__(self, almacen):
        self.almacen = almacen

    def aplicar(self, principal: dict, acuse: AcuseRemoto) -> ResultadoAcuse:
        with self.almacen.conexion() as conn:
            envio = conn.execute(
                "SELECT * FROM envio WHERE id=%s AND destino_remoto='portero'", (acuse.envio_id,)
            ).fetchone()
            if not envio:
                raise ErrorDominio("envio_no_disponible", "Envío no disponible", 404)
            Autenticacion.vigente(conn, principal, "channel:send", envio["cuenta_id"], envio["ambito"])
            envio = conn.execute("SELECT * FROM envio WHERE id=%s FOR UPDATE", (envio["id"],)).fetchone()
            nuevo = self.ESTADO[acuse.estado]
            # Se acepta el acuse mientras esperaba (DESPACHANDO) y también si ya vencía como INCIERTO
            # (concilia sin repetir). Un envío ya resuelto no cambia.
            if envio["estado"] in ("DESPACHANDO", "INCIERTO") and not (
                envio["estado"] == "INCIERTO" and nuevo == "INCIERTO"
            ):
                motivo = None if nuevo == "ACEPTADO" else (acuse.motivo or "portero_" + acuse.estado.lower())
                if envio["estado"] == "INCIERTO" and nuevo == "ACEPTADO":
                    motivo = "conciliado_por_acuse"
                envio = conn.execute(
                    """UPDATE envio SET estado=%s,provider_id=coalesce(%s,provider_id),motivo=%s,
                    lease_until=NULL,revision=revision+1 WHERE id=%s RETURNING *""",
                    (nuevo, acuse.id_externo, motivo, envio["id"]),
                ).fetchone()
            return ResultadoAcuse(envio_id=envio["id"], execution=envio["estado"], revision=envio["revision"])
