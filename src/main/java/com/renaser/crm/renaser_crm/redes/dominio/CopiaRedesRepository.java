package com.renaser.crm.renaser_crm.redes.dominio;

import org.springframework.data.jpa.repository.JpaRepository;

/** Las copias guardadas de Redes sociales, por su clave de caché. */
public interface CopiaRedesRepository extends JpaRepository<CopiaRedes, String> {
}
