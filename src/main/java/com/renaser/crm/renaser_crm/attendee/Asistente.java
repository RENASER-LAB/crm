package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * La persona registrada en un evento.
 *
 * <p>El estado <b>no tiene setter público</b>: solo {@link AsistenteService} (mismo paquete) puede
 * moverlo, y siempre validando la transición y dejando fila en {@code auditoria}.
 */
@Entity
@Table(name = "asistente")
public class Asistente extends EntidadBase {

    @Version
    @Column(name = "version_conversacion", nullable = false)
    private long versionConversacion = 1;

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Column(nullable = false)
    private String nombre;

    @Column(name = "telefono_normalizado", nullable = false)
    private String telefonoNormalizado;

    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Estado estado;

    @Column(name = "ultimo_contacto")
    private Instant ultimoContacto;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    /** Se inscribió en algo que se paga: sin pago confirmado no tiene entrada ({@link PoliticaEntrada}). */
    @Column(name = "requiere_pago", nullable = false)
    private boolean requierePago;

    protected Asistente() {
    }

    private Asistente(UUID id, UUID eventoId, String nombre, String telefonoNormalizado,
                      String email, Instant ahora) {
        super(id);
        this.eventoId = eventoId;
        this.nombre = nombre;
        this.telefonoNormalizado = telefonoNormalizado;
        this.email = email;
        this.estado = Estado.REGISTRADO;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    /** Alta: nace siempre en {@link Estado#REGISTRADO}. */
    public static Asistente registrar(UUID eventoId, String nombre, String telefonoNormalizado,
                                      String email, Instant ahora) {
        return new Asistente(Uuid7.nuevo(), eventoId, nombre, telefonoNormalizado, email, ahora);
    }

    /** Solo {@link AsistenteService}: valida la transición y audita antes de llamar. */
    void aplicarEstado(Estado destino, Instant ahora) {
        this.estado = destino;
        this.actualizadoEn = ahora;
    }

    void actualizarDatos(String nombre, String email, Instant ahora) {
        if (nombre != null && !nombre.isBlank()) {
            this.nombre = nombre;
        }
        if (email != null && !email.isBlank()) {
            this.email = email;
        }
        this.actualizadoEn = ahora;
    }

    void marcarContacto(Instant cuando) {
        this.ultimoContacto = cuando;
        this.actualizadoEn = cuando;
    }

    void registrarCambioInscripcion(Instant cuando) {
        this.actualizadoEn = cuando;
    }

    /**
     * Desde ahora su entrada depende del pago. Nunca se desmarca sola: quien se inscribió en algo de
     * pago no pasa a gratis por volver a registrarse desde una campaña gratuita del mismo evento.
     */
    public void exigirPago(Instant ahora) {
        if (!requierePago) {
            this.requierePago = true;
            this.actualizadoEn = ahora;
        }
    }

    public boolean isRequierePago() {
        return requierePago;
    }

    public long getVersionConversacion() {
        return versionConversacion;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    public String getNombre() {
        return nombre;
    }

    public String getTelefonoNormalizado() {
        return telefonoNormalizado;
    }

    public String getEmail() {
        return email;
    }

    public Estado getEstado() {
        return estado;
    }

    public Instant getUltimoContacto() {
        return ultimoContacto;
    }

    public Instant getCreadoEn() {
        return creadoEn;
    }

    public Instant getActualizadoEn() {
        return actualizadoEn;
    }
}
