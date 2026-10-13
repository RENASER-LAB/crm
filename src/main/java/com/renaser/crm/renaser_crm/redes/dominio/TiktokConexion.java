package com.renaser.crm.renaser_crm.redes.dominio;

import java.time.Instant;
import java.util.UUID;

import com.renaser.crm.renaser_crm.shared.EntidadBase;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/**
 * La conexión con una cuenta de TikTok (specs/007, data-model §1; tabla {@code redes_tiktok_conexion}).
 * Como mucho una no desconectada: la «vigente».
 *
 * <p>Los permisos de la cuenta llegan aquí <b>ya cifrados</b> ({@code v1:<base64>}, research R4): esta
 * clase no sabe descifrarlos y no los enseña. No se mapean a ningún DTO y {@link #toString()} no los
 * incluye (SC-004).
 *
 * <p>Las transiciones (data-model §1):
 * <pre>
 * (ninguna) --conectar--> ACTIVA
 * ACTIVA --renovación rechazada / caducada / indescifrable--> RECONECTAR
 * RECONECTAR --conectar de nuevo (misma cuenta)--> ACTIVA (misma fila, permisos nuevos)
 * ACTIVA | RECONECTAR --desconectar--> DESCONECTADA (permisos a nulo)
 * </pre>
 * Quién decide cada una es {@code ConexionesTiktok}; aquí solo se aplica y se mantiene coherente
 * {@code vigente} con {@code estado}, como pide el CHECK de V33.
 */
@Entity
@Table(name = "redes_tiktok_conexion")
public class TiktokConexion extends EntidadBase {

    public enum Estado { ACTIVA, RECONECTAR, DESCONECTADA }

    @Column(name = "open_id", nullable = false)
    private String openId;

    /** {@code username}, sin @. */
    private String usuario;

    /** {@code display_name}. */
    private String nombre;

    /** Los concedidos, separados por comas, tal como los da el canje. */
    @Column(nullable = false)
    private String permisos;

    @Column(name = "acceso_cifrado")
    private String accesoCifrado;

    @Column(name = "acceso_vence_en")
    private Instant accesoVenceEn;

    @Column(name = "renovacion_cifrada")
    private String renovacionCifrada;

    @Column(name = "renovacion_vence_en")
    private Instant renovacionVenceEn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    /** Por qué hay que reconectar, en palabras para la persona. Nunca un permiso. */
    private String motivo;

    /** {@code true} mientras no está desconectada; nulo cuando lo está (la regla «una sola», V33). */
    private Boolean vigente;

    @Column(name = "conectada_por", nullable = false)
    private String conectadaPor;

    @Column(name = "conectada_en", nullable = false)
    private Instant conectadaEn;

    @Column(name = "renovada_en")
    private Instant renovadaEn;

    @Column(name = "desconectada_por")
    private String desconectadaPor;

    @Column(name = "desconectada_en")
    private Instant desconectadaEn;

    protected TiktokConexion() {
    }

    /**
     * Una conexión nueva, ya {@code ACTIVA}.
     *
     * @param permisos     los concedidos, separados por comas
     * @param conectadaPor {@code consola:<staffUsuario>}
     */
    public TiktokConexion(UUID id, String openId, String permisos, PermisosCifrados cifrados, String conectadaPor,
                          Instant ahora) {
        super(id);
        this.openId = openId;
        this.conectadaPor = conectadaPor;
        activar(permisos, cifrados, conectadaPor, ahora);
    }

    /**
     * Los dos permisos de la cuenta, cifrados, con su caducidad. Un {@code record} para no pasar cuatro
     * parámetros sueltos; su {@link #toString()} tampoco los enseña.
     */
    public record PermisosCifrados(String acceso, Instant accesoVenceEn, String renovacion, Instant renovacionVenceEn) {

        @Override
        public String toString() {
            return "PermisosCifrados[acceso=***, accesoVenceEn=" + accesoVenceEn + ", renovacion=***, renovacionVenceEn="
                    + renovacionVenceEn + "]";
        }
    }

    // ------------------------------------------------------------------ transiciones

    /** Volver a conectar la misma cuenta: la misma fila, otra vez {@code ACTIVA}, con permisos nuevos. */
    public void reconectar(String permisos, PermisosCifrados cifrados, String conectadaPor, Instant ahora) {
        activar(permisos, cifrados, conectadaPor, ahora);
    }

    /** Una renovación buena: guarda siempre el permiso de renovación que llegó, porque TikTok puede rotarlo. */
    public void renovar(PermisosCifrados cifrados, Instant ahora) {
        ponerPermisos(cifrados);
        this.renovadaEn = ahora;
    }

    /** La renovación se rechazó, caducó o no se pudo descifrar: hay que reconectar. */
    public void pedirReconectar(String motivo) {
        if (estado == Estado.DESCONECTADA) throw new IllegalStateException("Una conexión desconectada no se reconecta.");
        this.estado = Estado.RECONECTAR;
        this.motivo = motivo;
        this.vigente = true;
    }

    /** Desconectar: los permisos se borran (FR-006). Idempotente. */
    public void desconectar(String por, Instant ahora) {
        if (estado == Estado.DESCONECTADA) return;
        this.estado = Estado.DESCONECTADA;
        this.accesoCifrado = null;
        this.renovacionCifrada = null;
        this.motivo = null;
        this.vigente = null;
        this.desconectadaPor = por;
        this.desconectadaEn = ahora;
    }

    /** El nombre de la cuenta, tal como lo dio el perfil. */
    public void ponerCuenta(String usuario, String nombre) {
        this.usuario = usuario;
        this.nombre = nombre;
    }

    private void activar(String permisos, PermisosCifrados cifrados, String conectadaPor, Instant ahora) {
        this.permisos = permisos;
        ponerPermisos(cifrados);
        this.estado = Estado.ACTIVA;
        this.motivo = null;
        this.vigente = true;
        this.conectadaPor = conectadaPor;
        this.conectadaEn = ahora;
        this.desconectadaPor = null;
        this.desconectadaEn = null;
    }

    private void ponerPermisos(PermisosCifrados cifrados) {
        this.accesoCifrado = cifrados.acceso();
        this.accesoVenceEn = cifrados.accesoVenceEn();
        this.renovacionCifrada = cifrados.renovacion();
        this.renovacionVenceEn = cifrados.renovacionVenceEn();
    }

    // ------------------------------------------------------------------ lectura

    public String getOpenId() {
        return openId;
    }

    public String getUsuario() {
        return usuario;
    }

    public String getNombre() {
        return nombre;
    }

    public String getPermisos() {
        return permisos;
    }

    /** Cifrado. Solo para {@code ConexionesTiktok}, que lo descifra en memoria. */
    public String getAccesoCifrado() {
        return accesoCifrado;
    }

    public Instant getAccesoVenceEn() {
        return accesoVenceEn;
    }

    /** Cifrado. Solo para {@code ConexionesTiktok}, que lo descifra en memoria. */
    public String getRenovacionCifrada() {
        return renovacionCifrada;
    }

    public Instant getRenovacionVenceEn() {
        return renovacionVenceEn;
    }

    public Estado getEstado() {
        return estado;
    }

    public String getMotivo() {
        return motivo;
    }

    public String getConectadaPor() {
        return conectadaPor;
    }

    public Instant getConectadaEn() {
        return conectadaEn;
    }

    public Instant getRenovadaEn() {
        return renovadaEn;
    }

    public String getDesconectadaPor() {
        return desconectadaPor;
    }

    public Instant getDesconectadaEn() {
        return desconectadaEn;
    }

    /** Sin los permisos cifrados (SC-004). */
    @Override
    public String toString() {
        return "TiktokConexion[id=" + getId() + ", usuario=" + usuario + ", estado=" + estado + ", permisos=" + permisos
                + ", accesoVenceEn=" + accesoVenceEn + ", renovacionVenceEn=" + renovacionVenceEn + ", conectadaPor="
                + conectadaPor + "]";
    }
}
