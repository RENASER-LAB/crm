"""El diálogo del testimonio en el turno (spec 044, G6, G7 y G8): resumen, permiso y video.

Un gancho **antes** del agente: si la persona contesta un pedido de resumen (o está en medio del diálogo),
la máquina (`testimonio.siguiente`) decide y el agente solo redacta la respuesta personal en el modo
`resumen_clase`. Su cita se verifica (`verificar_cita`); si no vale, o el modelo está apagado o falla,
sale un texto fijo. **La IA no otorga el permiso**: lo da la persona, con el botón o con una frase de la
tabla, y queda con su evidencia. Nace apagado (`CONVERSATION_TESTIMONIOS_MODO`) y solo donde la marca
pide testimonios (`facts.testimonios.pedir`).
"""

import asyncio
import logging
from datetime import UTC, datetime

import httpx

from renaser_conversacion.dominio import testimonio as t
from renaser_conversacion.dominio.agente_contexto import enmascarar
from renaser_conversacion.dominio.agente_guardas import es_delicado
from renaser_conversacion.dominio.cita_verificada import verificar_cita
from renaser_conversacion.dominio.contratos import ContenidoInteractivo
from renaser_conversacion.dominio.grupos import opcion_elegida
from renaser_conversacion.dominio.modelos import ErrorDominio, Propuesta
from renaser_conversacion.dominio.proposito import pedido_abierto
from renaser_conversacion.infraestructura.cifrado import ErrorCifrado, token_propio
from renaser_conversacion.infraestructura.crm_testimonios import MAX_VIDEO_BYTES, MIME_VIDEO
from renaser_conversacion.infraestructura.testimonios import TestimoniosPostgres

logger = logging.getLogger("renaser.testimonios")
MODELO = "testimonio-v1"
VERSION_PREGUNTA = "permiso-v1"
DESCARGA_TIMEOUT_S = 30


class PropuestaTestimonio(Propuesta):
    """Burbujas del diálogo y, si toca, la pregunta del permiso con sus tres botones (la arma el código)."""

    burbujas: list[str] = []
    contenido_final: ContenidoInteractivo | None = None


def semilla_de(turno: dict) -> str:
    return f"{turno['ambito']}:{turno['interlocutor']}"


class DialogoDeTestimonio:
    MODELO = MODELO

    def __init__(self, almacen, modelo=None, canal_medios=None, crm=None, repo=None):
        self.almacen, self.modelo, self.canal, self.crm = almacen, modelo, canal_medios, crm
        self.repo = repo or TestimoniosPostgres()

    # ---- ¿aplica? ----
    def _activo(self, turno: dict) -> bool:
        pide = ((turno.get("marca") or {}).get("testimonios") or {}).get("pedir") is True
        return (
            self.almacen.settings.testimonios_modo != "apagado"
            and pide
            and turno.get("proveedor", "whatsapp") == "whatsapp"
        )

    def _situacion(self, turno: dict) -> dict | None:
        """El pedido de esta persona (lo abre si contesta un pedido de resumen del CRM); None si no hay."""
        if "_testimonio" in turno:
            return turno["_testimonio"]
        primera = min((e["secuencia"] for e in turno["entradas"]), default=None)
        with self.almacen.conexion() as conn:
            abierto = pedido_abierto(conn, turno["id"], antes_de=primera)
            if abierto and abierto["proposito"] == "PEDIDO_RESUMEN":
                self.repo.abrir(conn, turno, abierto["proposito_ref"] or "resumen")
            pedido = self.repo.vigente(conn, turno["id"])
        turno["_testimonio"] = pedido
        return pedido

    async def pide_resumen(self, turno: dict) -> bool:
        """¿Contesta un pedido de resumen? (para el audio cuando la transcripción está apagada)."""
        if not self._activo(turno):
            return False
        pedido = await asyncio.to_thread(self._situacion, turno)
        return pedido is not None and pedido["estado"] == t.RESUMEN_PEDIDO

    async def espera_video(self, turno: dict) -> bool:
        """¿Llegó el video que se pidió? Entonces no es un adjunto a derivar: lo recibe este diálogo."""
        if not self._activo(turno) or not turno["entradas"] or turno["entradas"][-1]["tipo"] != "video":
            return False
        pedido = await asyncio.to_thread(self._situacion, turno)
        return pedido is not None and pedido["estado"] == t.VIDEO_PEDIDO

    # ---- el turno ----
    @staticmethod
    def _entrada(turno: dict) -> tuple[t.Entrada, dict] | None:
        """Lo último que llegó, como entrada de la máquina, y su mensaje; None si no es del diálogo."""
        entrantes = [e for e in turno["entradas"] if e.get("direccion", "ENTRANTE") == "ENTRANTE"]
        if not entrantes:
            return None
        ultimo = entrantes[-1]
        if ultimo["tipo"] == "video":
            return t.Entrada.de_video(), ultimo
        boton = opcion_elegida(ultimo.get("contenido") or {})
        if boton:
            return (t.Entrada.de_boton(boton), ultimo) if boton.startswith("permiso:") else None
        texto = (ultimo.get("texto") or "").strip()
        if not texto:
            return None
        if ultimo.get("origen_texto") == "transcripcion":
            return t.Entrada.de_audio(texto), ultimo
        return (t.Entrada.de_texto(texto), ultimo) if ultimo["tipo"] == "text" else None

    async def atender(self, turno: dict) -> PropuestaTestimonio | None:
        if not self._activo(turno):
            return None
        pedido = await asyncio.to_thread(self._situacion, turno)
        leido = self._entrada(turno) if pedido else None
        if pedido is None or leido is None:
            return None
        entrada, mensaje = leido
        orden = t.siguiente(pedido["estado"], entrada, pedir=True, tiene_resumen=bool(pedido["resumen"]))
        if orden.estado == pedido["estado"] and not orden.acciones:
            return None  # nada que hacer: el turno sigue como siempre
        return await self._aplicar(turno, pedido, entrada, mensaje, orden)

    async def _aplicar(self, turno, pedido, entrada, mensaje, orden) -> PropuestaTestimonio:
        semilla = semilla_de(turno)
        burbujas: list[str] = []
        final: ContenidoInteractivo | None = None
        if t.GUARDAR_RESUMEN in orden.acciones:
            texto = entrada.texto.strip()[:4000]
            await asyncio.to_thread(self._guardar_resumen, turno, pedido, texto, entrada.tipo)
            burbujas, propone = await self._responder_con_el_agente(turno, texto)
            if (
                propone
                and t.PEDIR_PERMISO
                in t.siguiente(
                    t.RESUMEN_RECIBIDO, t.Entrada.del_agente(), pedir=True, tiene_resumen=True
                ).acciones
            ):
                await asyncio.to_thread(self._cambiar, pedido["id"], t.PERMISO_PEDIDO)
                final = t.contenido_de_permiso(semilla)
        elif t.REPREGUNTAR in orden.acciones:
            final = t.contenido_de_permiso(semilla, repregunta=True)
        elif t.OTORGAR_PERMISO in orden.acciones:
            await asyncio.to_thread(self._otorgar, turno, pedido, entrada, orden)
            burbujas = [t.texto_de("PEDIR_VIDEO", semilla, preguntas=t.preguntas_del_video())]
        elif t.REGISTRAR_NEGATIVA in orden.acciones:
            await asyncio.to_thread(self._negar, turno, pedido, entrada)
            burbujas = [t.texto_de("AGRADECER_SIN_PERMISO", semilla)]
        elif t.REVOCAR in orden.acciones:
            await asyncio.to_thread(self._revocar, turno, pedido)
            burbujas = [t.texto_de("AGRADECER_REVOCACION", semilla)]
        elif t.SUBIR_VIDEO in orden.acciones:
            burbujas = [await self._recibir_video(turno, pedido, mensaje, semilla)]
        respuesta = "\n".join(burbujas) or (final.body if final else "")
        return PropuestaTestimonio(
            respuesta=respuesta, burbujas=burbujas, contenido_final=final, motivo=f"testimonio:{orden.estado}"
        )

    # ---- lo que cambia en la base (una transacción por paso) ----
    def _base(self, turno: dict, pedido: dict) -> dict:
        return {
            "account_id": str(turno["cuenta_id"]),
            "conversacion_ref": str(turno["id"]),
            "referencia": pedido["referencia"],
            "campana_id": str(pedido["campana_id"]) if pedido["campana_id"] else None,
            "telefono": turno["interlocutor"],
        }

    def _cambiar(self, pedido_id, estado: str, **campos) -> None:
        with self.almacen.conexion() as conn:
            self.repo.actualizar(conn, pedido_id, estado, **campos)

    def _guardar_resumen(self, turno, pedido, texto: str, tipo: str) -> None:
        canal_del_resumen = "AUDIO" if tipo == "AUDIO" else "TEXTO"
        with self.almacen.conexion() as conn:
            self.repo.actualizar(
                conn, pedido["id"], t.RESUMEN_RECIBIDO, resumen=texto, resumen_via=canal_del_resumen
            )
            self.repo.encolar_entrega(
                conn,
                pedido["id"],
                "RESUMEN",
                self._base(turno, pedido)
                | {"resumen": texto, "canal": canal_del_resumen, "nombre": self.repo.nombre_de(conn, turno)},
            )

    @staticmethod
    def _evidencia(entrada: t.Entrada) -> dict:
        """Lo que la persona dijo o tocó, cuándo y con qué pregunta: es la prueba del permiso."""
        return {
            "texto": entrada.boton or entrada.texto[:500],
            "hora": datetime.now(UTC).isoformat(),
            "version_pregunta": VERSION_PREGUNTA,
            "forma": "boton" if entrada.boton else "texto",
        }

    def _otorgar(self, turno, pedido, entrada, orden) -> None:
        evidencia = self._evidencia(entrada)
        with self.almacen.conexion() as conn:
            self.repo.actualizar(
                conn, pedido["id"], orden.estado, permiso=orden.permiso, permiso_evidencia=evidencia
            )
            nombre = self.repo.nombre_de(conn, turno) if orden.permiso == "CON_NOMBRE" else None
            self.repo.encolar_entrega(
                conn,
                pedido["id"],
                "PERMISO",
                self._base(turno, pedido)
                | {"permiso": orden.permiso, "evidencia": evidencia, "nombre_publico": nombre},
            )

    def _negar(self, turno, pedido, entrada) -> None:
        evidencia = self._evidencia(entrada)
        with self.almacen.conexion() as conn:
            self.repo.actualizar(
                conn, pedido["id"], t.SIN_PERMISO, permiso="SIN_PERMISO", permiso_evidencia=evidencia
            )
            self.repo.encolar_entrega(
                conn,
                pedido["id"],
                "PERMISO",
                self._base(turno, pedido) | {"permiso": "SIN_PERMISO", "evidencia": evidencia},
            )

    def _revocar(self, turno, pedido) -> None:
        with self.almacen.conexion() as conn:
            self.repo.actualizar(conn, pedido["id"], t.REVOCADO)
            self.repo.encolar_entrega(conn, pedido["id"], "REVOCACION", self._base(turno, pedido))

    # ---- la respuesta personal (el agente solo redacta) ----
    def _peticion(self, turno: dict, texto: str) -> dict:
        marca = turno.get("marca") or {}
        return {
            "version": 1,
            "turno": f"testimonio:{turno['ultima_entrada_secuencia']}",
            "instrucciones": str((marca.get("agente") or {}).get("instrucciones") or "")[:16_000],
            "voz": str(marca.get("voz") or "")[:3_000],
            "mensajes_nuevos": [{"texto": texto}],
            "modo": "resumen_clase",
            "resumen": {"texto": texto},
            "herramientas": [t.PROPONER_TESTIMONIO],
            "limites": {"timeout_s": self.almacen.settings.agente_timeout_s, "max_burbujas": 2},
        }

    async def _responder_con_el_agente(self, turno: dict, resumen: str) -> tuple[list[str], bool]:
        """(burbujas, el agente propone el testimonio). Cualquier problema: el texto fijo y sin propuesta."""
        fijo = [t.texto_de("GRACIAS_RESUMEN", semilla_de(turno))]
        if self.modelo is None or es_delicado(resumen):
            return fijo, False
        visto = enmascarar(resumen)[:4000]  # el modelo no recibe teléfonos, documentos, correos ni enlaces
        limite = self.almacen.settings.agente_timeout_s
        try:
            respuesta = await asyncio.wait_for(
                self.modelo.responder(self._peticion(turno, visto), limite), limite
            )
        except Exception:
            logger.warning("testimonio: el modelo no respondió; texto fijo")
            return fijo, False
        salida = respuesta.salida
        if not respuesta.disponible or salida is None or salida.tipo == "pase" or salida.tema_delicado:
            return fijo, False
        texto = "\n".join(salida.burbujas)
        if len(salida.burbujas) > 2 or not verificar_cita(texto, visto):
            return fijo, False
        propuestas = [a for a in salida.acciones if a.herramienta == t.PROPONER_TESTIMONIO]
        indebida = any(a.herramienta != t.PROPONER_TESTIMONIO for a in salida.acciones) or any(
            set(a.parametros) - {"cambio"} for a in propuestas
        )
        return (fijo, False) if indebida else (list(salida.burbujas), bool(propuestas))

    # ---- el video (G8) ----
    async def _recibir_video(self, turno: dict, pedido: dict, mensaje: dict, semilla: str) -> str:
        """Descarga el video por `media_id` (≤ 16 MB, mp4 o 3gpp) y lo sube al CRM; no deja copia local."""
        # Import local: `infraestructura.medios` importa `postgres`, que importa módulos del dominio.
        from renaser_conversacion.infraestructura.medios import MedioExcedido, MedioNoDisponible

        datos = (mensaje.get("contenido") or {}).get("video") or {}
        mime = str(datos.get("mime_type") or "").split(";", 1)[0].strip().lower()
        if mime not in MIME_VIDEO:
            return t.texto_de("VIDEO_FORMATO", semilla)
        if self.canal is None or self.crm is None or not pedido["crm_id"]:
            return t.texto_de("VIDEO_NO_SALIO", semilla)
        try:
            cuenta = await asyncio.to_thread(self._cuenta, turno)
            token = token_propio(cuenta, self.almacen.settings)
            async with asyncio.timeout(DESCARGA_TIMEOUT_S):
                descargado = await self.canal.descargar(
                    cuenta["cuenta_externa"], str(datos.get("id") or ""), MAX_VIDEO_BYTES, token
                )
        except MedioExcedido:
            return t.texto_de("VIDEO_GRANDE", semilla)
        except (MedioNoDisponible, ErrorCifrado, TimeoutError, httpx.HTTPError, OSError):
            return t.texto_de("VIDEO_NO_SALIO", semilla)
        if len(descargado.datos) > MAX_VIDEO_BYTES:
            return t.texto_de("VIDEO_GRANDE", semilla)
        try:
            await self.crm.subir_video(
                str(pedido["crm_id"]),
                descargado.datos,
                mime,
                f"testimonio-video:{mensaje['id']}",
                turno["cuenta_id"],
            )
        except ErrorDominio:
            return t.texto_de("VIDEO_NO_SALIO", semilla)
        await asyncio.to_thread(self._cambiar, pedido["id"], t.VIDEO_RECIBIDO)
        return t.texto_de("VIDEO_RECIBIDO", semilla)

    def _cuenta(self, turno: dict) -> dict:
        with self.almacen.conexion() as conn:
            return conn.execute(
                "SELECT cuenta_externa,token_cifrado FROM cuenta_canal WHERE id=%s", (turno["cuenta_id"],)
            ).fetchone()
