import random
from contextlib import nullcontext
from datetime import datetime, timedelta
from uuid import uuid4

from psycopg import errors
from psycopg.types.json import Jsonb

from renaser_conversacion.agentes.conocimiento import publicaciones
from renaser_conversacion.agentes.coordinador import INSTRUCCIONES_VERSION
from renaser_conversacion.dominio.agente_burbujas import horarios
from renaser_conversacion.dominio.campanas import codigo_en, sin_codigo
from renaser_conversacion.dominio.contratos import CapturaCRM, SobreIntegracion, SujetoCanal
from renaser_conversacion.dominio.flujos import CONTENIDO_NEUTRO, es_formulario
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta, ahora, digest, nuevo_id
from renaser_conversacion.dominio.numero_catalogo import (
    documentos_de,
    mapa_redireccion,
    recortar_a_numero,
    separar_marca,
)
from renaser_conversacion.dominio.pase import resumen_del_agente
from renaser_conversacion.dominio.pase_motivos import INVITACION_EX
from renaser_conversacion.dominio.politica import ADAPTADOR_CONTENIDO
from renaser_conversacion.dominio.postulantes import EfectosPostulante, EfectosVinculo, aplicar_efectos
from renaser_conversacion.dominio.redes import adaptar_contenido
from renaser_conversacion.dominio.vinculo_red import aplicar_efecto as aplicar_efecto_vinculo
from renaser_conversacion.dominio.vinculo_red import suprimida
from renaser_conversacion.infraestructura.medios import enriquecer_mensajes
from renaser_conversacion.infraestructura.pases import pases
from renaser_conversacion.infraestructura.postgres import Almacen, bloquear_sujeto


class Cola:
    def __init__(self, almacen: Almacen):
        self.almacen = almacen

    # Un turno del agente sin atender pasado este margen lo toma el worker general, en respaldo.
    MARGEN_RESPALDO_S = 40

    def tomar(self, modo: str = "general") -> dict | None:
        """El siguiente turno. `modo="general"` es el de siempre; con el agente con IA encendido (spec 041)
        los números con agente son del trabajador `modo="agente"` y el general solo toma los que llevan más
        de `espera + 40 s` sin atender (FR-47, FR-51). Con el agente apagado, el SQL es el de hoy."""
        con_agente = self.almacen.settings.agente_modo != "apagado"
        if modo == "agente" and not con_agente:
            return None
        with self.almacen.conexion() as conn:
            turno = conn.execute(
                """SELECT c.*, i.interlocutor, a.proveedor, a.principal AS cuenta_principal,
                a.nombre AS cuenta_nombre, a.proposito AS cuenta_proposito,
                a.bienvenida AS cuenta_bienvenida, a.guia AS cuenta_guia,
                a.asistente_nombre AS cuenta_asistente_nombre, a.asistente_tono AS cuenta_asistente_tono,
                a.agente_ia AS cuenta_agente_ia, a.agente_espera_s AS cuenta_agente_espera_s,
                a.agente_tope_dia AS cuenta_agente_tope_dia,
                a.agente_instrucciones AS cuenta_agente_instrucciones,
                a.primera_espera_s AS cuenta_primera_espera_s, a.cierre AS cuenta_cierre,
                a.palabras_activacion AS cuenta_palabras_activacion,
                NOT EXISTS(SELECT 1 FROM mensaje s WHERE s.conversacion_id=c.id AND s.direccion='SALIENTE'
                           AND NOT coalesce((s.contenido->>'eco')::boolean, false)) AS primera_respuesta,
                (SELECT count(*) FROM cuenta_canal x
                 WHERE x.ambito=c.ambito AND x.proveedor='whatsapp') AS cuentas_whatsapp,
                (SELECT jsonb_build_object('numero',p.numero_visible,'nombre',p.nombre)
                 FROM cuenta_canal p WHERE p.ambito=c.ambito AND p.proveedor='whatsapp'
                 AND p.principal) AS principal_datos
                FROM conversacion c
                JOIN identidad_canal i ON i.id=c.identidad_id
                JOIN cuenta_canal a ON a.id=c.cuenta_id
                WHERE c.ultima_entrada_secuencia>c.procesada_hasta AND c.atencion='AUTOMATICA'
                AND NOT c.equipo
                AND NOT a.bot_pausado AND a.estado='ACTIVO' AND (c.lease_until IS NULL OR c.lease_until<now())
                AND (c.celular_hasta IS NULL OR c.celular_hasta<=now())
                AND NOT EXISTS(SELECT 1 FROM supresion s
                               WHERE s.ambito=c.ambito AND s.interlocutor=i.interlocutor)
                AND NOT EXISTS(SELECT 1 FROM supresion s WHERE s.ambito=c.ambito
                               AND s.interlocutor=i.evidencia#>>'{vinculo,telefono}'
                               AND coalesce(i.evidencia#>>'{vinculo,revocado}','false')='false')
                AND NOT EXISTS(SELECT 1 FROM identidad_canal v JOIN supresion s ON s.ambito=v.ambito
                               AND s.interlocutor=v.interlocutor WHERE v.ambito=c.ambito
                               AND v.evidencia#>>'{vinculo,telefono}'=i.interlocutor
                               AND coalesce(v.evidencia#>>'{vinculo,revocado}','false')='false')
                AND (SELECT max(m.created_at) FROM mensaje m WHERE m.conversacion_id=c.id
                     AND m.direccion='ENTRANTE' AND m.procedencia='VIVO')
                     <=now()-(CASE WHEN %(con_agente)s AND a.agente_ia THEN a.agente_espera_s
                                   ELSE %(burst)s END * interval '1 second')
                AND (NOT %(con_agente)s OR (%(modo)s='agente') = a.agente_ia
                     OR (%(modo)s='general' AND (SELECT max(m.created_at) FROM mensaje m
                         WHERE m.conversacion_id=c.id AND m.direccion='ENTRANTE' AND m.procedencia='VIVO')
                         <=now()-((a.agente_espera_s + %(margen)s) * interval '1 second')
                         -- Con bot de respaldo, el worker general nunca se adelanta al agente.
                         AND a.espera_humano_s=0
                         -- Con espera de primera respuesta, el respaldo tampoco se adelanta al agente.
                         AND (a.primera_espera_s=0
                              OR EXISTS(SELECT 1 FROM mensaje s WHERE s.conversacion_id=c.id
                                        AND s.direccion='SALIENTE'
                                        AND NOT coalesce((s.contenido->>'eco')::boolean, false))
                              OR (SELECT min(m.created_at) FROM mensaje m WHERE m.conversacion_id=c.id
                                  AND m.direccion='ENTRANTE' AND m.procedencia='VIVO'
                                  AND m.secuencia>c.procesada_hasta)
                                 <=now()-((a.primera_espera_s + %(margen)s) * interval '1 second'))))
                AND NOT EXISTS(SELECT 1 FROM medio md WHERE md.conversacion_id=c.id
                               AND md.estado IN ('PENDIENTE','PROCESANDO'))
                -- Incidente I-008: un chat al que el bot todavía no contestó (lo del celular no cuenta)
                -- espera `primera_espera_s` desde el primer mensaje que falta atender.
                AND (a.primera_espera_s=0
                     OR EXISTS(SELECT 1 FROM mensaje s WHERE s.conversacion_id=c.id AND s.direccion='SALIENTE'
                               AND NOT coalesce((s.contenido->>'eco')::boolean, false))
                     OR (SELECT min(m.created_at) FROM mensaje m WHERE m.conversacion_id=c.id
                         AND m.direccion='ENTRANTE' AND m.procedencia='VIVO'
                         AND m.secuencia>c.procesada_hasta)
                        <=now()-(a.primera_espera_s * interval '1 second'))
                -- Bot de respaldo (23 dic): la persona del número contesta primero. Si la última salida
                -- es del bot (Kelin no entró), espera `espera_seguimiento_s`; si no, `espera_humano_s`,
                -- desde el primer mensaje pendiente. Lo automático del celular no cuenta como salida.
                AND (a.espera_humano_s=0
                     OR (SELECT min(m.created_at) FROM mensaje m WHERE m.conversacion_id=c.id
                         AND m.direccion='ENTRANTE' AND m.procedencia='VIVO'
                         AND m.secuencia>c.procesada_hasta)
                        <=now()-(CASE WHEN (SELECT e.origen='RESPUESTA' FROM mensaje s
                                            LEFT JOIN envio e ON e.mensaje_id=s.id
                                            WHERE s.conversacion_id=c.id AND s.direccion='SALIENTE'
                                            AND NOT coalesce((s.contenido->>'automatico')::boolean, false)
                                            ORDER BY s.secuencia DESC LIMIT 1) IS TRUE
                                      -- el bot conversa si habló en la última espera; si no, hora completa
                                      AND EXISTS(SELECT 1 FROM mensaje r JOIN envio er ON er.mensaje_id=r.id
                                          AND er.origen='RESPUESTA' WHERE r.conversacion_id=c.id
                                          AND r.created_at>now()-(a.espera_humano_s * interval '1 second'))
                                      -- y Kelin no escribió en esa espera (un aviso de pago no la acorta)
                                      AND NOT EXISTS(SELECT 1 FROM mensaje k WHERE k.conversacion_id=c.id
                                          AND k.direccion='SALIENTE' AND k.contenido->>'eco'='true'
                                          AND NOT coalesce((k.contenido->>'automatico')::boolean, false)
                                          AND k.created_at>now()-(a.espera_humano_s * interval '1 second'))
                                      THEN a.espera_seguimiento_s ELSE a.espera_humano_s END
                                 * interval '1 second'))
                ORDER BY c.created_at FOR UPDATE OF c SKIP LOCKED LIMIT 1""",
                {
                    "burst": self.almacen.settings.burst_seconds,
                    "con_agente": con_agente,
                    "modo": modo,
                    "margen": self.MARGEN_RESPALDO_S,
                },
            ).fetchone()
            if not turno:
                return None
            # El worker general tomó un turno del agente porque su trabajador no atendió a tiempo (FR-51).
            turno["modo_respaldo"] = bool(con_agente and modo == "general" and turno["cuenta_agente_ia"])
            token = uuid4()
            conn.execute(
                "UPDATE conversacion SET worker_token=%s,lease_until=now()+(%s * interval '1 second') "
                "WHERE id=%s",
                (token, self.almacen.settings.lease_seconds, turno["id"]),
            )
            turno["worker_token"] = token
            # Los avisos de EX (envíos POSTULACION) no son parte del trámite: un aviso que llega a mitad de
            # una inscripción no cambia el último mensaje del bot que ese trámite está esperando (spec 014).
            turno["historial"] = list(
                reversed(
                    conn.execute(
                        """SELECT * FROM mensaje m WHERE m.conversacion_id=%s
                AND m.secuencia<=%s AND m.procedencia='VIVO'
                AND NOT EXISTS(SELECT 1 FROM envio e WHERE e.mensaje_id=m.id AND e.origen='POSTULACION')
                ORDER BY m.secuencia DESC LIMIT 40""",
                        (turno["id"], turno["ultima_entrada_secuencia"]),
                    ).fetchall()
                )
            )
            turno["entradas"] = conn.execute(
                """SELECT * FROM mensaje WHERE conversacion_id=%s
                AND secuencia>%s AND secuencia<=%s AND direccion='ENTRANTE' AND procedencia='VIVO'
                ORDER BY secuencia""",
                (turno["id"], turno["procesada_hasta"], turno["ultima_entrada_secuencia"]),
            ).fetchall()
            # Audio transcrito entra como texto con su estado; adjuntos no procesables quedan marcados.
            enriquecer_mensajes(conn, turno["historial"])
            enriquecer_mensajes(conn, turno["entradas"])
            # El enlace (c:…) ya quedó como atribución al ingresar: modelo, herramientas y
            # validadores leen solo lo que la persona escribió.
            # Los códigos de campaña de lo que acaba de escribir (spec 025): sirven para redirigir al número
            # que atiende esa campaña, antes de quitarlos del texto.
            turno["codigos"] = [
                c for m in turno["entradas"] if m["direccion"] == "ENTRANTE" and (c := codigo_en(m["texto"]))
            ]
            # Spec 037: la campaña que decidió la frase de entrada (sin código en el texto) cuenta igual.
            atribuidos = conn.execute(
                """SELECT a.codigo FROM atribucion_campana a JOIN mensaje m ON m.id=a.mensaje_id
                WHERE a.mensaje_id=ANY(%s) ORDER BY m.secuencia""",
                ([m["id"] for m in turno["entradas"]],),
            ).fetchall()
            for fila in atribuidos:
                if fila["codigo"] not in turno["codigos"]:
                    turno["codigos"].append(fila["codigo"])
            for m in turno["historial"] + turno["entradas"]:
                if m["direccion"] == "ENTRANTE" and m["texto"]:
                    m["texto"] = sin_codigo(m["texto"])
                # La respuesta de un Flow la aplica el CRM; al modelo no llega su JSON crudo.
                if m["direccion"] == "ENTRANTE" and es_formulario(m["tipo"], m["contenido"]):
                    m["contenido"], m["texto"] = CONTENIDO_NEUTRO, ""
            turno["publicaciones"] = publicaciones(conn, turno["ambito"])
            cuenta = {
                "id": turno["cuenta_id"],
                "principal": turno["cuenta_principal"],
                # Con un solo número (o en una red) los eventos no se recortan; la marca sí se aísla siempre.
                "cuentas_whatsapp": turno["cuentas_whatsapp"] if turno["proveedor"] == "whatsapp" else 1,
            }
            if turno["proveedor"] == "whatsapp" and turno["cuentas_whatsapp"] > 1:
                # Varios números (spec 025): cada uno ve solo los eventos que atiende. El mapa de redirección
                # se arma antes de recortar, con lo que se va a quitar.
                turno["redireccion"] = mapa_redireccion(
                    turno["publicaciones"], cuenta, turno["principal_datos"]
                )
            turno["publicaciones"] = recortar_a_numero(turno["publicaciones"], cuenta)
            # Spec 038: la marca de este número (voz) y su cerebro (preguntas propias), fuera del catálogo.
            turno["publicaciones"], turno["documentos"] = documentos_de(turno["publicaciones"])
            turno["publicaciones"], turno["marca"], turno["cerebro"] = separar_marca(turno["publicaciones"])
            return turno

    def devolver_sin_atender(self, minutos: int) -> int:
        """Pendientes de una persona que nadie del equipo tomó y en las que la persona volvió a escribir
        hace rato: vuelven al bot, que contesta lo que escribió mientras esperaba. Menos las respuestas al
        recordatorio de EX (pase `invitacion_ex`): el bot general no sabe de esa invitación, así que solo
        vuelven si alguien del equipo las devuelve o las cierra."""
        with self.almacen.conexion() as conn:
            filas = conn.execute(
                """UPDATE conversacion c SET atencion='AUTOMATICA', revision=c.revision+1
                WHERE c.atencion='PENDIENTE_HUMANO' AND c.operador_id IS NULL AND NOT c.equipo
                AND c.ultima_entrada_secuencia > c.procesada_hasta
                AND NOT EXISTS (SELECT 1 FROM pase_humano p JOIN alerta_pase a ON a.pase_id=p.id
                                WHERE p.conversacion_id=c.id AND p.estado='ABIERTO' AND a.estado='PROGRAMADA')
                AND NOT EXISTS (SELECT 1 FROM envio e WHERE e.conversacion_id=c.id AND e.estado='PENDIENTE')
                AND NOT EXISTS (SELECT 1 FROM pase_humano p WHERE p.conversacion_id=c.id
                                AND p.estado<>'CERRADO' AND p.motivo=%s)
                AND (SELECT max(m.created_at) FROM mensaje m WHERE m.conversacion_id=c.id
                     AND m.direccion='SALIENTE' AND m.procedencia='VIVO') < now() - make_interval(mins => %s)
                RETURNING c.id,c.ambito""",
                (INVITACION_EX, minutos),
            ).fetchall()
            for fila in filas:
                pases().cerrar(conn, fila, "bot")
        return len(filas)

    @staticmethod
    def _anotar_grupo(conn, turno: dict, efecto: dict) -> None:
        """Spec 013: qué enlace de grupo se mandó a la persona (no se repite sin pedido) y, si eligió
        cuál para una
        campaña, esa elección (se respeta para esa campaña y no cambia su ciudad guardada)."""
        envio = efecto.get("envio")
        if envio:
            conn.execute(
                """INSERT INTO grupo_whatsapp_envio(id,ambito,interlocutor,conversacion_id,campana_id,
                grupo_ref,enlace,motivo)
                VALUES(%s,%s,%s,%s,%s::uuid,%s,%s,%s)""",
                (
                    nuevo_id(),
                    turno["ambito"],
                    turno["interlocutor"],
                    turno["id"],
                    envio.get("campana_id"),
                    envio["grupo_ref"],
                    envio["enlace"],
                    envio["motivo"],
                ),
            )
        eleccion = efecto.get("eleccion")
        if eleccion:
            conn.execute(
                """INSERT INTO grupo_whatsapp_eleccion(ambito,interlocutor,campana_id,grupo_ref)
                VALUES(%s,%s,%s::uuid,%s)
                ON CONFLICT(ambito,interlocutor,campana_id) DO UPDATE SET grupo_ref=EXCLUDED.grupo_ref""",
                (turno["ambito"], turno["interlocutor"], eleccion["campana_id"], eleccion["grupo_ref"]),
            )

    PAUSA_CIERRE_S = 4

    @staticmethod
    def _pregunta_algo(propuesta: Propuesta) -> bool:
        """Una respuesta que pregunta (texto con «?», botones o lista) espera algo de la persona: el cierre
        no va detrás, porque captación, grupos e inscripción leen el último mensaje del bot para saber qué
        preguntó."""
        if (
            getattr(propuesta, "burbujas", None) is not None
            or getattr(propuesta, "contenido", None) is not None
        ):
            return True
        return "?" in propuesta.respuesta

    def _salidas(
        self, propuesta: Propuesta, en_red: bool, cierre: str | None = None
    ) -> list[tuple[dict, datetime | None]]:
        """`[(contenido, no_antes_de)]`: un mensaje para una respuesta normal; las burbujas del agente con IA
        (más la pregunta o el enlace que armó el código) con su hora de salida. Con `cierre` (la primera
        respuesta de un chat, incidente I-008), un último mensaje sale `PAUSA_CIERRE_S` después."""
        salidas = self._salidas_de(propuesta, en_red)
        if cierre:
            ultima = max((h for _, h in salidas if h is not None), default=ahora())
            salidas.append(
                ({"type": "text", "body": cierre}, ultima + timedelta(seconds=self.PAUSA_CIERRE_S))
            )
        return salidas

    def _salidas_de(self, propuesta: Propuesta, en_red: bool) -> list[tuple[dict, datetime | None]]:
        burbujas = getattr(propuesta, "burbujas", None)
        final = getattr(propuesta, "contenido_final", None)
        if burbujas is None:
            interactivo = getattr(propuesta, "contenido", None)
            content = (
                ADAPTADOR_CONTENIDO.validate_python(interactivo.model_dump(mode="json")).model_dump(
                    mode="json"
                )
                if interactivo is not None
                else {"type": "text", "body": propuesta.respuesta}
            )
            return [(adaptar_contenido(content) if en_red else content, None)]
        contenidos = [{"type": "text", "body": b} for b in burbujas]
        if final is not None:
            contenidos.append(
                ADAPTADOR_CONTENIDO.validate_python(final.model_dump(mode="json")).model_dump(mode="json")
            )
        textos = [c.get("body", "") for c in contenidos]
        ajustes = self.almacen.settings
        horas = horarios(
            textos,
            ahora(),
            azar=random.Random(),
            minimo=ajustes.agente_pausa_min_s,
            maximo=ajustes.agente_pausa_max_s,
        )
        return list(zip(contenidos, horas, strict=True))

    @staticmethod
    def _escribir_salida(
        conn, turno, propuesta, content, secuencia, revision, grant_id, en_red, clave, no_antes_de
    ) -> None:
        """Un mensaje saliente y su envío (el despachador de siempre lo manda y la política lo juzga)."""
        mid, eid = nuevo_id(), nuevo_id()
        texto = content.get("body", propuesta.respuesta) if (en_red or no_antes_de) else propuesta.respuesta
        conn.execute(
            """INSERT INTO mensaje(id,ambito,cuenta_id,conversacion_id,secuencia,direccion,tipo,texto,
            contenido,payload_hash,occurred_at) VALUES(%s,%s,%s,%s,%s,'SALIENTE',%s,%s,%s,%s,%s)""",
            (
                mid,
                turno["ambito"],
                turno["cuenta_id"],
                turno["id"],
                secuencia,
                content["type"],
                texto,
                Jsonb(content),
                digest(content),
                ahora(),
            ),
        )
        conn.execute(
            """INSERT INTO envio(id,ambito,cuenta_id,conversacion_id,mensaje_id,idempotency_key,
            payload_hash,origen,contenido,autorizacion,expected_revision,valid_until,derivacion,
            destino_remoto,no_antes_de) VALUES(%s,%s,%s,%s,%s,%s,%s,'RESPUESTA',%s,%s,%s,%s,%s,%s,%s)""",
            (
                eid,
                turno["ambito"],
                turno["cuenta_id"],
                turno["id"],
                mid,
                clave,
                digest(content),
                Jsonb(content),
                Jsonb({"id": str(grant_id), "revision": 1}),
                revision,
                ahora() + timedelta(minutes=5),
                propuesta.derivar,
                "portero" if en_red else None,
                no_antes_de,
            ),
        )

    def completar(
        self,
        turno: dict,
        propuesta: Propuesta,
        modelo: str,
        consumo=None,
        efectos: EfectosVinculo | EfectosPostulante | None = None,
        config_version: str | None = None,
    ) -> bool:
        """Confirma el turno en una transacción. `efectos` son los del vínculo con EX (spec 007) y, desde
        la spec 014, el modo flujo normal y el contexto del postulante: se aplican aquí, junto a la
        respuesta, o no se aplican si el turno se descarta (entró otro mensaje)."""
        with self.almacen.conexion() as conn:
            # Orden compartido con ingreso/despacho: sujeto -> cuenta -> conversación -> envío.
            bloquear_sujeto(conn, turno["ambito"], turno["interlocutor"])
            canal = conn.execute(
                "SELECT id,proveedor FROM cuenta_canal WHERE id=%s FOR UPDATE", (turno["cuenta_id"],)
            ).fetchone()
            actual = conn.execute(
                "SELECT * FROM conversacion WHERE id=%s FOR UPDATE", (turno["id"],)
            ).fetchone()
            valido = (
                actual["worker_token"] == turno["worker_token"]
                and actual["revision"] == turno["revision"]
                and actual["atencion"] == "AUTOMATICA"
                and actual["lease_until"] > ahora()
                and not suprimida(conn, turno["ambito"], turno["interlocutor"])
            )
            if not valido:
                if actual["worker_token"] == turno["worker_token"]:
                    conn.execute(
                        "UPDATE conversacion SET worker_token=NULL,lease_until=NULL WHERE id=%s",
                        (turno["id"],),
                    )
                return False
            if getattr(propuesta, "silencio", False):
                # Turno atendido sin contestar (capturas repetidas de un pago): no se le escribe nada. Con
                # `baja` (el agente entendió «ya no me escriban») queda además en `supresion`.
                if getattr(propuesta, "baja", False):
                    self.almacen.registrar_baja(conn, turno["ambito"], turno["interlocutor"])
                conn.execute(
                    """UPDATE conversacion SET revision=%s,procesada_hasta=%s,worker_token=NULL,
                    lease_until=NULL WHERE id=%s""",
                    (actual["revision"] + 1, turno["ultima_entrada_secuencia"], turno["id"]),
                )
                return True
            postulante, flujo_normal, contexto = (
                aplicar_efectos(conn, turno, efectos) if efectos else (False, None, None)
            )
            en_red = canal["proveedor"] != "whatsapp"
            for dato in propuesta.datos:
                mensaje = next(m for m in turno["entradas"] if m["texto"] == dato.evidencia)
                oid = nuevo_id()
                inserted = conn.execute(
                    """INSERT INTO observacion(id,ambito,conversacion_id,mensaje_id,sujeto,
                    campo,valor,evidencia,confianza,productor)
                    VALUES(%s,%s,%s,%s,'interlocutor',%s,%s,%s,%s,%s)
                    ON CONFLICT(mensaje_id,campo) DO NOTHING RETURNING id""",
                    (
                        oid,
                        turno["ambito"],
                        turno["id"],
                        mensaje["id"],
                        dato.campo,
                        dato.valor,
                        dato.evidencia,
                        dato.confianza,
                        modelo,
                    ),
                ).fetchone()
                # Una persona de red no tiene contacto en el CRM hasta el vínculo: lo captado queda en el bot.
                if inserted and not en_red:
                    sujeto = SujetoCanal(
                        account_id=turno["cuenta_id"],
                        conversation_id=turno["id"],
                        interlocutor=turno["interlocutor"],
                        message_id=mensaje["id"],
                        provider_message_id=mensaje["provider_message_id"],
                        occurred_at=mensaje["occurred_at"],
                        evidence_hash=mensaje["payload_hash"],
                    )
                    payload = CapturaCRM(
                        subject_ref=sujeto,
                        observacion_id=oid,
                        sujeto="interlocutor",
                        campo=dato.campo,
                        valor=dato.valor,
                        evidencia=dato.evidencia,
                        confianza=dato.confianza,
                    ).model_dump(mode="json", exclude_none=True)
                    sobre = SobreIntegracion(
                        schema_version=1,
                        event_id=nuevo_id(),
                        type="observacion.captada",
                        origin="conversation-service",
                        occurred_at=ahora(),
                        ambito=turno["ambito"],
                        entity_type="observacion",
                        entity_id=oid,
                        entity_version=1,
                        correlation_id=nuevo_id(),
                        payload=payload,
                        payload_hash=digest(payload),
                    )
                    ColaIntegracion(self.almacen).encolar(sobre, conn=conn)
            efecto_grupo = getattr(propuesta, "efecto_grupo", None)
            if efecto_grupo:
                self._anotar_grupo(conn, turno, efecto_grupo)
            efecto_vinculo = getattr(propuesta, "efecto_vinculo", None)
            if efecto_vinculo:
                aplicar_efecto_vinculo(conn, turno, efecto_vinculo)
            if getattr(propuesta, "saludo_cliente", False):
                # Spec 040: el texto de cliente sale una vez por ventana de 24 h; se anota con la respuesta.
                conn.execute(
                    "UPDATE cliente_cuenta SET saludado_en=now() WHERE cuenta_id=%s AND interlocutor=%s",
                    (turno["cuenta_id"], turno["interlocutor"]),
                )
            secuencia = actual["secuencia"]
            revision = actual["revision"] + 1
            grant_id = nuevo_id()
            conn.execute(
                """INSERT INTO autorizacion_envio(id,ambito,cuenta_id,interlocutor,
                    finalidad,evidencia,valid_until)
                VALUES(%s,%s,%s,%s,'SERVICIO',%s,%s)""",
                (
                    grant_id,
                    turno["ambito"],
                    turno["cuenta_id"],
                    turno["interlocutor"],
                    Jsonb(
                        {
                            "message_id": str(turno["entradas"][-1]["id"]),
                            "origen": canal["proveedor"].upper(),
                            "proposito": "respuesta_solicitada",
                        }
                    ),
                    turno["ultima_entrada"] + timedelta(hours=24),
                ),
            )
            # Una respuesta normal es un mensaje; la del agente con IA (spec 041) son varias burbujas con su
            # hora de salida: todas en ESTA transacción y con la misma `revision` esperada, así que si la
            # persona escribe en medio, las que faltan salen `revision_obsoleta` (no se le habla encima).
            # Incidente I-008: la primera respuesta de un chat, en un número con cierre, lleva ese mensaje
            # (no cuando pasa a una persona: ahí ya se le dijo que alguien le escribe).
            cierre = (
                turno.get("cuenta_cierre")
                if turno.get("primera_respuesta")
                and not propuesta.derivar
                and not en_red
                and not self._pregunta_algo(propuesta)
                else None
            )
            for i, (content, hora) in enumerate(self._salidas(propuesta, en_red, cierre)):
                secuencia += 1
                self._escribir_salida(
                    conn,
                    turno,
                    propuesta,
                    content,
                    secuencia,
                    revision,
                    grant_id,
                    en_red,
                    f"turno:{turno['id']}:{turno['ultima_entrada_secuencia']}" + (f":{i}" if i else ""),
                    hora,
                )
            for ref in getattr(propuesta, "reservas_vip", ()):
                conn.execute(
                    """INSERT INTO agente_vip_ofrecido(ambito,interlocutor,evento_ref) VALUES(%s,%s,%s)
                    ON CONFLICT DO NOTHING""",
                    (turno["ambito"], turno["interlocutor"], ref),
                )
            conn.execute(
                """INSERT INTO ejecucion_ia(id,ambito,conversacion_id,turno,modelo,
                    config_version,fuentes,motivo,tokens,costo)
                VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""",
                (
                    nuevo_id(),
                    turno["ambito"],
                    turno["id"],
                    turno["ultima_entrada_secuencia"],
                    modelo,
                    config_version or INSTRUCCIONES_VERSION,
                    Jsonb(propuesta.fuentes),
                    propuesta.motivo,
                    # Sin consumo medido queda NULL: costo desconocido, no cero.
                    consumo.tokens if consumo else None,
                    consumo.costo if consumo else None,
                ),
            )
            conn.execute(
                """UPDATE conversacion SET secuencia=%(secuencia)s,revision=%(revision)s,
                procesada_hasta=%(procesada)s,worker_token=NULL,lease_until=NULL,atencion=%(atencion)s,
                postulante=postulante OR %(postulante)s,
                flujo_normal_desde=CASE WHEN %(modo)s::boolean IS TRUE THEN coalesce(flujo_normal_desde,now())
                  WHEN %(modo)s::boolean IS FALSE THEN NULL ELSE flujo_normal_desde END,
                contexto_postulante=CASE WHEN %(cambia)s THEN %(contexto)s::jsonb
                  ELSE contexto_postulante END
                WHERE id=%(id)s""",
                {
                    "secuencia": secuencia,
                    "revision": revision,
                    "procesada": turno["ultima_entrada_secuencia"],
                    "atencion": "PENDIENTE_HUMANO" if propuesta.derivar else "AUTOMATICA",
                    "postulante": postulante,
                    "modo": flujo_normal,
                    "cambia": contexto is not None,
                    "contexto": Jsonb(contexto) if contexto else None,
                    "id": turno["id"],
                },
            )
            if propuesta.derivar:
                self._abrir_pase(conn, turno, propuesta)
            return True

    @staticmethod
    def _abrir_pase(conn, turno: dict, propuesta: Propuesta) -> None:
        """Spec 042 (R19): la conversación espera a una persona; queda su pase con motivo y resumen."""
        entradas = turno.get("entradas") or [{}]
        pases().abrir(
            conn,
            turno,
            motivo=propuesta.motivo,
            ultimo=entradas[-1].get("texto"),
            marca=(turno.get("marca") or {}).get("nombre"),
            resumen_agente=resumen_del_agente(propuesta),
        )


class ColaIntegracion:
    """Repositorio durable. Ningún callback remoto se ejecuta mientras mantiene locks SQL."""

    TERMINALES = frozenset({"APLICADO", "RECHAZADO", "CONFLICTO", "INTERVENCION"})

    def __init__(self, almacen: Almacen):
        self.almacen = almacen

    def encolar(self, sobre: SobreIntegracion, conn=None) -> dict:
        huella = digest(sobre.model_dump(mode="json"))
        with nullcontext(conn) if conn is not None else self.almacen.conexion() as tx:
            try:
                # Un savepoint permite informar conflicto sin dejar la transacción externa abortada.
                with tx.transaction():
                    nuevo = tx.execute(
                        """INSERT INTO trabajo_integracion(id,ambito,event_id,origen,entity_type,
                        entidad_id,secuencia,tipo,payload,payload_hash,envelope_hash,correlation_id,occurred_at)
                        VALUES(%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                        ON CONFLICT(ambito,event_id) DO NOTHING RETURNING *""",
                        (
                            nuevo_id(),
                            sobre.ambito,
                            sobre.event_id,
                            sobre.origin,
                            sobre.entity_type,
                            sobre.entity_id,
                            sobre.entity_version,
                            sobre.type,
                            Jsonb(sobre.payload),
                            sobre.payload_hash,
                            huella,
                            sobre.correlation_id,
                            sobre.occurred_at,
                        ),
                    ).fetchone()
            except errors.UniqueViolation:
                raise ErrorDominio(
                    "version_conflictiva", "La entidad ya tiene otro evento para esa versión"
                ) from None
            if nuevo:
                return nuevo
            anterior = tx.execute(
                "SELECT * FROM trabajo_integracion WHERE ambito=%s AND event_id=%s",
                (sobre.ambito, sobre.event_id),
            ).fetchone()
            if anterior["envelope_hash"] != huella:
                raise ErrorDominio("idempotencia_conflicto", "Mismo evento con contenido distinto")
            return anterior

    def tomar(self, tipo: str | None = None, origen: str | None = None) -> dict | None:
        """Orden por entidad: una versión espera a que la anterior exista y sea terminal.

        Un conflicto o rechazo terminal libera la versión siguiente; si no, la entidad quedaría
        bloqueada para siempre. El filtro tipo/origen impide reenviar eventos ajenos (eco).
        """
        with self.almacen.conexion() as conn:
            conn.execute("""UPDATE trabajo_integracion SET estado='PENDIENTE',worker_token=NULL,
                lease_until=NULL,revision=revision+1 WHERE estado='PROCESANDO' AND lease_until<=now()""")
            trabajo = conn.execute(
                """SELECT t.* FROM trabajo_integracion t
                WHERE t.estado='PENDIENTE' AND t.next_at<=now()
                AND (%(tipo)s::text IS NULL OR t.tipo=%(tipo)s)
                AND (%(origen)s::text IS NULL OR t.origen=%(origen)s)
                AND NOT EXISTS(SELECT 1 FROM trabajo_integracion p WHERE p.ambito=t.ambito
                  AND p.origen=t.origen AND p.entity_type=t.entity_type AND p.entidad_id=t.entidad_id
                  AND p.secuencia<t.secuencia AND p.estado IN ('PENDIENTE','PROCESANDO'))
                AND (t.secuencia=1 OR EXISTS(SELECT 1 FROM trabajo_integracion p WHERE p.ambito=t.ambito
                  AND p.origen=t.origen AND p.entity_type=t.entity_type AND p.entidad_id=t.entidad_id
                  AND p.secuencia=t.secuencia-1 AND p.estado NOT IN ('PENDIENTE','PROCESANDO')))
                ORDER BY t.created_at FOR UPDATE OF t SKIP LOCKED LIMIT 1""",
                {"tipo": tipo, "origen": origen},
            ).fetchone()
            if trabajo is None:
                return None
            token = uuid4()
            return conn.execute(
                """UPDATE trabajo_integracion SET estado='PROCESANDO',worker_token=%s,
                lease_until=now()+(%s * interval '1 second'),intentos=intentos+1,revision=revision+1
                WHERE id=%s RETURNING *""",
                (token, self.almacen.settings.lease_seconds, trabajo["id"]),
            ).fetchone()

    def completar(self, trabajo: dict, estado: str, resultado: dict) -> bool:
        if estado not in self.TERMINALES:
            raise ValueError("Estado terminal de integración inválido")
        with self.almacen.conexion() as conn:
            actualizado = conn.execute(
                """UPDATE trabajo_integracion SET estado=%s,resultado=%s,
                worker_token=NULL,lease_until=NULL,revision=revision+1
                WHERE id=%s AND worker_token=%s AND revision=%s AND estado='PROCESANDO'
                  AND lease_until>now() RETURNING id""",
                (estado, Jsonb(resultado), trabajo["id"], trabajo["worker_token"], trabajo["revision"]),
            ).fetchone()
            return actualizado is not None

    def reintentar(self, trabajo: dict, demora_s: float) -> bool:
        if not 0 <= demora_s <= 3600:
            raise ValueError("Demora de reintento fuera de límite")
        with self.almacen.conexion() as conn:
            actualizado = conn.execute(
                """UPDATE trabajo_integracion SET estado='PENDIENTE',worker_token=NULL,
                lease_until=NULL,next_at=now()+(%s * interval '1 second'),revision=revision+1
                WHERE id=%s AND worker_token=%s AND revision=%s AND estado='PROCESANDO'
                  AND lease_until>now() RETURNING id""",
                (demora_s, trabajo["id"], trabajo["worker_token"], trabajo["revision"]),
            ).fetchone()
            return actualizado is not None
