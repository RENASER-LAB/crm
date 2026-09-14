package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PlantillaRepository extends JpaRepository<PlantillaEntity, UUID> {

    Optional<PlantillaEntity> findByNombreAndIdioma(String nombre, String idioma);
}
