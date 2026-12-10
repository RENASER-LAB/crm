package com.renaser.crm.renaser_crm.leccion.aplicacion;

import com.renaser.crm.renaser_crm.leccion.dominio.Leccion;
import com.renaser.crm.renaser_crm.leccion.infraestructura.LeccionesJdbc;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PendientesDeLeccion;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * El audio de una lección que esperaba respuesta (spec 044, G5, FR-21, C-09): cuando la persona escribe, el bot avisa y el CRM entrega el audio como
 * mensaje libre (la ventana ya está abierta). <b>Una sola vez</b>: la fila pendiente se marca al salir y la clave lógica del envío es estable, así
 * que llamarlo dos veces no duplica. Sin pendientes no hace nada.
 */
@Service
public class EntregarLeccionesPendientes implements PendientesDeLeccion {

    private static final Logger log = LoggerFactory.getLogger(EntregarLeccionesPendientes.class);
    static final Duration VIGENCIA_ENLACE = Duration.ofHours(6);

    private final LeccionesJdbc repositorio;
    private final AtribucionSink atribuciones;
    private final MensajeriaSaliente mensajeria;
    private final ObjectProvider<EnlacesDeArchivos> enlaces;
    private final Clock reloj;
    private final TransactionTemplate tx;

    public EntregarLeccionesPendientes(LeccionesJdbc repositorio, AtribucionSink atribuciones, MensajeriaSaliente mensajeria,
                                       ObjectProvider<EnlacesDeArchivos> enlaces, Clock reloj,
                                       PlatformTransactionManager transacciones) {
        this.repositorio = repositorio;
        this.atribuciones = atribuciones;
        this.mensajeria = mensajeria;
        this.enlaces = enlaces;
        this.reloj = reloj;
        this.tx = new TransactionTemplate(transacciones);
    }

    @Override
    public void dejar(UUID asistenteId, UUID eventoId, int orden, Instant desde) {
        atribuciones.ultimaDe(asistenteId).flatMap(c -> repositorio.buscarPorOrden(c.campanaId(), orden))
                .ifPresent(l -> repositorio.dejarPendiente(asistenteId, l.id(), desde));
    }

    @Override
    public int entregar(UUID cuentaId, String telefonoE164) {
        List<UUID> asistentes = repositorio.asistentesDe(telefonoE164);
        int entregadas = 0;
        for (UUID asistente : asistentes) {
            entregadas += tx.execute(t -> entregarDe(asistente, cuentaId, telefonoE164));
        }
        return entregadas;
    }

    private int entregarDe(UUID asistenteId, UUID cuentaId, String telefono) {
        int entregadas = 0;
        for (Leccion l : repositorio.pendientesDe(asistenteId)) {
            var pieza = l.materialId() == null ? null : repositorio.piezaPorId(l.materialId()).orElse(null);
            EnlacesDeArchivos firmador = enlaces.getIfAvailable();
            if (pieza == null || firmador == null) {
                continue;
            }
            Instant ahora = reloj.instant();
            String enlace = firmador.enlace(pieza.archivoClave(), pieza.archivoMime(), ahora.plus(VIGENCIA_ENLACE));
            var audio = new MedioPorEnlace(MedioPorEnlace.Tipo.AUDIO, enlace, pieza.archivoMime(), pieza.archivoNombre());
            var resultado = mensajeria.enviar(PeticionEnvio.medio(asistenteId, telefono, audio, null, OrigenEnvio.A_PEDIDO)
                    .conClave("leccion-pendiente:" + asistenteId + ":" + l.id(), ahora).conCuenta(cuentaId)
                    .conProposito("LECCION", "leccion:" + l.orden()));
            log.info("leccion.pendiente asistenteId={} orden={} estado={} motivo={}", asistenteId, l.orden(), resultado.estado(), resultado.motivo());
            if (resultado.salio() || delegadoAlBot(resultado)) {
                repositorio.marcarEntregada(asistenteId, l.id(), ahora);
                entregadas++;
            }
        }
        return entregadas;
    }

    /**
     * El bot lo aceptó y lo dejó en su cola (202: «nunca confirma entrega»). En la agenda otra vuelta vuelve a preguntar con la misma clave; aquí nadie
     * vuelve a preguntar, así que un envío delegado cuenta como entregado: si no, el audio quedaría pendiente para siempre y cada mensaje de la persona
     * lo pediría de nuevo al bot.
     */
    private static boolean delegadoAlBot(ResultadoEnvio r) {
        return r.estado() == ResultadoEnvio.Estado.DIFERIDO && r.motivo() != null && r.motivo().startsWith("delegado_");
    }
}
