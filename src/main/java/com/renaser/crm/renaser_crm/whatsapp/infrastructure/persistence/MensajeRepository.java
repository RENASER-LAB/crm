package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MensajeRepository extends JpaRepository<MensajeEntity, UUID> {

    boolean existsByProviderMessageId(String providerMessageId);
}
