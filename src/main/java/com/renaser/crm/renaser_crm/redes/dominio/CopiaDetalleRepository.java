package com.renaser.crm.renaser_crm.redes.dominio;

import org.springframework.data.jpa.repository.JpaRepository;

/** Las copias guardadas de las fichas, las páginas y sus resúmenes (specs/008), por su clave de caché. */
public interface CopiaDetalleRepository extends JpaRepository<CopiaDetalle, String> {
}
