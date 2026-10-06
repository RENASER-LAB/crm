package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** El id del flyer es el de su campaña: {@code findById(campanaId)}. */
public interface FlyerRepository extends JpaRepository<Flyer, UUID> {
}
