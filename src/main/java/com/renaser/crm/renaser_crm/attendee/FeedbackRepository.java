package com.renaser.crm.renaser_crm.attendee;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackRepository extends JpaRepository<Feedback, UUID> {

    Optional<Feedback> findByAsistenteId(UUID asistenteId);

    List<Feedback> findByEventoId(UUID eventoId);
}
