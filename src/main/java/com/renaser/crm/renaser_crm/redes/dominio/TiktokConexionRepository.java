package com.renaser.crm.renaser_crm.redes.dominio;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/** Las conexiones con TikTok. Como mucho una vigente (no desconectada): la regla la pone V33. */
public interface TiktokConexionRepository extends JpaRepository<TiktokConexion, UUID> {

    /** La conexión vigente: {@code ACTIVA} o {@code RECONECTAR}. */
    Optional<TiktokConexion> findByVigenteTrue();

    /**
     * La última que se conectó, aunque ya esté desconectada: de su cuenta sale la copia cuando no hay ninguna
     * vigente, porque las fotos se conservan al desconectar (specs/007, research R7).
     */
    Optional<TiktokConexion> findFirstByOrderByConectadaEnDesc();
}
