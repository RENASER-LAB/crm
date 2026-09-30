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
 * Un esfuerzo de captación dentro de un evento, opcionalmente atado a uno de sus días (RENASER
 * WEEK: un evento, cuatro campañas, una por día). Sus landings son las {@link Variante}s.
 *
 * <p>Tiene código propio para su enlace de WhatsApp general, en el mismo espacio que los de las
 * variantes: {@code (c:<codigo>)} identifica una sola cosa.
 */
@Entity
@Table(name = "campana")
public class Campana extends EntidadBase {

    public enum Estado { ACTIVA, ARCHIVADA }

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Column(name = "dia_evento_id")
    private UUID diaEventoId;

    @Column(nullable = false)
    private String nombre;

    @Column(nullable = false, updatable = false)
    private String codigo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "ruta_activa", nullable = false)
    private boolean rutaActiva;

    @Column(name = "saludo_wa")
    private String saludoWa;

    @Column(name = "creado_por", nullable = false)
    private String creadoPor;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected Campana() {
    }

    public Campana(UUID id, UUID eventoId, UUID diaEventoId, String nombre, String codigo, String saludoWa,
                   String actor, Instant ahora) {
        super(id);
        this.eventoId = eventoId;
        this.diaEventoId = diaEventoId;
        this.nombre = nombre;
        this.codigo = codigo;
        this.estado = Estado.ACTIVA;
        this.saludoWa = saludoWa;
        this.creadoPor = actor;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    public void editar(String nombre, UUID diaEventoId, String saludoWa, Instant ahora) {
        exigirActiva();
        this.nombre = nombre;
        this.diaEventoId = diaEventoId;
        this.saludoWa = saludoWa;
        this.actualizadoEn = ahora;
    }

    public void cambiarRuta(boolean activa, Instant ahora) {
        exigirActiva();
        this.rutaActiva = activa;
        this.actualizadoEn = ahora;
    }

    public void archivar(Instant ahora) {
        this.estado = Estado.ARCHIVADA;
        this.rutaActiva = false;
        this.actualizadoEn = ahora;
    }

    public boolean archivada() {
        return estado == Estado.ARCHIVADA;
    }

    public void exigirActiva() {
        if (archivada()) {
            throw new OperacionNoPermitidaException("La campaña está archivada");
        }
    }

    public UUID getEventoId() { return eventoId; }
    public UUID getDiaEventoId() { return diaEventoId; }
    public String getNombre() { return nombre; }
    public String getCodigo() { return codigo; }
    public Estado getEstado() { return estado; }
    public boolean isRutaActiva() { return rutaActiva; }
    public String getSaludoWa() { return saludoWa; }
    public String getCreadoPor() { return creadoPor; }
    public Instant getCreadoEn() { return creadoEn; }
    public Instant getActualizadoEn() { return actualizadoEn; }
}
