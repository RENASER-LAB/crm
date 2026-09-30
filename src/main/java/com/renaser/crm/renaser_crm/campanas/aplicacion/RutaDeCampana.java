package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.util.UUID;
import org.springframework.modulith.NamedInterface;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La ruta del bot propia de una campaña: encenderla, apagarla y copiarla del evento (FR-021, FR-022).
 *
 * <p>Las respuestas de la ruta son las de siempre ({@code bot_respuesta}) con {@code campana_id}; las
 * guarda y valida {@link RespuestasDelBot}. Aquí vive lo que es de la campaña: su evento (que fija el
 * {@code evento_id} de cada respuesta de la ruta), el interruptor {@code ruta_activa} y la
 * auditoría {@code CAMPANA_RUTA_*}.
 *
 * <p><b>Apagada por defecto.</b> Mientras la ruta esté apagada, quien viene de la campaña sigue la
 * ruta del evento, exactamente como antes. Solo se enciende si tiene al menos una entrada activa:
 * una ruta encendida sin entradas dejaría a la persona sin nada que tocar.
 *
 * <p>Expuesta como interfaz con nombre para que la consola ({@code api.BotAdminController}) la use
 * sin abrir el resto de {@code campanas.aplicacion}.
 */
@Service
@NamedInterface("ruta-del-bot")
public class RutaDeCampana {

    private static final String ACTOR = "consola";

    private final CampanaRepository campanas;
    private final RespuestasDelBot respuestas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public RutaDeCampana(CampanaRepository campanas, RespuestasDelBot respuestas, AuditoriaService auditoria,
                         Clock reloj) {
        this.campanas = campanas;
        this.respuestas = respuestas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    /** El evento de la campaña: el que llevan todas las respuestas de su ruta. */
    @Transactional(readOnly = true)
    public UUID eventoDe(UUID campanaId) {
        return campana(campanaId).getEventoId();
    }

    @Transactional(readOnly = true)
    public boolean activa(UUID campanaId) {
        return campana(campanaId).isRutaActiva();
    }

    /**
     * Enciende o apaga la ruta. Idempotente: pedir el estado que ya tiene no cambia nada ni deja
     * otra fila en la auditoría.
     *
     * @throws OperacionNoPermitidaException (409) al encender una ruta sin ninguna entrada activa, o
     *                                       si la campaña está archivada
     */
    @Transactional
    public boolean cambiar(UUID campanaId, boolean activa) {
        Campana campana = campana(campanaId);
        if (campana.isRutaActiva() == activa) {
            return activa;
        }
        if (activa && respuestas.entradasDeCampana(campanaId).isEmpty()) {
            throw new OperacionNoPermitidaException("La ruta no tiene ninguna respuesta de entrada activa. "
                    + "Activa al menos una (marcada «entrada») antes de encenderla.");
        }
        campana.cambiarRuta(activa, reloj.instant());
        auditoria.registrar(ACTOR, activa ? Acciones.CAMPANA_RUTA_ACTIVADA : Acciones.CAMPANA_RUTA_DESACTIVADA,
                "CAMPANA", campanaId, null, null);
        return activa;
    }

    /**
     * Copia las respuestas del evento a la ruta como borradores apagados, para no empezar de cero.
     * No enciende la ruta ni cambia nada de lo que ve la gente.
     *
     * @return cuántas se copiaron (0 si ya estaban todas)
     */
    @Transactional
    public int copiarDelEvento(UUID campanaId) {
        Campana campana = campana(campanaId);
        campana.exigirActiva();
        int copiadas = respuestas.copiarDelEvento(campanaId, campana.getEventoId()).size();
        auditoria.registrar(ACTOR, Acciones.CAMPANA_RUTA_COPIADA, "CAMPANA", campanaId, null,
                "{\"copiadas\":" + copiadas + "}");
        return copiadas;
    }

    private Campana campana(UUID campanaId) {
        if (campanaId == null) {
            throw new RecursoNoEncontradoException("Falta la campaña");
        }
        return campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
    }
}
