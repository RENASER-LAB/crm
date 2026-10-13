package com.renaser.crm.renaser_crm.redes.dominio;

import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * La foto diaria de un vídeo de la lectura (specs/007, data-model §4, research R6; tabla
 * {@code redes_tiktok_foto_video}): sus contadores ese día, para sacar las vistas ganadas en un periodo
 * (R8). Una por cuenta, vídeo y día; guardarla otra vez el mismo día la sustituye. Un contador que TikTok
 * no dio se guarda nulo, nunca 0.
 */
@Entity
@Table(name = "redes_tiktok_foto_video")
@IdClass(TiktokFotoVideo.Clave.class)
public class TiktokFotoVideo {

    @Id
    @Column(name = "open_id")
    private String openId;

    @Id
    @Column(name = "video_id")
    private String videoId;

    /** Día de Lima ({@code America/Lima}). */
    @Id
    private LocalDate dia;

    private Long vistas;

    @Column(name = "me_gusta")
    private Long meGusta;

    private Long comentarios;

    private Long compartidos;

    @Column(name = "tomada_en", nullable = false)
    private Instant tomadaEn;

    protected TiktokFotoVideo() {
    }

    public TiktokFotoVideo(String openId, String videoId, LocalDate dia, Long vistas, Long meGusta, Long comentarios,
                           Long compartidos, Instant tomadaEn) {
        this.openId = openId;
        this.videoId = videoId;
        this.dia = dia;
        this.vistas = vistas;
        this.meGusta = meGusta;
        this.comentarios = comentarios;
        this.compartidos = compartidos;
        this.tomadaEn = tomadaEn;
    }

    public String getOpenId() {
        return openId;
    }

    public String getVideoId() {
        return videoId;
    }

    public LocalDate getDia() {
        return dia;
    }

    public Long getVistas() {
        return vistas;
    }

    public Long getMeGusta() {
        return meGusta;
    }

    public Long getComentarios() {
        return comentarios;
    }

    public Long getCompartidos() {
        return compartidos;
    }

    public Instant getTomadaEn() {
        return tomadaEn;
    }

    /** La clave: la cuenta, el vídeo y el día. */
    public static class Clave implements Serializable {

        private String openId;
        private String videoId;
        private LocalDate dia;

        protected Clave() {
        }

        public Clave(String openId, String videoId, LocalDate dia) {
            this.openId = openId;
            this.videoId = videoId;
            this.dia = dia;
        }

        @Override
        public boolean equals(Object otro) {
            return otro instanceof Clave c && Objects.equals(openId, c.openId) && Objects.equals(videoId, c.videoId)
                    && Objects.equals(dia, c.dia);
        }

        @Override
        public int hashCode() {
            return Objects.hash(openId, videoId, dia);
        }
    }
}
