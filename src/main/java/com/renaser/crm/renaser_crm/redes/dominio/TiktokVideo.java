package com.renaser.crm.renaser_crm.redes.dominio;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/**
 * Lo que se sabe de un vídeo de TikTok que alguna vez salió en la lectura (specs/007, data-model §2; tabla
 * {@code redes_tiktok_video}). Una fila por cuenta y vídeo; cada lectura la pone al día.
 *
 * <p>La portada no se guarda: su URL caduca a las 6 horas [F11] y solo viaja en la lectura en vivo.
 */
@Entity
@Table(name = "redes_tiktok_video")
@IdClass(TiktokVideo.Clave.class)
public class TiktokVideo {

    @Id
    @Column(name = "open_id")
    private String openId;

    @Id
    @Column(name = "video_id")
    private String videoId;

    @Column(name = "publicado_en")
    private Instant publicadoEn;

    /** {@code title} o, si falta, {@code video_description}. Texto plano: la consola nunca lo pinta como HTML. */
    private String titulo;

    @Column(name = "duracion_s")
    private Integer duracionS;

    /** {@code share_url}. */
    private String enlace;

    @Column(name = "visto_en", nullable = false)
    private Instant vistoEn;

    protected TiktokVideo() {
    }

    public TiktokVideo(String openId, String videoId, Instant publicadoEn, String titulo, Integer duracionS,
                       String enlace, Instant vistoEn) {
        this.openId = openId;
        this.videoId = videoId;
        actualizar(publicadoEn, titulo, duracionS, enlace, vistoEn);
    }

    /** Lo que trajo la última lectura. */
    public void actualizar(Instant publicadoEn, String titulo, Integer duracionS, String enlace, Instant vistoEn) {
        this.publicadoEn = publicadoEn;
        this.titulo = titulo;
        this.duracionS = duracionS;
        this.enlace = enlace;
        this.vistoEn = vistoEn;
    }

    public String getOpenId() {
        return openId;
    }

    public String getVideoId() {
        return videoId;
    }

    public Instant getPublicadoEn() {
        return publicadoEn;
    }

    public String getTitulo() {
        return titulo;
    }

    public Integer getDuracionS() {
        return duracionS;
    }

    public String getEnlace() {
        return enlace;
    }

    public Instant getVistoEn() {
        return vistoEn;
    }

    /** La clave: la cuenta y el vídeo. */
    public static class Clave implements Serializable {

        private String openId;
        private String videoId;

        protected Clave() {
        }

        public Clave(String openId, String videoId) {
            this.openId = openId;
            this.videoId = videoId;
        }

        @Override
        public boolean equals(Object otro) {
            return otro instanceof Clave c && Objects.equals(openId, c.openId) && Objects.equals(videoId, c.videoId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(openId, videoId);
        }
    }
}
