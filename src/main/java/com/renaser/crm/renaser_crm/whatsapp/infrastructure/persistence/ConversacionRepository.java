package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversacionRepository extends JpaRepository<ConversacionEntity, UUID> {

    Optional<ConversacionEntity> findByTelefonoNormalizado(String telefonoNormalizado);
}
