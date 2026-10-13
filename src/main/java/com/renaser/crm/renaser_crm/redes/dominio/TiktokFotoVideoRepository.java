package com.renaser.crm.renaser_crm.redes.dominio;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Las fotos diarias de los vídeos de TikTok (research R6, R8 y R9). */
public interface TiktokFotoVideoRepository extends JpaRepository<TiktokFotoVideo, TiktokFotoVideo.Clave> {

    /** Las de un día: la última foto, para la copia de Contenido. */
    List<TiktokFotoVideo> findByOpenIdAndDia(String openId, LocalDate dia);

    /**
     * Las de un periodo, por día: la primera de cada vídeo es contra la que se miden sus vistas ganadas.
     * Unas 40 por día, así que 30 días son unas 1 200 filas.
     */
    List<TiktokFotoVideo> findByOpenIdAndDiaBetweenOrderByDiaAsc(String openId, LocalDate desde, LocalDate hasta);
}
