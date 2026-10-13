package com.renaser.crm.renaser_crm.redes.dominio;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * La última respuesta buena de Meta para una clave de caché (specs/006, research R3; tabla
 * {@code redes_copia}). Cada respuesta buena la pisa: es un respaldo, no un historial. Se enseña solo si
 * Meta falla (FR-013). Nunca guarda la clave de Meta: guarda lo mismo que devuelve la API.
 */
@Entity
@Table(name = "redes_copia")
public class CopiaRedes {

    /** {@code cuentas} o {@code resumen:<igId>:<días>}. */
    @Id
    private String clave;

    /** El JSON de la respuesta, tal como lo devuelve la API. */
    @Column(nullable = false)
    private String datos;

    @Column(name = "generado_en", nullable = false)
    private Instant generadoEn;

    protected CopiaRedes() {
    }

    public CopiaRedes(String clave, String datos, Instant generadoEn) {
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
