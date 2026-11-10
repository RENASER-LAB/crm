package com.renaser.crm.renaser_crm.campanas.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Una landing concreta de una campaña («Hero negro», «Verde»), con su historial de versiones.
 *
 * <p>Dos punteros: la {@code vigente} (la última subida, la que se revisa y se ve) y la
 * {@code aprobada} (la que se descarga como HTML final). Subir una versión nueva no toca la
 * aprobada: el HTML que ya está desplegado sigue siendo el que se puede volver a descargar.
 */
@Entity
@Table(name = "campana_variante")
public class Variante extends EntidadBase {

    public enum Estado { ACTIVA, ARCHIVADA }

    @Column(name = "campana_id", nullable = false)
    private UUID campanaId;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false, updatable = false)
    private String codigo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "version_vigente")
    private Integer versionVigente;

    @Column(name = "version_aprobada")
    private Integer versionAprobada;

    /** JSON: {@code [{etiqueta, diaEventoId, confirmado, confianza}]}. Lo lee {@code MapeoJson}. */
    @Column(nullable = false)
    private String mapeo;

    /** Copia del mapeo al aprobar: lo que usa el HTML final de la versión aprobada. */
    @Column(name = "mapeo_aprobado")
    private String mapeoAprobado;

    @Column(name = "saludo_wa")
    private String saludoWa;

    @Column(name = "duplicada_de")
    private UUID duplicadaDe;

    /** «Ruta URL» (V43): la landing también se abre en {@code https://<subdominio de landings>/<ruta>}. */
    @Column(name = "ruta_url")
    private String rutaUrl;

    /** El dominio donde se abre su ruta; {@code null} = el principal ({@code DominioLandings}). */
    @Column(name = "dominio_url")
    private String dominioUrl;

    /** La cuenta de Meta desde la que se anuncia esta variante (V59, spec 029); {@code null} = el enlace general. */
    @Column(name = "red_cuenta_id")
    private UUID redCuentaId;

    @Column(name = "creado_por", nullable = false)
    private String creadoPor;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected Variante() {
    }

    public Variante(UUID id, UUID campanaId, String nombre, String codigo, String saludoWa, UUID duplicadaDe,
                    String actor, Instant ahora) {
        super(id);
        this.campanaId = campanaId;
        this.nombre = nombre;
        this.codigo = codigo;
        this.estado = Estado.ACTIVA;
        this.mapeo = "[]";
        this.saludoWa = saludoWa;
        this.duplicadaDe = duplicadaDe;
        this.creadoPor = actor;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    public void editar(String nombre, String saludoWa, Instant ahora) {
        exigirActiva();
        this.nombre = nombre;
        this.saludoWa = saludoWa;
        this.actualizadoEn = ahora;
    }

    public void nuevaVigente(int numero, Instant ahora) {
        exigirActiva();
        this.versionVigente = numero;
        this.actualizadoEn = ahora;
    }

    public void fijarMapeo(String json, Instant ahora) {
        exigirActiva();
        this.mapeo = json;
        this.actualizadoEn = ahora;
    }

    /** Las comprobaciones (revisión, hallazgos, mapeo) son de {@code Aprobacion}; aquí solo el puntero. */
    public void aprobar(int numero, Instant ahora) {
        exigirActiva();
        this.versionAprobada = numero;
        this.mapeoAprobado = this.mapeo;
        this.actualizadoEn = ahora;
    }

    /**
     * {@code null} la quita. La normaliza y la valida {@code DominioLandings}, que también elige el dominio; que no se
     * repita en el mismo dominio, la base.
     */
    public void fijarRutaUrl(String ruta, String dominio, Instant ahora) {
        exigirActiva();
        this.rutaUrl = ruta;
        this.dominioUrl = ruta == null ? null : dominio;
        this.actualizadoEn = ahora;
    }

    /** Suelta su ruta: una landing archivada no se sirve y otra puede usarla. */
    public void archivar(Instant ahora) {
        this.estado = Estado.ARCHIVADA;
        this.rutaUrl = null;
        this.dominioUrl = null;
        this.actualizadoEn = ahora;
    }

    public boolean archivada() {
        return estado == Estado.ARCHIVADA;
    }

    public void exigirActiva() {
        if (archivada()) {
            throw new OperacionNoPermitidaException("La variante está archivada");
        }
    }

    public UUID getCampanaId() { return campanaId; }
    public UUID getRedCuentaId() { return redCuentaId; }

    public void anunciarDesde(UUID redCuentaId) {
        this.redCuentaId = redCuentaId;
    }

    public String getNombre() { return nombre; }
    public String getCodigo() { return codigo; }
    public Estado getEstado() { return estado; }
    public Integer getVersionVigente() { return versionVigente; }
    public Integer getVersionAprobada() { return versionAprobada; }
    public String getMapeo() { return mapeo; }

    /** El mapeo con el que se aprobó la versión aprobada; {@code null} si nunca se aprobó. */
    public String getMapeoAprobado() { return mapeoAprobado; }
    public String getSaludoWa() { return saludoWa; }
    public UUID getDuplicadaDe() { return duplicadaDe; }
    public String getRutaUrl() { return rutaUrl; }
    public String getDominioUrl() { return dominioUrl; }
    public String getCreadoPor() { return creadoPor; }
    public Instant getCreadoEn() { return creadoEn; }
    public Instant getActualizadoEn() { return actualizadoEn; }
}
