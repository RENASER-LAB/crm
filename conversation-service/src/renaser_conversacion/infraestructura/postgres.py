import hashlib
from contextlib import contextmanager

from psycopg.rows import dict_row
from psycopg.types.json import Jsonb
from psycopg_pool import ConnectionPool

from renaser_conversacion.dominio import confirmacion_baja
from renaser_conversacion.dominio.campanas import CODIGO, registrar_atribucion
from renaser_conversacion.dominio.envio_dudoso import conservar_cola_del_equipo
from renaser_conversacion.dominio.flujos import es_formulario, registrar_flujo
from renaser_conversacion.dominio.gestos import SIN_RESPUESTA, es_gesto
from renaser_conversacion.dominio.interes_ingreso import leer_respuesta as leer_interes
from renaser_conversacion.dominio.interes_ingreso import registrar_respuesta as registrar_interes
from renaser_conversacion.dominio.modelos import (
    CicloCuenta,
    Eco,
    Entrada,
    ErrorDominio,
    ahora,
    digest,
    nuevo_id,
)
from renaser_conversacion.dominio.pagos_metodos import enmascarar_entrada
from renaser_conversacion.dominio.politica import es_baja, es_baja_de_lista
from renaser_conversacion.settings import Settings


def bloquear_sujeto(conn, ambito: str, interlocutor: str):
    # La baja abarca todas las cuentas del ámbito. El lock existe en PostgreSQL, no en RAM.
    conn.execute(
        "SELECT pg_advisory_xact_lock(hashtextextended(current_schema()||':'||%s||':'||%s,0))",
        (ambito, interlocutor),
    )


def guardar_nombre(conn, identidad_id, nombre: str) -> None:
    """El nombre público de la persona, en su identidad (que se borra con ella). Ya viene limpio."""
    conn.execute(
        """UPDATE identidad_canal SET evidencia=coalesce(evidencia,'{}'::jsonb)||%s,
        revision=revision+1 WHERE id=%s AND coalesce(evidencia->>'nombre','')<>%s""",
        (Jsonb({"nombre": nombre[:80]}), identidad_id, nombre[:80]),
    )


def eliminado_despues(conn, ambito: str, interlocutor: str, ocurrido) -> bool:
    """True si el sujeto se eliminó después de `ocurrido` (ver workers/retencion.py)."""
    sujeto = hashlib.sha256(f"{ambito}:{interlocutor}".encode()).hexdigest()
    fila = conn.execute(
        "SELECT eliminado_at FROM tombstone WHERE ambito=%s AND sujeto=%s", (ambito, sujeto)
    ).fetchone()
    return bool(fila) and ocurrido <= fila["eliminado_at"]


class Almacen:
    def __init__(self, settings: Settings):
        self.settings = settings
        self.pool = ConnectionPool(
            settings.database_url.get_secret_value(),
            min_size=0,
            max_size=10,
            open=False,
            timeout=settings.db_timeout_s,
            kwargs={
                "row_factory": dict_row,
                "connect_timeout": 2,
                "options": f"-c search_path={settings.database_schema},public -c timezone=UTC",
            },
        )

    def abrir(self):
        self.pool.open()

    def cerrar(self):
        self.pool.close()

    @contextmanager
    def conexion(self):
        with self.pool.connection() as conn:
            with conn.transaction():
                yield conn

    def listo(self) -> bool:
        if not self.settings.database_url.get_secret_value():
            return False
        with self.conexion() as conn:
            return bool(
                conn.execute(
                    "SELECT EXISTS(SELECT 1 FROM schema_migrations "
                    "WHERE version='031_aviso_prueba_mas_tiempo.sql') AS listo"
                ).fetchone()["listo"]
            )

    def crear_cuenta(self, ambito: str, externa: str, fase: str = "SOMBRA") -> dict:
        with self.conexion() as conn:
            return conn.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase)
                VALUES(%s,%s,%s,%s) RETURNING *""",
                (nuevo_id(), ambito, externa, fase),
            ).fetchone()

    def cuentas_por_via(self, cuentas_externas: list[str], via: str) -> set[str]:
        """De estos números del negocio, los que el bot tiene dados de alta y van por `via`.

        El webhook de YCloud es de toda la cuenta: también trae eventos de números de YCloud que el bot
        no atiende (otros sistemas) y nunca debe tocar uno que va por Meta."""
        with self.conexion() as conn:
            filas = conn.execute(
                """SELECT cuenta_externa FROM cuenta_canal
                WHERE proveedor='whatsapp' AND cuenta_externa=ANY(%s) AND via=%s""",
                (cuentas_externas, via),
            ).fetchall()
        return {f["cuenta_externa"] for f in filas}

    def cuenta_de_envio_ycloud(self, provider_id: str, referencia: str | None) -> str | None:
        """El número del negocio (YCloud) que hizo un envío, por su wamid o por el `externalId` que le
        pusimos."""
        with self.conexion() as conn:
            fila = conn.execute(
                """SELECT a.cuenta_externa FROM envio e JOIN cuenta_canal a ON a.id=e.cuenta_id
                WHERE a.via='ycloud' AND (e.provider_id=%s OR e.id::text=%s) LIMIT 1""",
                (provider_id, referencia or ""),
            ).fetchone()
        return fila["cuenta_externa"] if fila else None

    def registrar_baja(self, conn, ambito: str, interlocutor: str):
        """La persona no recibe más mensajes (la baja de siempre; spec 041, FR-61): `supresion`, sus envíos
        pendientes rechazados con `baja` (menos la confirmación de la baja) y sus seguimientos cancelados, en
        la transacción de quien llama. Devuelve el id de la supresión si es nueva (None si ya estaba)."""
        nueva = conn.execute(
            """INSERT INTO supresion(id,ambito,interlocutor,motivo,procedencia)
            VALUES(%s,%s,%s,'BAJA','canal') ON CONFLICT(ambito,interlocutor) DO NOTHING
            RETURNING id""",
            (nuevo_id(), ambito, interlocutor),
        ).fetchone()
        conn.execute(
            """UPDATE envio e SET estado='RECHAZADO',motivo='baja',revision=e.revision+1
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE e.conversacion_id=c.id AND e.ambito=%s AND i.interlocutor=%s
            AND e.estado='PENDIENTE' AND e.origen<>'BAJA'""",
            (ambito, interlocutor),
        )
        conn.execute(
            """UPDATE tarea_seguimiento t SET estado='CANCELADA',revision=t.revision+1
            FROM conversacion c JOIN identidad_canal i ON i.id=c.identidad_id
            WHERE t.conversacion_id=c.id AND t.ambito=%s AND i.interlocutor=%s
            AND t.estado IN ('PENDIENTE','ASIGNADA')""",
            (ambito, interlocutor),
        )
        if nueva:
            # Postulantes de EX: cada vez que el número entra en `supresion` (spec 034); una BAJA
            # repetida sin alta de por medio no lo vuelve a disparar.
            from renaser_conversacion.dominio.postulantes import al_suprimir

            al_suprimir(conn, self, ambito, interlocutor)
        return nueva["id"] if nueva else None

    def ingresar(
        self,
        entradas: list[Entrada],
        acuses: list[dict] | None = None,
        cuentas_externas: list[str] | None = None,
        ecos: list[Eco] | None = None,
        ciclos: list[CicloCuenta] | None = None,
    ) -> dict:
        if not self.settings.database_url.get_secret_value():
            raise ErrorDominio("persistencia_no_disponible", "Base propia no configurada", 503, True)
        resultado = {"aceptados": 0, "duplicados": 0}
        with self.conexion() as conn:
            # Orden estable de locks incluso en lotes con varias cuentas.
            externas = sorted(
                set(cuentas_externas or [])
                | {e.cuenta_externa for e in entradas}
                | {a["cuenta_externa"] for a in (acuses or [])}
                | {e.cuenta_externa for e in (ecos or [])}
            )
            cuentas = {}
            for externa in externas:
                rows = conn.execute(
                    "SELECT * FROM cuenta_canal WHERE cuenta_externa=%s AND proveedor='whatsapp' ORDER BY id",
                    (externa,),
                ).fetchall()
                if len(rows) != 1:
                    raise ErrorDominio("cuenta_no_autorizada", "Cuenta de canal no autorizada", 403)
                cuentas[externa] = rows[0]
            for ambito, interlocutor in sorted(
                {(cuentas[e.cuenta_externa]["ambito"], e.remitente) for e in entradas}
                | {(cuentas[e.cuenta_externa]["ambito"], e.destinatario) for e in (ecos or [])}
            ):
                bloquear_sujeto(conn, ambito, interlocutor)
            for externa in externas:
                cuentas[externa] = conn.execute(
                    "SELECT * FROM cuenta_canal WHERE id=%s FOR UPDATE", (cuentas[externa]["id"],)
                ).fetchone()
            for entrada in entradas:
                cuenta = cuentas[entrada.cuenta_externa]
                # El nombre de perfil no entra en la huella: un reintento con otro nombre no es otro mensaje.
                huella = digest(entrada.model_dump(mode="json", exclude={"nombre_perfil"}))
                previo = conn.execute(
                    "SELECT payload_hash FROM inbox WHERE cuenta_id=%s AND provider_message_id=%s",
                    (cuenta["id"], entrada.provider_message_id),
                ).fetchone()
                if previo:
                    if previo["payload_hash"] != huella:
                        raise ErrorDominio("idempotencia_conflicto", "Misma clave con contenido distinto")
                    resultado["duplicados"] += 1
                    continue
                if entrada.timestamp.tzinfo is None or (entrada.timestamp - ahora()).total_seconds() > 300:
                    raise ErrorDominio("fecha_invalida", "Fecha de entrada inválida", 422)
                if eliminado_despues(conn, cuenta["ambito"], entrada.remitente, entrada.timestamp):
                    # Evento anterior a una eliminación (p. ej. reintento del webhook): no la revierte.
                    resultado["descartados"] = resultado.get("descartados", 0) + 1
                    continue
                identidad = conn.execute(
                    """INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor)
                    VALUES(%s,%s,%s,%s) ON CONFLICT(ambito,cuenta_id,interlocutor) DO NOTHING RETURNING *""",
                    (nuevo_id(), cuenta["ambito"], cuenta["id"], entrada.remitente),
                ).fetchone()
                if not identidad:
                    identidad = conn.execute(
                        "SELECT * FROM identidad_canal WHERE cuenta_id=%s AND interlocutor=%s",
                        (cuenta["id"], entrada.remitente),
                    ).fetchone()
                if entrada.nombre_perfil:
                    guardar_nombre(conn, identidad["id"], entrada.nombre_perfil)
                conn.execute(
                    """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id) VALUES(%s,%s,%s,%s)
                    ON CONFLICT(ambito,cuenta_id,identidad_id) DO NOTHING""",
                    (nuevo_id(), cuenta["ambito"], cuenta["id"], identidad["id"]),
                )
                convo = conn.execute(
                    "SELECT * FROM conversacion WHERE identidad_id=%s FOR UPDATE", (identidad["id"],)
                ).fetchone()
                secuencia = convo["secuencia"] + 1
                mid = nuevo_id()
                # El celular y el código de Yape (spec 022) no se guardan en el mensaje: ni historial ni IA
                # los ven.
                texto, contenido = enmascarar_entrada(conn, convo["id"], entrada, self.settings) or (
                    entrada.texto,
                    entrada.contenido,
                )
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
                        entrada.provider_message_id,
                        entrada.tipo,
                        texto,
                        Jsonb(contenido),
                        huella,
                        entrada.timestamp,
                    ),
                )
                conn.execute(
                    """INSERT INTO inbox(id,ambito,cuenta_id,provider_message_id,payload_hash,mensaje_id)
                    VALUES(%s,%s,%s,%s,%s,%s)""",
                    (nuevo_id(), cuenta["ambito"], cuenta["id"], entrada.provider_message_id, huella, mid),
                )
                guardado = {
                    "id": mid,
                    "tipo": entrada.tipo,
                    "texto": texto,
                    "contenido": contenido,
                    "interlocutor": entrada.remitente,
                    "provider_message_id": entrada.provider_message_id,
                    "occurred_at": entrada.timestamp,
                    "payload_hash": huella,
                }
                # Spec 026: el toque de «Sí» o «Ahora no» de un ofrecimiento de la landing. Con un solo evento
                # (o la fila elegida) es el enlace de su campaña, como si hubiera escrito `(c:<código>)`.
                interes = leer_interes(conn, cuenta, guardado)
                elegido = interes.evento["campana_codigo"] if interes and interes.evento else None
                # Enlace (c:…) de una campaña: se conserva y se informa al CRM (PAR-06).
                registrar_atribucion(conn, self, cuenta, convo, guardado, codigo_dado=elegido)
                # Respuesta de un WhatsApp Flow (encuesta, días): la aplica el CRM (PAR-04).
                registrar_flujo(conn, self, cuenta, convo, guardado)
                if interes:
                    registrar_interes(conn, self, cuenta, convo, guardado, interes)
                if convo["atencion"] == "CERRADA":
                    operador = conn.execute(
                        """SELECT id FROM operador WHERE id=%s AND activo AND ambito=%s
                        AND 'chat:assign'=ANY(scopes) AND %s=ANY(cuentas) FOR SHARE""",
                        (convo["operador_id"], cuenta["ambito"], cuenta["id"]),
                    ).fetchone()
                    estado = "PENDIENTE_HUMANO" if operador else "AUTOMATICA"
                    conn.execute(
                        """UPDATE conversacion SET atencion=%s,operador_id=%s,
                        worker_token=NULL,lease_until=NULL,revision=revision+1 WHERE id=%s""",
                        (estado, operador["id"] if operador else None, convo["id"]),
                    )
                    conn.execute(
                        """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
                        VALUES(%s,%s,'canal','atencion:reabrir',%s,%s)""",
                        (
                            nuevo_id(),
                            cuenta["ambito"],
                            str(convo["id"]),
                            Jsonb({"estado": estado, "message_id": str(mid)}),
                        ),
                    )
                # Un formulario respondido no pide respuesta del bot: si no había nada pendiente, no
                # abre un turno (sí abre la ventana de 24 h, como cualquier mensaje de la persona).
                al_dia = convo["procesada_hasta"] >= convo["ultima_entrada_secuencia"]
                # Una reacción o un sticker tampoco (el bot no contesta a un 👍).
                sin_turno = es_formulario(entrada.tipo, entrada.contenido) or entrada.tipo in SIN_RESPUESTA
                procesada = secuencia if sin_turno and al_dia else None
                # 23 dic: mientras el dueño atiende desde el celular, lo que llega es para él. El bot no lo
                # contesta nunca, tampoco cuando vence la pausa («Ok gracias» respondido 12 h después).
                # Con bot de respaldo no hace falta: cada mensaje espera su hora a que conteste la persona.
                pausado = convo["celular_hasta"] is not None and convo["celular_hasta"] > ahora()
                if pausado and not cuenta.get("espera_humano_s"):
                    procesada = secuencia
                revision = conn.execute(
                    """UPDATE conversacion SET secuencia=%s,ultima_entrada_secuencia=%s,
                    procesada_hasta=coalesce(%s,procesada_hasta),
                    ultima_entrada=greatest(ultima_entrada,%s),revision=revision+1 WHERE id=%s
                    RETURNING revision""",
                    (secuencia, secuencia, procesada, min(entrada.timestamp, ahora()), convo["id"]),
                ).fetchone()["revision"]
                conservar_cola_del_equipo(conn, convo, revision)
                # La baja escrita y «🔕 Dejar de recibir» de la lista de postulantes (spec 014) son la misma.
                baja = es_baja(entrada.texto) or es_baja_de_lista(entrada.tipo, entrada.contenido)
                if not baja:
                    # Spec 034: con una espera vigente de EX, alta inmediata (PORTAL_EX); si no, la de la 032.
                    alta_por_espera(conn, cuenta, entrada.remitente, mid)
                    dar_de_alta(conn, cuenta["ambito"], entrada.remitente, entrada.texto, mid)
                if baja:
                    supresion = self.registrar_baja(conn, cuenta["ambito"], entrada.remitente)
                    if supresion:
                        # Spec 046: la única respuesta que recibe quien se da de baja, una vez.
                        confirmacion_baja.encolar(
                            conn, cuenta, convo, secuencia, supresion, entrada.timestamp
                        )
                else:
                    # Recordatorio de EX a un invitado: si ya postuló (espera o vínculo), su chat vuelve al
                    # bot para el flujo de postulantes; si contesta a la invitación, pasa a una persona.
                    from renaser_conversacion.dominio import recordatorios_ex

                    # Una reacción, un sticker o un formulario tampoco abren turno al volver al bot.
                    hasta = secuencia if sin_turno else secuencia - 1
                    recordatorios_ex.devolver_al_bot_si_postula(conn, convo["id"], hasta=hasta)
                    recordatorios_ex.pasar_a_persona_si_responde(
                        conn, convo["id"], mid, texto, gesto=es_gesto(entrada.tipo, texto), al_dia=al_dia
                    )
                resultado["aceptados"] += 1
            for acuse in acuses or []:
                cuenta = cuentas[acuse["cuenta_externa"]]
                conn.execute(
                    """INSERT INTO acuse(id,ambito,cuenta_id,provider_id,estado,occurred_at,payload)
                    VALUES(%s,%s,%s,%s,%s,%s,%s) ON CONFLICT DO NOTHING""",
                    (
                        nuevo_id(),
                        cuenta["ambito"],
                        cuenta["id"],
                        acuse["provider_id"],
                        acuse["estado"],
                        acuse["timestamp"],
                        Jsonb(acuse["payload"]),
                    ),
                )
                referencia = (acuse["payload"] or {}).get("biz_opaque_callback_data")
                if referencia:
                    # Conciliación: un envío INCIERTO cuyo acuse llegó sí salió. Se registra su wamid
                    # en vez de repetirlo. Sólo para la misma cuenta y sin wamid previo.
                    conn.execute(
                        """UPDATE envio SET estado='ACEPTADO',provider_id=%s,motivo='conciliado_por_acuse',
                        lease_until=NULL,revision=revision+1
                        WHERE cuenta_id=%s AND id::text=%s AND estado='INCIERTO' AND provider_id IS NULL""",
                        (acuse["provider_id"], cuenta["id"], referencia),
                    )
                conn.execute(
                    """UPDATE envio SET delivery=%s,revision=revision+1
                    WHERE cuenta_id=%s AND provider_id=%s AND
                    (delivery IS NULL OR array_position(ARRAY['sent','delivered','read','failed'],delivery)
                    < array_position(ARRAY['sent','delivered','read','failed'],%s))""",
                    (acuse["estado"], cuenta["id"], acuse["provider_id"], acuse["estado"]),
                )
            for eco in ecos or []:
                self._ingresar_eco(conn, cuentas[eco.cuenta_externa], eco, resultado)
            for ciclo in ciclos or []:
                self._ciclo_de_cuenta(conn, ciclo)
            # Un aviso válido de Meta prueba que el número está recibiendo: lo muestra «Comprobar conexión» y,
            # con la revisión en verde, activa al número recién conectado. Cada 10 min como mucho, porque
            # cada escritura sube la revisión de la cuenta.
            conn.execute(
                """UPDATE cuenta_canal SET ultimo_aviso=now(),revision=revision+1
                WHERE id=ANY(%s::uuid[])
                AND (ultimo_aviso IS NULL OR ultimo_aviso<now()-interval '10 minutes')""",
                ([cuentas[e]["id"] for e in externas],),
            )
        return resultado

    def _ingresar_eco(self, conn, cuenta: dict, eco: Eco, resultado: dict) -> None:
        """Lo que el dueño escribió desde su celular (spec 025, R11): se guarda como mensaje SALIENTE VIVO con
        `eco: true` (sin envío ni autorización: salió por la app, no por el bot) y el bot calla en ese chat
        mientras dure `celular_pausa_min`. Un eco repetido se descarta por su id."""
        huella = digest(eco.model_dump(mode="json"))
        if conn.execute(
            "SELECT 1 FROM inbox WHERE cuenta_id=%s AND provider_message_id=%s",
            (cuenta["id"], eco.provider_message_id),
        ).fetchone():
            resultado["duplicados"] += 1
            return
        if eliminado_despues(conn, cuenta["ambito"], eco.destinatario, eco.timestamp):
            resultado["descartados"] = resultado.get("descartados", 0) + 1
            return
        identidad = (
            conn.execute(
                """INSERT INTO identidad_canal(id,ambito,cuenta_id,interlocutor)
            VALUES(%s,%s,%s,%s) ON CONFLICT(ambito,cuenta_id,interlocutor) DO NOTHING RETURNING *""",
                (nuevo_id(), cuenta["ambito"], cuenta["id"], eco.destinatario),
            ).fetchone()
            or conn.execute(
                "SELECT * FROM identidad_canal WHERE cuenta_id=%s AND interlocutor=%s",
                (cuenta["id"], eco.destinatario),
            ).fetchone()
        )
        conn.execute(
            """INSERT INTO conversacion(id,ambito,cuenta_id,identidad_id) VALUES(%s,%s,%s,%s)
            ON CONFLICT(ambito,cuenta_id,identidad_id) DO NOTHING""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], identidad["id"]),
        )
        convo = conn.execute(
            "SELECT * FROM conversacion WHERE identidad_id=%s FOR UPDATE", (identidad["id"],)
        ).fetchone()
        secuencia = convo["secuencia"] + 1
        mid = nuevo_id()
        # Se decide antes de guardarlo: queda marcado para que la espera del bot de respaldo no lo cuente.
        automatico = self._es_automatico_del_celular(conn, cuenta, convo["id"], eco)
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,
            provider_message_id,tipo,texto,contenido,payload_hash,occurred_at)
            VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s,%s)""",
            (
                mid,
                cuenta["ambito"],
                cuenta["id"],
                convo["id"],
                secuencia,
                eco.provider_message_id,
                eco.tipo,
                eco.texto,
                Jsonb(eco.contenido | {"eco": True} | ({"automatico": True} if automatico else {})),
                huella,
                min(eco.timestamp, ahora()),
            ),
        )
        conn.execute(
            """INSERT INTO inbox(id,ambito,cuenta_id,provider_message_id,payload_hash,mensaje_id)
            VALUES(%s,%s,%s,%s,%s,%s)""",
            (nuevo_id(), cuenta["ambito"], cuenta["id"], eco.provider_message_id, huella, mid),
        )
        if automatico:
            # Incidente I-008: el saludo o la ausencia automáticos de WhatsApp Business no son el dueño
            # contestando. Quedan en el chat, pero el bot no se calla ni da por atendido lo que llegó.
            conn.execute(
                "UPDATE conversacion SET secuencia=%s,revision=revision+1 WHERE id=%s",
                (secuencia, convo["id"]),
            )
            resultado["aceptados"] += 1
            return
        # Lo que la persona había escrito y esperaba respuesta ya lo atendió el dueño: el bot no lo contesta
        # cuando venza la pausa. La revisión sube, así que un turno en vuelo se descarta al completarse.
        conn.execute(
            """UPDATE conversacion SET secuencia=%s,procesada_hasta=ultima_entrada_secuencia,
            celular_hasta=now()+(%s * interval '1 minute'),worker_token=NULL,lease_until=NULL,
            revision=revision+1 WHERE id=%s""",
            (secuencia, self._pausa_celular(cuenta), convo["id"]),
        )
        resultado["aceptados"] += 1

    ECO_AUTOMATICO_S = 10

    def _pausa_celular(self, cuenta: dict) -> int:
        """Minutos que el bot se calla en el chat cuando el dueño escribe. Con bot de respaldo basta un
        minuto: cada mensaje nuevo de la persona ya espera su hora a que conteste el dueño."""
        if cuenta.get("espera_humano_s"):
            return 1
        return cuenta.get("pausa_celular_min") or self.settings.celular_pausa_min

    # El saludo automático es siempre el mismo texto: ya salió así a otras dos personas o más.
    ECO_AUTOMATICO_REPETIDO = 2
    # Largo mínimo del saludo automático (el «✨» del 969 tiene más de 300 caracteres).
    ECO_AUTOMATICO_MIN = 60

    @classmethod
    def _es_automatico_del_celular(cls, conn, cuenta: dict, conversacion_id, eco: Eco) -> bool:
        """El saludo o la ausencia automáticos de WhatsApp Business: el mismo texto que el número ya mandó
        desde el celular a otras personas, y a los `ECO_AUTOMATICO_S` segundos de un mensaje de la persona.
        Lo que Kelin escribe (aunque conteste en un segundo, o mande una foto o un audio) calla al bot.
        Sin espera de primera respuesta configurada, todo eco es del dueño, como siempre."""
        if (
            not (cuenta.get("primera_espera_s") or cuenta.get("espera_humano_s"))
            # Un «Hola» o «Claro» de Kelin también se repite y sale rápido; el saludo automático es largo.
            or len((eco.texto or "").strip()) < cls.ECO_AUTOMATICO_MIN
        ):
            return False
        ultima = conn.execute(
            """SELECT max(occurred_at) AS t FROM mensaje WHERE conversacion_id=%s
            AND direccion='ENTRANTE' AND procedencia='VIVO'""",
            (conversacion_id,),
        ).fetchone()["t"]
        if (
            ultima is None
            or abs((min(eco.timestamp, ahora()) - ultima).total_seconds()) > cls.ECO_AUTOMATICO_S
        ):
            return False
        repetido = conn.execute(
            """SELECT count(DISTINCT conversacion_id) AS n FROM mensaje WHERE cuenta_id=%s
            AND direccion='SALIENTE' AND contenido->>'eco'='true' AND texto=%s AND conversacion_id<>%s""",
            (cuenta["id"], eco.texto, conversacion_id),
        ).fetchone()["n"]
        return repetido >= cls.ECO_AUTOMATICO_REPETIDO

    @staticmethod
    def _ciclo_de_cuenta(conn, ciclo: CicloCuenta) -> None:
        """Meta desconectó (o reconectó) la cuenta de WhatsApp: los números de esa WABA cambian de estado.
        Una WABA que el bot no conoce se ignora: puede ser de otra integración de la misma app."""
        cuentas = conn.execute(
            "SELECT * FROM cuenta_canal WHERE waba_id=%s AND proveedor='whatsapp' ORDER BY id FOR UPDATE",
            (ciclo.waba_id,),
        ).fetchall()
        for cuenta in cuentas:
            if ciclo.evento == "RECONNECTED":
                nuevo = "ACTIVO" if cuenta["estado"] == "DESCONECTADO" else None
            else:
                nuevo = "DESCONECTADO" if cuenta["estado"] != "DESCONECTADO" else None
            if nuevo is None:
                continue
            conn.execute(
                "UPDATE cuenta_canal SET estado=%s,revision=revision+1 WHERE id=%s", (nuevo, cuenta["id"])
            )
            conn.execute(
                "INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos) VALUES(%s,%s,'canal',%s,%s,%s)",
                (
                    nuevo_id(),
                    cuenta["ambito"],
                    "numero:" + ("reconectado" if nuevo == "ACTIVO" else "desconectado"),
                    str(cuenta["id"]),
                    Jsonb({"evento": ciclo.evento, "anterior": cuenta["estado"], "motivo": ciclo.motivo}),
                ),
            )


ALTA_TRAS_HORAS = 24


def motivo_de_alta(texto: str | None, horas_desde_la_baja: float) -> str | None:
    """Por qué una persona dada de baja vuelve a estar de alta al escribir, o None si sigue de baja.

    Con un enlace de campaña `(c:…)` (viene de un anuncio o de una landing: lo pidió ella) o pasadas 24 h
    desde la baja. Antes de eso, un «gracias» o un «ok» justo después de escribir BAJA no la reactiva."""
    if CODIGO.search(texto or ""):
        return "ENLACE_CAMPANA"
    if horas_desde_la_baja >= ALTA_TRAS_HORAS:
        return "ESCRIBIO_DE_NUEVO"
    return None


def dar_de_alta(conn, ambito: str, interlocutor: str, texto: str | None, mensaje_id) -> str | None:
    """Levanta la baja de quien vuelve a escribir (migración 032). La baja queda en `supresion_alta`."""
    baja = conn.execute(
        """SELECT *, extract(epoch FROM now()-created_at)/3600 AS horas FROM supresion
        WHERE ambito=%s AND interlocutor=%s FOR UPDATE""",
        (ambito, interlocutor),
    ).fetchone()
    if not baja:
        return None
    motivo = motivo_de_alta(texto, float(baja["horas"]))
    if not motivo:
        return None
    conn.execute(
        """INSERT INTO supresion_alta(id,ambito,interlocutor,motivo_baja,procedencia_baja,baja_at,motivo_alta,
        mensaje_id) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
        (
            nuevo_id(),
            ambito,
            interlocutor,
            baja["motivo"],
            baja["procedencia"],
            baja["created_at"],
            motivo,
            mensaje_id,
        ),
    )
    conn.execute("DELETE FROM supresion WHERE id=%s", (baja["id"],))
    conn.execute(
        """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
        VALUES(%s,%s,'canal','supresion:alta',%s,%s)""",
        (nuevo_id(), ambito, str(baja["id"]), Jsonb({"motivo": motivo})),
    )
    return motivo


def levantar_baja(conn, ambito: str, interlocutor: str, motivo: str, actor: str, mensaje_id=None) -> bool:
    """Levanta la baja por un motivo ya decidido (spec 034: `PORTAL_EX`). Como `dar_de_alta`, la baja queda en
    `supresion_alta` y se audita `supresion:alta`. False si el número no estaba dado de baja."""
    baja = conn.execute(
        "SELECT * FROM supresion WHERE ambito=%s AND interlocutor=%s FOR UPDATE", (ambito, interlocutor)
    ).fetchone()
    if not baja:
        return False
    conn.execute(
        """INSERT INTO supresion_alta(id,ambito,interlocutor,motivo_baja,procedencia_baja,baja_at,motivo_alta,
        mensaje_id) VALUES(%s,%s,%s,%s,%s,%s,%s,%s)""",
        (
            nuevo_id(),
            ambito,
            interlocutor,
            baja["motivo"],
            baja["procedencia"],
            baja["created_at"],
            motivo,
            mensaje_id,
        ),
    )
    conn.execute("DELETE FROM supresion WHERE id=%s", (baja["id"],))
    conn.execute(
        """INSERT INTO auditoria(id,ambito,actor,accion,entidad,datos)
        VALUES(%s,%s,%s,'supresion:alta',%s,%s)""",
        (nuevo_id(), ambito, actor, str(baja["id"]), Jsonb({"motivo": motivo})),
    )
    return True


def alta_por_espera(conn, cuenta: dict, interlocutor: str, mensaje_id) -> bool:
    """Spec 034: quien está de baja y escribe con una espera vigente de EX (la anunció el portal porque pidió
    los avisos por WhatsApp) se da de alta en el acto con `PORTAL_EX`, sin esperar las 24 h. El turno sigue
    como un primer mensaje: el paso de postulantes ve la espera y llama a `/vinculos`. Si EX responde un
    error, el alta queda hecha igual: la persona escribió desde el portal pidiéndolo."""
    espera = conn.execute(
        """SELECT 1 FROM espera_postulante WHERE ambito=%s AND cuenta_id=%s AND telefono=%s
        AND caduca_en>now() LIMIT 1""",
        (cuenta["ambito"], cuenta["id"], "+" + interlocutor),
    ).fetchone()
    return bool(espera) and levantar_baja(
        conn, cuenta["ambito"], interlocutor, "PORTAL_EX", "canal", mensaje_id
    )
