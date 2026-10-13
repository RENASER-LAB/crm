package com.renaser.crm.renaser_crm.redes.dominio;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * La última respuesta buena de Meta para las claves de caché de la 008 (specs/008, research R4; tabla
 * {@code redes_copia_detalle}): las páginas de Facebook, sus publicaciones, las fichas de cada publicación
 * y el resumen de cada página. Tiene la misma forma que {@link CopiaRedes}: es un respaldo, no un
 * historial, y se enseña solo si Meta falla (FR-007 y FR-034). Nunca guarda la clave de Meta ni la de una
 * página: guarda lo mismo que devuelve la API.
 */
@Entity
@Table(name = "redes_copia_detalle")
public class CopiaDetalle {

    /**
     * {@code paginas}, {@code publicaciones:fb:<paginaId>}, {@code ficha:ig:<mediaId>},
     * {@code ficha:fb:<postId>} o {@code resumen:fb:<paginaId>:<días>}.
     */
    @Id
    private String clave;

    /** El JSON de la respuesta, tal como lo devuelve la API. */
    @Column(nullable = false)
    private String datos;

    @Column(name = "generado_en", nullable = false)
    private Instant generadoEn;

    protected CopiaDetalle() {
    }

    public CopiaDetalle(String clave, String datos, Instant generadoEn) {
        this.clave = clave;
        this.datos = datos;
        this.generadoEn = generadoEn;
    }

    public String getClave() {
        return clave;
    }

    public String getDatos() {
        return datos;
    }

    public Instant getGeneradoEn() {
        return generadoEn;
    }
}
