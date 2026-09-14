package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface VentanaServicioRepository extends JpaRepository<VentanaServicioEntity, UUID> {

    Optional<VentanaServicioEntity> findByConversacionId(UUID conversacionId);
}
