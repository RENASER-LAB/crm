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
 * La foto diaria de la cuenta de TikTok (specs/007, data-model §3, research R6; tabla
 * {@code redes_tiktok_foto_cuenta}): las cifras de ese día, por día de Lima. TikTok solo da las de ahora,
 * así que la evolución sale de aquí.
 *
 * <p>Una por cuenta y día: guardarla otra vez el mismo día la sustituye (FR-007). Una cifra que TikTok no
 * dio se guarda nula, nunca 0 (FR-015). Va por {@code open_id}, sin FK a la conexión, para sobrevivir a
 * desconectar y a cambiar de cuenta.
 */
@Entity
@Table(name = "redes_tiktok_foto_cuenta")
@IdClass(TiktokFotoCuenta.Clave.class)
public class TiktokFotoCuenta {

    @Id
    @Column(name = "open_id")
    private String openId;

    /** Día de Lima ({@code America/Lima}). */
    @Id
    private LocalDate dia;

    private Long seguidores;

    private Long seguidos;

    @Column(name = "me_gusta")
    private Long meGusta;

    private Long videos;

    /** {@code username} de ese día, para enseñar la copia sin conexión. */
    private String usuario;

    /** {@code display_name} de ese día. */
    private String nombre;

    @Column(name = "tomada_en", nullable = false)
    private Instant tomadaEn;

    protected TiktokFotoCuenta() {
    }

    public TiktokFotoCuenta(String openId, LocalDate dia, Long seguidores, Long seguidos, Long meGusta, Long videos,
                            String usuario, String nombre, Instant tomadaEn) {
        this.openId = openId;
        this.dia = dia;
        this.seguidores = seguidores;
        this.seguidos = seguidos;
        this.meGusta = meGusta;
        this.videos = videos;
        this.usuario = usuario;
        this.nombre = nombre;
        this.tomadaEn = tomadaEn;
    }

    public String getOpenId() {
        return openId;
    }

    public LocalDate getDia() {
        return dia;
    }

    public Long getSeguidores() {
        return seguidores;
    }

    public Long getSeguidos() {
        return seguidos;
    }

    public Long getMeGusta() {
        return meGusta;
    }

    public Long getVideos() {
        return videos;
    }

    public String getUsuario() {
        return usuario;
    }

    public String getNombre() {
        return nombre;
    }

    public Instant getTomadaEn() {
        return tomadaEn;
    }

    /** La clave: la cuenta y el día. */
    public static class Clave implements Serializable {

        private String openId;
        private LocalDate dia;

        protected Clave() {
        }

        public Clave(String openId, LocalDate dia) {
            this.openId = openId;
            this.dia = dia;
        }

        @Override
        public boolean equals(Object otro) {
            return otro instanceof Clave c && Objects.equals(openId, c.openId) && Objects.equals(dia, c.dia);
        }

        @Override
        public int hashCode() {
            return Objects.hash(openId, dia);
        }
    }
}
