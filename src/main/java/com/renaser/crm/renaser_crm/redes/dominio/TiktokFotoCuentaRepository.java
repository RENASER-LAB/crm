package com.renaser.crm.renaser_crm.redes.dominio;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

/** Las fotos diarias de la cuenta de TikTok (research R6 y R8). */
public interface TiktokFotoCuentaRepository extends JpaRepository<TiktokFotoCuenta, TiktokFotoCuenta.Clave> {

    /** La foto de un día. */
    Optional<TiktokFotoCuenta> findByOpenIdAndDia(String openId, LocalDate dia);

    /** Si ya hay foto de un día: la tarea programada no hace nada si la de hoy ya está. */
    boolean existsByOpenIdAndDia(String openId, LocalDate dia);

    /** La primera foto desde una fecha: contra ella se mide el cambio del periodo. */
    Optional<TiktokFotoCuenta> findFirstByOpenIdAndDiaGreaterThanEqualOrderByDiaAsc(String openId, LocalDate desde);

    /** La serie de un periodo, de la más vieja a la más nueva: solo los días con foto. */
    List<TiktokFotoCuenta> findByOpenIdAndDiaBetweenOrderByDiaAsc(String openId, LocalDate desde, LocalDate hasta);

    /** La última foto: la copia cuando TikTok falla (research R7). */
    Optional<TiktokFotoCuenta> findFirstByOpenIdOrderByDiaDesc(String openId);

    /** La primera que existe: desde cuándo hay evolución ({@code datosDesde}). */
    Optional<TiktokFotoCuenta> findFirstByOpenIdOrderByDiaAsc(String openId);
}
