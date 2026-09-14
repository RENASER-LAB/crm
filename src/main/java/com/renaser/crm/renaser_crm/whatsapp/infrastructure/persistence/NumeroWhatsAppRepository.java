package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface NumeroWhatsAppRepository extends JpaRepository<NumeroWhatsAppEntity, UUID> {

    Optional<NumeroWhatsAppEntity> findByPhoneNumberId(String phoneNumberId);
}
