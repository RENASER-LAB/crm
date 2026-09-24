package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InteresadoRepository extends JpaRepository<Interesado, UUID> {

    /** Por la clave única: {@code eventoClave} es el evento o {@link Interesado#SIN_EVENTO}. */
    Optional<Interesado> findByTelefonoNormalizadoAndEventoClave(String telefono, UUID eventoClave);

    List<Interesado> findByTelefonoNormalizado(String telefono);

    List<Interesado> findAllByOrderByUltimoContactoDesc();

    List<Interesado> findByEventoIdOrderByUltimoContactoDesc(UUID eventoId);
}
