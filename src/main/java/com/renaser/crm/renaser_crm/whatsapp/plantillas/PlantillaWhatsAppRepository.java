package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PlantillaWhatsAppRepository extends JpaRepository<PlantillaWhatsApp, UUID> {

    Optional<PlantillaWhatsApp> findByNombreAndIdioma(String nombre, String idioma);

    Optional<PlantillaWhatsApp> findFirstByMetaId(String metaId);

    boolean existsByNombre(String nombre);

    boolean existsByEstado(EstadoRevision estado);

    List<PlantillaWhatsApp> findAllByOrderByActualizadoEnDesc();
}
