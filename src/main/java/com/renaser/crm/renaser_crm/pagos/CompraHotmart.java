package com.renaser.crm.renaser_crm.pagos;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import com.renaser.crm.renaser_crm.shared.Uuid7;

/** Una compra de Hotmart ({@code compra_hotmart}, V34). Una fila por transacción. */
@Entity
@Table(name = "compra_hotmart")
public class CompraHotmart extends EntidadBase {

    @Column(nullable = false, unique = true)
    private String transaccion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoCompra estado;

    @Column(name = "ultimo_aviso", nullable = false)
    private String ultimoAviso;

    @Column(name = "ultimo_aviso_en", nullable = false)
    private Instant ultimoAvisoEn;

    @Column(name = "evento_id")
    private UUID eventoId;

    @Column(name = "asistente_id")
    private UUID asistenteId;

    @Column(name = "producto_id")
    private String productoId;

    private String oferta;

    private BigDecimal monto;

    private String moneda;

    @Column(name = "comprador_nombre")
    private String compradorNombre;

    @Column(name = "comprador_email")
    private String compradorEmail;

    @Column(name = "telefono_normalizado")
    private String telefonoNormalizado;

    private String src;

    private String sck;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected CompraHotmart() {
    }

    private CompraHotmart(UUID id, String transaccion, Instant ahora) {
        super(id);
        this.transaccion = transaccion;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    static CompraHotmart nueva(String transaccion, Instant ahora) {
        return new CompraHotmart(Uuid7.nuevo(), transaccion, ahora);
    }

    /** Copia lo del aviso: el estado, cuándo y los datos de la compra y del comprador. */
    void aplicar(AvisoHotmart aviso, EstadoCompra nuevo, Instant avisoEn, String telefono, Instant ahora) {
        this.estado = nuevo;
        this.ultimoAviso = aviso.aviso();
        this.ultimoAvisoEn = avisoEn;
        this.productoId = primero(aviso.productoId(), productoId);
        this.oferta = primero(aviso.oferta(), oferta);
        this.monto = aviso.monto() != null ? aviso.monto() : monto;
        this.moneda = primero(aviso.moneda(), moneda);
        this.compradorNombre = primero(aviso.nombre(), compradorNombre);
        this.compradorEmail = primero(aviso.email(), compradorEmail);
        this.telefonoNormalizado = primero(telefono, telefonoNormalizado);
        this.src = primero(aviso.src(), src);
        this.sck = primero(aviso.sck(), sck);
        this.actualizadoEn = ahora;
    }

    void asociar(UUID eventoId, UUID asistenteId) {
        if (eventoId != null) {
            this.eventoId = eventoId;
        }
        if (asistenteId != null) {
            this.asistenteId = asistenteId;
        }
    }

    /** Un aviso creado antes del último aplicado llegó tarde: no cambia el estado. */
    boolean esMasViejo(Instant avisoEn) {
        return ultimoAvisoEn != null && avisoEn.isBefore(ultimoAvisoEn);
    }

    private static String primero(String nuevo, String anterior) {
        return nuevo != null ? nuevo : anterior;
    }

    public String getTransaccion() {
        return transaccion;
    }

    public EstadoCompra getEstado() {
        return estado;
    }

    public String getUltimoAviso() {
        return ultimoAviso;
    }

    public UUID getEventoId() {
        return eventoId;
    }

    public UUID getAsistenteId() {
        return asistenteId;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public String getMoneda() {
        return moneda;
    }

    public String getSrc() {
        return src;
    }

    public String getSck() {
        return sck;
    }
}
