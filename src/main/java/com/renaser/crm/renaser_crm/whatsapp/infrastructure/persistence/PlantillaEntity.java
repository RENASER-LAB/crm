package com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence;

import java.time.Instant;
import java.util.UUID;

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
 */
@Entity
@Table(name = "plantilla")
public class PlantillaEntity {

    @Id
    private UUID id;

    @Column(name = "nombre", nullable = false)
    private String nombre;

    @Column(name = "idioma", nullable = false)
    private String idioma = "es";

    @Column(name = "categoria", nullable = false)
    private String categoria = "UTILITY";

    @Enumerated(EnumType.STRING)
    @Column(name = "estado_aprobacion", nullable = false)
    private EstadoPlantilla estadoAprobacion = EstadoPlantilla.PENDIENTE;

    @Column(name = "motivo_rechazo")
    private String motivoRechazo;

    @Column(name = "variables", nullable = false)
    private int variables;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn = Instant.now();

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn = Instant.now();

    protected PlantillaEntity() {
    }

    public PlantillaEntity(UUID id, String nombre, String idioma, String categoria,
                           EstadoPlantilla estado, int variables) {
        this.id = id;
        this.nombre = nombre;
        this.idioma = idioma;
        this.categoria = categoria;
        this.estadoAprobacion = estado;
        this.variables = variables;
    }

    public UUID getId() {
        return id;
    }

    public String getNombre() {
        return nombre;
    }

    public String getIdioma() {
        return idioma;
    }

    public EstadoPlantilla getEstadoAprobacion() {
        return estadoAprobacion;
    }

    public int getVariables() {
        return variables;
    }

    public void actualizarEstado(EstadoPlantilla nuevo, String motivoRechazo) {
        this.estadoAprobacion = nuevo;
        this.motivoRechazo = motivoRechazo;
        this.actualizadoEn = Instant.now();
    }
}
