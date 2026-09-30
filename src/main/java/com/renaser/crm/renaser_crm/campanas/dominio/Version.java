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

    protected Version() {
    }

    public Version(UUID id, UUID varianteId, int numero, String claveObjeto, String sha256, int bytes,
                   String opciones, String subidoPor, Instant subidoEn) {
        super(id);
        this.varianteId = varianteId;
        this.numero = numero;
        this.claveObjeto = claveObjeto;
        this.sha256 = sha256;
        this.bytes = bytes;
        this.opciones = opciones;
        this.subidoPor = subidoPor;
        this.subidoEn = subidoEn;
    }

    public UUID getVarianteId() { return varianteId; }
    public int getNumero() { return numero; }
    public String getClaveObjeto() { return claveObjeto; }
    public String getSha256() { return sha256; }
    public int getBytes() { return bytes; }
    public String getOpciones() { return opciones; }
    public String getSubidoPor() { return subidoPor; }
    public Instant getSubidoEn() { return subidoEn; }
}
