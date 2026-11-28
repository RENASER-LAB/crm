package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones;
import com.renaser.crm.renaser_crm.shared.ports.LeccionesDe;
import com.renaser.crm.renaser_crm.shared.ports.RespuestaALeccion;

/**
 * A-03: cuando la persona responde la pregunta de una lección, su lección siguiente sale ya (su fila pasa a «ahora»). La fila que espera es la
 * primera pendiente de {@code leccion:<n>} con orden mayor que la respondida y que sea {@code LECCION}: un pedido de resumen sale por la hora del
 * evento, no por una respuesta. Sin lecciones encendidas no hay avance y no hace nada.
 */
@Service
public class LiberarLeccionSiguiente implements RespuestaALeccion {

    private static final Logger log = LoggerFactory.getLogger(LiberarLeccionSiguiente.class);

    private final ObjectProvider<AvanceDeLecciones> avance;
    private final ObjectProvider<LeccionesDe> lecciones;
    private final EnvioProgramadoRepository agenda;
    private final Clock reloj;

    public LiberarLeccionSiguiente(ObjectProvider<AvanceDeLecciones> avance, ObjectProvider<LeccionesDe> lecciones,
                                   EnvioProgramadoRepository agenda, Clock reloj) {
        this.avance = avance;
        this.lecciones = lecciones;
        this.agenda = agenda;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public int alResponder(String telefonoE164) {
        AvanceDeLecciones libro = avance.getIfAvailable();
        LeccionesDe fuente = lecciones.getIfAvailable();
        if (libro == null || fuente == null) {
            return 0;
        }
        Instant ahora = reloj.instant();
        int liberadas = 0;
        for (AvanceDeLecciones.Respondida r : libro.responder(telefonoE164, ahora)) {
            Optional<EnvioProgramadoEntity> siguiente = agenda
                    .findByAsistenteIdAndPlantillaStartingWithAndEstadoIn(r.asistenteId(), AgendaLecciones.PREFIJO,
                            EnumSet.of(EstadoEnvio.PENDIENTE, EstadoEnvio.DIFERIDO))
                    .stream().filter(f -> AgendaLecciones.orden(f.getPlantilla()).orElse(0) > r.orden() && esLeccion(fuente, f))
                    .min(Comparator.comparingInt(f -> AgendaLecciones.orden(f.getPlantilla()).orElse(0)));
            if (siguiente.isPresent() && siguiente.get().getSendAt().isAfter(ahora)) {
                siguiente.get().moverA(ahora);
                liberadas++;
                log.info("leccion.liberada asistenteId={} tras={} fila={}", r.asistenteId(), r.orden(), siguiente.get().getPlantilla());
            }
        }
        return liberadas;
    }

    private static boolean esLeccion(LeccionesDe fuente, EnvioProgramadoEntity fila) {
        UUID asistente = fila.getAsistenteId();
        return fuente.paso(asistente, fila.getEventoId(), AgendaLecciones.orden(fila.getPlantilla()).orElse(0))
                .map(p -> !"PEDIDO_RESUMEN".equals(p.tipo())).orElse(false);
    }
}
