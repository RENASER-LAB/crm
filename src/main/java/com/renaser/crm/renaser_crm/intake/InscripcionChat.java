package com.renaser.crm.renaser_crm.intake;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Una inscripción por WhatsApp a medias (V10). Se borra al inscribirse. */
@Entity
@Table(name = "inscripcion_chat")
class InscripcionChat {

    enum Paso {
        NOMBRE,
        CONSENTIMIENTO
    }

    @Id
    @Column(name = "telefono_normalizado")
    private String telefono;

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Paso paso;

    private String nombre;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected InscripcionChat() {
    }

    InscripcionChat(String telefono, UUID eventoId, Instant ahora) {
        this.telefono = telefono;
        this.eventoId = eventoId;
        this.paso = Paso.NOMBRE;
        this.actualizadoEn = ahora;
    }

    void conNombre(String nombre, Instant ahora) {
        this.nombre = nombre;
        this.paso = Paso.CONSENTIMIENTO;
        this.actualizadoEn = ahora;
    }

    boolean caducada(Instant ahora) {
        return actualizadoEn.plusSeconds(24 * 3600L).isBefore(ahora);
    }

    String getTelefono() {
        return telefono;
    }

    UUID getEventoId() {
        return eventoId;
    }

    Paso getPaso() {
        return paso;
    }

    String getNombre() {
        return nombre;
    }
}
