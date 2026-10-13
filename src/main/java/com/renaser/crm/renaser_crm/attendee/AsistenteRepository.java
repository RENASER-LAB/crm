package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AsistenteRepository
        extends JpaRepository<Asistente, UUID>, JpaSpecificationExecutor<Asistente> {

    Optional<Asistente> findByTelefonoNormalizadoAndEventoId(String telefono, UUID eventoId);

    /** Para asociar una compra de Hotmart cuando el teléfono del checkout no es el del registro. */
    List<Asistente> findByEventoIdAndEmailIgnoreCase(UUID eventoId, String email);

    /** Una persona puede estar en varios eventos: la supresión y el gate miran todos. */
    List<Asistente> findByTelefonoNormalizado(String telefono);

    List<Asistente> findByEventoId(UUID eventoId);

    long countByEventoId(UUID eventoId);

    long countByEventoIdAndEstado(UUID eventoId, Estado estado);

    long countByEventoIdAndEstadoIn(UUID eventoId, List<Estado> estados);

    List<Asistente> findByEventoIdAndEstado(UUID eventoId, Estado estado);
}
