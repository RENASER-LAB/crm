package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;

import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Estado de aprobación de una plantilla en Meta.
 *
 * <p>Existe para no preguntarle a Graph API en cada mensaje. Una plantilla que no está en
 * esta tabla es {@code DESCONOCIDA}, <b>nunca</b> {@code APROBADA}: en producción eso hace
 * que el gate la rechace, que es lo correcto.
 *
 * <p>La llena {@code SincronizadorPlantillas} desde Graph API. Nadie la escribe a mano: el
 * estado de una plantilla lo decide Meta, y Meta puede revocarla después de aprobarla.
 *
 * <p>La clave es el nombre, como en {@code V1}. Meta identifica una plantilla por nombre e
 * idioma, y este despliegue es de un solo idioma ({@code renaser.canal.meta.idioma-plantillas}).
 */
@Entity
@Table(name = "plantilla")
public class PlantillaEntity {

    @Id
    @Column(name = "nombre", nullable = false)
    private String nombre;

    @Column(name = "idioma")
    private String idioma;

    @Column(name = "categoria")
    private String categoria;

    @Enumerated(EnumType.STRING)
    @Column(name = "estado", nullable = false)
    private EstadoPlantilla estado = EstadoPlantilla.PENDIENTE;

    @Column(name = "variables")
    private Integer variables;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn = Instant.now();

    protected PlantillaEntity() {
    }

    public PlantillaEntity(String nombre, String idioma, String categoria, EstadoPlantilla estado,
                           Integer variables) {
        this.nombre = nombre;
        this.idioma = idioma;
        this.categoria = categoria;
        this.estado = estado;
        this.variables = variables;
    }

    public String getNombre() {
        return nombre;
    }

    public String getIdioma() {
        return idioma;
    }

    public String getCategoria() {
        return categoria;
    }

    public EstadoPlantilla getEstado() {
        return estado;
    }

    public Integer getVariables() {
        return variables;
    }

    public Instant getActualizadoEn() {
        return actualizadoEn;
    }

    /** @return true si algo cambió, para que el sincronizador sepa qué merece un log. */
    public boolean actualizar(EstadoPlantilla nuevo, String categoria, Integer variables) {
        boolean cambio = this.estado != nuevo;
        this.estado = nuevo;
        this.categoria = categoria;
        this.variables = variables;
        this.actualizadoEn = Instant.now();
        return cambio;
    }
}
