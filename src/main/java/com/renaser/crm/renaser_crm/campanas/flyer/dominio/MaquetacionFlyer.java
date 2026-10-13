package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.OptimisticLock;

/**
 * La maquetación de una versión en un formato (specs/005, V24, data-model.md, research R1, R4 y R5):
 * solo lo que la persona cambió respecto del diseño. <b>Es lo único de una versión que cambia</b>
 * (FR-124): la versión, su campaña y el formato no se mueven de la fila.
 *
 * <ul>
 *   <li>{@code revision} es la concurrencia optimista, con {@link Version}: cada guardado que cambia
 *   algo la sube en uno, y dos guardados a la vez no se pisan (el segundo choca).</li>
 *   <li>La descarga ({@link #marcarDescarga}) no la sube: no cambia la maquetación, solo dice qué
 *   revisión tenía el último PNG (FR-123).</li>
 *   <li>Los ajustes ya vienen validados y normalizados ({@code AjustesDeBloque}), con su huella.</li>
 * </ul>
 */
@Entity
@Table(name = "flyer_maquetacion")
public class MaquetacionFlyer extends EntidadBase {

    /** Los tres formatos del PNG (FR-024 de la 003). */
    public enum Formato { VERTICAL, CUADRADO, HISTORIA }

    public static final String SIN_AJUSTES = "{}";

    @Column(name = "campana_id", nullable = false, updatable = false)
    private UUID campanaId;

    @Column(name = "version_id", nullable = false, updatable = false)
    private UUID versionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Formato formato;

    @Column(nullable = false)
    private String bloques;

    private String fondo;

    @Column(nullable = false)
    private String huella;

    @Version
    @Column(nullable = false)
    private int revision;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    @Column(name = "actualizado_por", nullable = false)
    private String actualizadoPor;

    @OptimisticLock(excluded = true)
    @Column(name = "descargada_en")
    private Instant descargadaEn;

    @OptimisticLock(excluded = true)
    @Column(name = "descargada_revision")
    private Integer descargadaRevision;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    protected MaquetacionFlyer() {
    }

    private MaquetacionFlyer(UUID id, UUID campanaId, UUID versionId, Formato formato, String bloques, String fondo,
                             String huella, int revision, String actor, Instant ahora) {
        super(id);
        this.campanaId = Objects.requireNonNull(campanaId, "campanaId");
        this.versionId = Objects.requireNonNull(versionId, "versionId");
        this.formato = Objects.requireNonNull(formato, "formato");
        this.revision = revision;
        this.creadoEn = Objects.requireNonNull(ahora, "ahora");
        poner(bloques, fondo, huella, actor, ahora);
    }

    /**
     * La fila del primer guardado: nace con la revisión 1. La 0 queda para la fila sin ajustes que
     * crea una descarga, así que una revisión 1 o más siempre es un guardado de alguien.
     */
    public static MaquetacionFlyer guardada(UUID id, UUID campanaId, UUID versionId, Formato formato, String bloques,
                                            String fondo, String huella, String actor, Instant ahora) {
        return new MaquetacionFlyer(id, campanaId, versionId, formato, bloques, fondo, huella, 1, actor, ahora);
    }

    /** La fila que crea una descarga cuando no había ninguna: revisión 0, sin ajustes (research R5). */
    public static MaquetacionFlyer delDiseno(UUID id, UUID campanaId, UUID versionId, Formato formato,
                                             String huellaVacia, String actor, Instant ahora) {
        return new MaquetacionFlyer(id, campanaId, versionId, formato, SIN_AJUSTES, null, huellaVacia, 0, actor, ahora);
    }

    /**
     * La copia en una versión nueva que nace de un cambio de texto (FR-118, research R4): los mismos
     * ajustes, con la revisión 1 y sin las marcas de descarga, porque esa versión nunca se descargó.
     */
    public MaquetacionFlyer copiaPara(UUID id, UUID nuevaVersionId, Instant ahora) {
        return new MaquetacionFlyer(id, campanaId, nuevaVersionId, formato, bloques, fondo, huella, 1, actualizadoPor,
                ahora);
    }

    /** Un guardado con cambios. La revisión la sube JPA al escribir la fila. */
    public void guardar(String bloques, String fondo, String huella, String actor, Instant ahora) {
        poner(bloques, fondo, huella, actor, ahora);
    }

    /** El PNG de esta versión en este formato se acaba de descargar con la revisión de ahora. No sube la revisión. */
    public void marcarDescarga(Instant ahora) {
        this.descargadaEn = Objects.requireNonNull(ahora, "ahora");
        this.descargadaRevision = revision;
    }

    /** La maquetación cambió después de su última descarga (FR-123). */
    public boolean cambiadaTrasDescargar() {
        return descargadaRevision != null && revision > descargadaRevision;
    }

    private void poner(String bloques, String fondo, String huella, String actor, Instant ahora) {
        if (actor == null || actor.isBlank() || actor.length() > 60) {
            throw new IllegalArgumentException("Quien guarda la maquetación tiene de 1 a 60 caracteres");
        }
        this.bloques = Objects.requireNonNull(bloques, "bloques");
        this.fondo = fondo;
        this.huella = Objects.requireNonNull(huella, "huella");
        this.actualizadoPor = actor;
        this.actualizadoEn = Objects.requireNonNull(ahora, "ahora");
    }

    public UUID getCampanaId() { return campanaId; }
    public UUID getVersionId() { return versionId; }
    public Formato getFormato() { return formato; }
    public String getBloques() { return bloques; }
    public String getFondo() { return fondo; }
    public String getHuella() { return huella; }
    public int getRevision() { return revision; }
    public Instant getActualizadoEn() { return actualizadoEn; }
    public String getActualizadoPor() { return actualizadoPor; }
    public Instant getDescargadaEn() { return descargadaEn; }
    public Integer getDescargadaRevision() { return descargadaRevision; }
    public Instant getCreadoEn() { return creadoEn; }
}
