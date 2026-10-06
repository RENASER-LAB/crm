package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Una versión del texto del flyer (specs/003, data-model.md). <b>Solo cambia de una versión su
 * valoración; el contenido nunca</b>: corregir crea otra versión, que se revisa desde cero. Las
 * columnas del contenido van con {@code updatable = false}, así que Hibernate no las escribe en
 * ningún UPDATE aunque alguien añadiera un setter.
 *
 * <p>El contenido es el JSON de FR-002, sin fechas, horas ni sedes: esas las calcula el servidor
 * desde la campaña en cada lectura. Lo valida {@code ContenidoFlyer} antes de llegar aquí.
 */
@Entity
@Table(name = "flyer_version")
public class VersionFlyer extends EntidadBase {

    /** Los tres ángulos de UHGO: el espejo, lo que recupera y el caso. */
    public enum Angulo { ESPEJO, RECUPERA, CASO }

    /** Quién escribió el texto (FR-012). */
    public enum Origen { IA, PERSONA }

    public enum Veredicto { SIRVE, NO_SIRVE }

    public static final int MOTIVO_VALORACION_MAX = 300;

    @Column(name = "campana_id", nullable = false, updatable = false)
    private UUID campanaId;

    @Column(nullable = false, updatable = false)
    private int numero;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Angulo angulo;

    @Column(nullable = false, updatable = false)
    private String contenido;

    @Column(name = "foto_ideal", updatable = false)
    private String fotoIdeal;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Origen origen;

    @Column(name = "version_base_id", updatable = false)
    private UUID versionBaseId;

    @Column(name = "sin_caso", nullable = false, updatable = false)
    private boolean sinCaso;

    @Column(name = "titular_sobra", updatable = false)
    private Integer titularSobra;

    @Column(name = "id_peticion", nullable = false, updatable = false)
    private UUID idPeticion;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    // ---- lo único que cambia: la valoración (FR-014)

    @Enumerated(EnumType.STRING)
    private Veredicto veredicto;

    @Column(name = "motivo_valoracion")
    private String motivoValoracion;

    @Column(name = "valorado_en")
    private Instant valoradoEn;

    protected VersionFlyer() {
    }

    private VersionFlyer(UUID id, UUID campanaId, int numero, Angulo angulo, String contenido, String fotoIdeal,
                         Origen origen, UUID versionBaseId, boolean sinCaso, Integer titularSobra,
                         UUID idPeticion, Instant creadoEn) {
        super(id);
        if (numero < 1) {
            throw new IllegalArgumentException("El número de versión empieza en 1");
        }
        if (contenido == null || contenido.isBlank()) {
            throw new IllegalArgumentException("La versión necesita su contenido");
        }
        if (titularSobra != null && titularSobra < 0) {
            throw new IllegalArgumentException("titularSobra no puede ser negativo");
        }
        this.campanaId = Objects.requireNonNull(campanaId, "campanaId");
        this.numero = numero;
        this.angulo = Objects.requireNonNull(angulo, "angulo");
        this.contenido = contenido;
        this.fotoIdeal = fotoIdeal;
        this.origen = origen;
        this.versionBaseId = versionBaseId;
        this.sinCaso = sinCaso;
        this.titularSobra = titularSobra;
        this.idPeticion = Objects.requireNonNull(idPeticion, "idPeticion");
        this.creadoEn = Objects.requireNonNull(creadoEn, "creadoEn");
    }

    /** Escrita por el redactor: trae su dirección de foto y, si hizo falta, el aviso de caso o de titular largo. */
    public static VersionFlyer deIa(UUID id, UUID campanaId, int numero, Angulo angulo, String contenido,
                                    String fotoIdeal, boolean sinCaso, Integer titularSobra,
                                    UUID idPeticion, Instant ahora) {
        return new VersionFlyer(id, campanaId, numero, angulo, contenido, fotoIdeal, Origen.IA, null,
                sinCaso, titularSobra, idPeticion, ahora);
    }

    /** Escrita o corregida a mano (FR-012). {@code versionBase}: la que se corrigió, o {@code null} si se escribió de cero. */
    public static VersionFlyer aMano(UUID id, UUID campanaId, int numero, Angulo angulo, String contenido,
                                     UUID versionBase, UUID idPeticion, Instant ahora) {
        return aMano(id, campanaId, numero, angulo, contenido, null, null, versionBase, idPeticion, ahora);
    }

    /**
     * Con su dirección de foto y, si el titular pasa del techo, cuántas palabras sobran: a mano no
     * se acorta, pero se avisa igual que con la IA (FR-008, T040).
     */
    public static VersionFlyer aMano(UUID id, UUID campanaId, int numero, Angulo angulo, String contenido,
                                     String fotoIdeal, Integer titularSobra, UUID versionBase, UUID idPeticion,
                                     Instant ahora) {
        return new VersionFlyer(id, campanaId, numero, angulo, contenido, fotoIdeal, Origen.PERSONA, versionBase,
                false, titularSobra, idPeticion, ahora);
    }

    /** «Sirve» o «no sirve», con un motivo opcional. Se puede cambiar de opinión: manda la última. */
    public void valorar(Veredicto veredicto, String motivo, Instant ahora) {
        String limpio = motivo == null ? "" : motivo.strip();
        if (limpio.length() > MOTIVO_VALORACION_MAX) {
            throw new IllegalArgumentException("El motivo admite hasta " + MOTIVO_VALORACION_MAX + " caracteres");
        }
        this.veredicto = Objects.requireNonNull(veredicto, "veredicto");
        this.motivoValoracion = limpio.isEmpty() ? null : limpio;
        this.valoradoEn = Objects.requireNonNull(ahora, "ahora");
    }

    public UUID getCampanaId() { return campanaId; }
    public int getNumero() { return numero; }
    public Angulo getAngulo() { return angulo; }
    public String getContenido() { return contenido; }
    public String getFotoIdeal() { return fotoIdeal; }
    public Origen getOrigen() { return origen; }
    public UUID getVersionBaseId() { return versionBaseId; }
    public boolean isSinCaso() { return sinCaso; }
    public Integer getTitularSobra() { return titularSobra; }
    public UUID getIdPeticion() { return idPeticion; }
    public Instant getCreadoEn() { return creadoEn; }
    public Veredicto getVeredicto() { return veredicto; }
    public String getMotivoValoracion() { return motivoValoracion; }
    public Instant getValoradoEn() { return valoradoEn; }
}
