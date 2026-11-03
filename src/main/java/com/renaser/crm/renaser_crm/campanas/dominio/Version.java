package com.renaser.crm.renaser_crm.campanas.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Una subida de HTML a una variante. Inmutable: corregir es subir otra. */
@Entity
@Immutable
@Table(name = "campana_version")
public class Version extends EntidadBase {

    @Column(name = "variante_id", nullable = false)
    private UUID varianteId;

    @Column(nullable = false)
    private int numero;

    @Column(name = "clave_objeto", nullable = false)
    private String claveObjeto;

    @Column(nullable = false)
    private String sha256;

    @Column(nullable = false)
    private int bytes;

    /** JSON: etiquetas del {@code <select id="session">}, en el orden del HTML. */
    @Column(nullable = false)
    private String opciones;

    @Column(name = "subido_por", nullable = false)
    private String subidoPor;

    @Column(name = "subido_en", nullable = false)
    private Instant subidoEn;

    /**
     * {@code null}: un HTML suelto. Si no, un sitio de varias páginas hecho con el generador (V35, specs/010):
     * JSON con {@code prefijo}, {@code paginas}, {@code archivos} y {@code bytesZip}. Ver {@code Sitios}.
     */
    @Column
    private String sitio;

    /**
     * Lo que se detectó en el HTML subido para medirlo (specs/025, V51): Pixel, eventos estándar, secciones y
     * enlaces. JSON que lee {@code Deteccion}. {@code null} en un sitio y en las subidas de antes de V51.
     */
    @Column
    private String deteccion;

    /**
     * Solo en un sitio del generador (specs/025, V51): la medición que informó al publicar (Pixel, modo, prefijo y
     * etapas). JSON que lee {@code MedicionDelGenerador}. {@code null} si se publicó antes de esta spec.
     */
    @Column
    private String medicion;

    protected Version() {
    }

    public Version(UUID id, UUID varianteId, int numero, String claveObjeto, String sha256, int bytes,
                   String opciones, String subidoPor, Instant subidoEn) {
        this(id, varianteId, numero, claveObjeto, sha256, bytes, opciones, subidoPor, subidoEn, null);
    }

    public Version(UUID id, UUID varianteId, int numero, String claveObjeto, String sha256, int bytes,
                   String opciones, String subidoPor, Instant subidoEn, String sitio) {
        this(id, varianteId, numero, claveObjeto, sha256, bytes, opciones, subidoPor, subidoEn, sitio, null, null);
    }

    public Version(UUID id, UUID varianteId, int numero, String claveObjeto, String sha256, int bytes,
                   String opciones, String subidoPor, Instant subidoEn, String sitio, String deteccion,
                   String medicion) {
        super(id);
        this.varianteId = varianteId;
        this.numero = numero;
        this.claveObjeto = claveObjeto;
        this.sha256 = sha256;
        this.bytes = bytes;
        this.opciones = opciones;
        this.subidoPor = subidoPor;
        this.subidoEn = subidoEn;
        this.sitio = sitio;
        this.deteccion = deteccion;
        this.medicion = medicion;
    }

    public UUID getVarianteId() { return varianteId; }
    public int getNumero() { return numero; }
    public String getClaveObjeto() { return claveObjeto; }
    public String getSha256() { return sha256; }
    public int getBytes() { return bytes; }
    public String getOpciones() { return opciones; }
    public String getSubidoPor() { return subidoPor; }
    public Instant getSubidoEn() { return subidoEn; }
    public String getSitio() { return sitio; }
    public String getDeteccion() { return deteccion; }
    public String getMedicion() { return medicion; }
    /** Un sitio de varias páginas (generador de landings) y no un HTML suelto. */
    public boolean esSitio() { return sitio != null; }
}
