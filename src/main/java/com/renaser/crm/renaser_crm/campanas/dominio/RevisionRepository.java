package com.renaser.crm.renaser_crm.campanas.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RevisionRepository extends JpaRepository<Revision, UUID> {

    Optional<Revision> findFirstByVersionIdOrderByIniciadaEnDesc(UUID versionId);

    List<Revision> findByVersionIdIn(List<UUID> versionIds);
}
