package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Las plantillas de la consola. Desde la spec 032 cada una es de una cuenta de WhatsApp: {@code cuenta_id} nulo es la
 * cuenta por defecto del CRM (lo de siempre) y un id es la cuenta de otro número del bot. Los métodos «por defecto»
 * son los que ya existían y siguen viendo solo las de la cuenta por defecto.
 */
public interface PlantillaWhatsAppRepository extends JpaRepository<PlantillaWhatsApp, UUID> {

    /** De la cuenta de WhatsApp por defecto del CRM. */
    Optional<PlantillaWhatsApp> findByCuentaIdIsNullAndNombreAndIdioma(String nombre, String idioma);

    Optional<PlantillaWhatsApp> findByCuentaIdAndNombreAndIdioma(UUID cuentaId, String nombre, String idioma);

    /** En todas las cuentas. */
    List<PlantillaWhatsApp> findAllByNombreAndIdioma(String nombre, String idioma);

    Optional<PlantillaWhatsApp> findFirstByMetaId(String metaId);

    boolean existsByNombre(String nombre);

    /** En cualquier cuenta: mientras alguna espera a Meta, el seguimiento pregunta. */
    boolean existsByEstado(EstadoRevision estado);

    boolean existsByCuentaIdIsNullAndEstado(EstadoRevision estado);

    boolean existsByCuentaIdAndEstado(UUID cuentaId, EstadoRevision estado);

    long countByCuentaIdIsNull();

    long countByCuentaId(UUID cuentaId);

    List<PlantillaWhatsApp> findAllByCuentaIdIsNullOrderByActualizadoEnDesc();

    List<PlantillaWhatsApp> findAllByCuentaIdOrderByActualizadoEnDesc(UUID cuentaId);

    /** Las cuentas de otros números que tienen alguna plantilla esperando a Meta. */
    @org.springframework.data.jpa.repository.Query(
            "select distinct p.cuentaId from PlantillaWhatsApp p where p.cuentaId is not null and p.estado = :estado")
    List<UUID> cuentasConEstado(@org.springframework.data.repository.query.Param("estado") EstadoRevision estado);
}
