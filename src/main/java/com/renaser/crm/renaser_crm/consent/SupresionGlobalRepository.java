package com.renaser.crm.renaser_crm.consent;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupresionGlobalRepository extends JpaRepository<SupresionGlobal, UUID> {

    boolean existsByTelefonoNormalizado(String telefonoNormalizado);

    Optional<SupresionGlobal> findByTelefonoNormalizado(String telefonoNormalizado);
}
