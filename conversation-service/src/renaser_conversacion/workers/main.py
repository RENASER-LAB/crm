import asyncio
import logging

import httpx

from renaser_conversacion.agentes.coordinador import Coordinador, motor_configurado
from renaser_conversacion.dominio.captura_pago import CapturasDePago
from renaser_conversacion.dominio.dialogo_testimonio import DialogoDeTestimonio
from renaser_conversacion.dominio.flujos_recorrido import FlujosRecorrido
from renaser_conversacion.dominio.operaciones import HerramientasNegocio
from renaser_conversacion.dominio.postulantes import PostulantesEX
from renaser_conversacion.dominio.presupuesto import Presupuestos
from renaser_conversacion.dominio.seguimiento_recorrido import SeguimientoNoResponde
from renaser_conversacion.infraestructura.agente_modelo import modelo_configurado
from renaser_conversacion.infraestructura.coach_modelo import modelo_coach
from renaser_conversacion.infraestructura.consola import aprovisionar_sin_romper
from renaser_conversacion.infraestructura.crm import ClienteCRM
from renaser_conversacion.infraestructura.crm_grupos import CrmGrupos
from renaser_conversacion.infraestructura.crm_lecciones import CrmLecciones
from renaser_conversacion.infraestructura.crm_testimonios import CrmTestimonios
from renaser_conversacion.infraestructura.ex import cliente_ex
from renaser_conversacion.infraestructura.medios import (
    CanalMediosFake,
    CanalMediosMeta,
    ProcesadorMedios,
    almacen_privado_configurado,
)
from renaser_conversacion.infraestructura.meta import canal_configurado
from renaser_conversacion.infraestructura.meta_registro import registro_configurado
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.infraestructura.transcripcion import transcriptor_configurado
from renaser_conversacion.settings import Settings
from renaser_conversacion.workers.alertas import Alertas
from renaser_conversacion.workers.atribuciones import (
    Atribuciones,
    Flujos,
    InteresRespuestas,
    RecorridosCambio,
)
from renaser_conversacion.workers.coach import Coach
from renaser_conversacion.workers.conocimiento import ConocimientoCRM
from renaser_conversacion.workers.envios import Despachador
from renaser_conversacion.workers.experimentos import Experimentos
from renaser_conversacion.workers.lecciones import AvisoDeRespuesta
from renaser_conversacion.workers.pagos import Pagos
from renaser_conversacion.workers.plantillas import PlantillasMeta
from renaser_conversacion.workers.postulantes import BajasEX, PasoPostulantes, ResultadosRecordatoriosEX
from renaser_conversacion.workers.publicador import Publicador
from renaser_conversacion.workers.recorridos import Hechos
from renaser_conversacion.workers.retencion import Retencion
from renaser_conversacion.workers.sincronizacion import Sincronizacion
from renaser_conversacion.workers.testimonios import EntregaTestimonios
from renaser_conversacion.workers.turnos import Turnos

INTERVALO_ALERTAS_S = 15
INTERVALO_PUBLICADOR_S = 15
# Archivos del chat saliendo a la vez (spec 053), siempre de chats distintos: uno que Meta tarda en bajar no
# deja esperando a los demás.
ARCHIVOS_A_LA_VEZ = 2

logger = logging.getLogger("renaser.worker")


async def despachar_archivos(almacen, envios: Despachador):
    """La fila de los archivos del chat (spec 053), aparte del ciclo: mientras el canal baja uno grande, el
    bot sigue contestando a los demás."""
    while True:
        try:
            if not await asyncio.to_thread(almacen.listo) or not await asyncio.to_thread(envios.una_vez):
                await asyncio.sleep(0.5)
        except Exception:
            logger.warning("Fila de archivos detenida temporalmente; se reintenta")
            await asyncio.sleep(1)


def filas_de_archivos(almacen, canal) -> list[asyncio.Task]:
    return [
        asyncio.create_task(despachar_archivos(almacen, Despachador(almacen, canal, archivos=True)))
        for _ in range(ARCHIVOS_A_LA_VEZ)
    ]


async def main():
    settings = Settings()
    if not settings.database_url.get_secret_value():
        raise RuntimeError("Configure CONVERSATION_DATABASE_URL; no existe almacenamiento en RAM")
    almacen = Almacen(settings)
    almacen.abrir()
    crm = ClienteCRM.configurado(settings)
    herramientas = HerramientasNegocio(almacen, crm) if crm else None
    sincronizacion = Sincronizacion(almacen, crm) if crm else None
    # Lo que el bot sabe de eventos y campañas sale del feed del CRM (sin CRM: solo lo publicado a mano).
    conocimiento = ConocimientoCRM(almacen, crm, settings.crm_cuentas) if crm else None
    # Hechos del canal que aplica el CRM: enlace (c:…) de campaña y respuestas de Flows.
    entregas = (
        [
            Atribuciones(almacen, crm),
            Flujos(almacen, crm),
            InteresRespuestas(almacen, crm),
            RecorridosCambio(almacen, crm),
        ]
        if crm
        else []
    )
    # Postulantes de EX (spec 007): con el modo apagado no se arranca nada nuevo.
    ex = cliente_ex(settings, almacen)
    if ex:
        entregas.append(BajasEX(almacen, ex))
        # V97 de EX: cómo terminó en Meta cada recordatorio a un invitado de Drive.
        entregas.append(ResultadosRecordatoriosEX(almacen, ex))
    # Cada envío de un paso A/B (spec 043) llega al CRM una vez; sin filas no hace nada.
    experimentos = Experimentos(almacen, crm)
    # Hechos del CRM (inscripción, pago, check-in) que mueven el estado de los recorridos; la BAJA los cierra.
    hechos = Hechos(almacen, crm)
    pagos = Pagos(almacen, crm)
    presupuestos = Presupuestos(almacen)
    coordinador = Coordinador(settings, motor_configurado(settings), presupuestos=presupuestos)
    testimonios = DialogoDeTestimonio(
        almacen,
        modelo_configurado(settings),  # con el agente apagado no hay modelo: respuesta fija
        None,  # el canal de medios se conecta abajo, junto a las capturas de pago
        CrmTestimonios(crm) if crm else None,
    )
    turnos = Turnos(
        almacen,
        coordinador,
        herramientas,
        PasoPostulantes(almacen, ex) if ex else None,
        # Spec 041: solo para el respaldo si el trabajador del agente no atiende; con el modo apagado, None.
        agente_modelo=modelo_configurado(settings),
        testimonios=testimonios,
    )
    # Sin STT configurado, cada audio se deriva a una persona («transcripcion_no_disponible»).
    privado = almacen_privado_configurado(settings)
    medios_http = None
    if settings.channel_mode == "meta":
        medios_http = httpx.AsyncClient(timeout=settings.meta_timeout_s)
        canal_medios = CanalMediosMeta(
            settings.meta_token.get_secret_value(), settings.meta_api_version, medios_http
        )
    else:
        canal_medios = CanalMediosFake()
    # Spec 042: la captura de un pago pendiente se descarga y se guarda privada (solo esas imágenes).
    turnos.pagos.capturas = CapturasDePago(almacen, canal_medios, privado)
    testimonios.canal = canal_medios  # Spec 044: el video de un testimonio se descarga por el mismo canal
    medios = ProcesadorMedios(
        almacen,
        canal_medios,
        transcriptor_configurado(settings),
        privado,
        presupuestos,
    )
    retencion = Retencion(almacen, privado)
    # Seguimiento a quien no responde (spec 036): programa, detiene y envía los pasos vencidos cada minuto.
    seguimiento = SeguimientoNoResponde(almacen)
    # Flujos del recorrido (spec 039): nacen apagados; encendidos, cancelan y envían lo vencido cada minuto.
    flujos = FlujosRecorrido(almacen)
    # Alertas del pase sin atender (spec 042): apagadas por defecto; cada 15 s para llegar a los 5 y 15 min.
    alertas = Alertas(almacen)
    # Coach de conversaciones (spec 043): apagado por defecto; con otro modo corre en su propio ciclo.
    coach = Coach(almacen, modelo_coach(settings))
    # Publicador asistido de grupos (spec 044): apagado por defecto; sin CRM no hace nada.
    publicador = Publicador(almacen, CrmGrupos(crm) if crm else None)
    # Entrega al CRM del resumen, el permiso y la revocación de un testimonio (spec 044); apagada por defecto.
    entrega_testimonios = EntregaTestimonios(almacen, CrmTestimonios(crm) if crm else None)
    # Aviso al CRM de que la persona respondió, para que entregue su lección pendiente (spec 044, G5).
    aviso_de_respuesta = AvisoDeRespuesta(almacen, CrmLecciones(crm) if crm else None)
    tarea_coach = asyncio.create_task(coach.correr()) if settings.coach_modo != "apagado" else None
    mantenimiento = 0.0
    ultima_alerta = 0.0
    ultimo_publicador = 0.0
    envios = Despachador(almacen, canal_configurado(settings), archivos=False)
    canal_archivos = canal_configurado(settings, timeout_s=settings.archivo_timeout_s)
    tareas_archivos = filas_de_archivos(almacen, canal_archivos)
    # Las plantillas aprobadas en Meta pasan solas a `plantilla_autorizada` (sin esto no sale ningún
    # recordatorio del CRM).
    plantillas = PlantillasMeta(almacen, settings, registro_configurado(settings))
    try:
        while True:
            try:
                if not await asyncio.to_thread(almacen.listo):
                    raise RuntimeError("Migraciones pendientes")
                ocupado = await medios.una_vez()
                ocupado = await turnos.una_vez() or ocupado
                if herramientas:
                    ocupado = await herramientas.una_vez() or ocupado
                if sincronizacion:
                    ocupado = await sincronizacion.una_vez() or ocupado
                if conocimiento:
                    ocupado = await conocimiento.una_vez() or ocupado
                for entrega in entregas:
                    ocupado = await entrega.una_vez() or ocupado
                ocupado = await experimentos.una_vez() or ocupado
                ocupado = await entrega_testimonios.una_vez() or ocupado
                ocupado = await hechos.una_vez() or ocupado
                ocupado = await pagos.una_vez() or ocupado
                ocupado = await asyncio.to_thread(envios.una_vez) or ocupado
                if herramientas:
                    ocupado = await asyncio.to_thread(herramientas.notificar_una_vez) or ocupado
                reloj = asyncio.get_running_loop().time()
                if reloj - ultima_alerta > INTERVALO_ALERTAS_S:
                    ultima_alerta = reloj
                    ocupado = await asyncio.to_thread(alertas.una_vez) or ocupado
                if reloj - ultimo_publicador > INTERVALO_PUBLICADOR_S:
                    ultimo_publicador = reloj
                    ocupado = await publicador.una_vez() or ocupado
                    ocupado = await aviso_de_respuesta.una_vez() or ocupado
                if reloj - mantenimiento > 60:
                    mantenimiento = reloj
                    # La Consola del equipo se deja lista sola (al arrancar y cada minuto, idempotente).
                    await asyncio.to_thread(aprovisionar_sin_romper, almacen, settings)
                    await asyncio.to_thread(plantillas.una_vez)
                    await asyncio.to_thread(seguimiento.una_vez)
                    await asyncio.to_thread(flujos.una_vez)
                    await asyncio.to_thread(presupuestos.vencer_reservas)
                    if minutos := settings.devolver_al_bot_min:
                        await asyncio.to_thread(turnos.cola.devolver_sin_atender, minutos)
                    if tope := settings.presupuesto_modelo_usd_mes:
                        await asyncio.to_thread(presupuestos.asegurar_mes, tope)
                    await asyncio.to_thread(medios.purgar_vencidos)
                    await asyncio.to_thread(retencion.purgar_qr_vencidos)
                    await asyncio.to_thread(retencion.purgar_retencion)
                    if ex:
                        await asyncio.to_thread(PostulantesEX(almacen).purgar_esperas)
                if not ocupado:
                    await asyncio.sleep(0.2)
            except asyncio.CancelledError:
                raise
            except Exception:
                logger.warning("Worker detenido temporalmente; reintento sin efectos en memoria")
                await asyncio.sleep(1)
    finally:
        for tarea in tareas_archivos:
            tarea.cancel()
        if tarea_coach:
            tarea_coach.cancel()
        if crm:
            await crm.http.aclose()
        if ex:
            await ex.aclose()
        if medios_http:
            await medios_http.aclose()
        almacen.cerrar()


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    asyncio.run(main())
