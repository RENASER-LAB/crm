package com.renaser.crm.renaser_crm.redes.dominio;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/** Los vídeos de TikTok que alguna vez salieron en la lectura, por cuenta. */
public interface TiktokVideoRepository extends JpaRepository<TiktokVideo, TiktokVideo.Clave> {

    /** Los de una cuenta con estos ids: los de la última foto, para enseñarlos como copia (research R7). */
    List<TiktokVideo> findByOpenIdAndVideoIdIn(String openId, Collection<String> videoIds);
}
