package com.renaser.crm.renaser_crm.pagos;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Qué producto de Hotmart es de qué evento ({@code hotmart_producto}, V34). Solo para las compras que
 * llegan sin {@code src}; se llena por SQL mientras no haya pantalla.
 */
@Entity
@Table(name = "hotmart_producto")
public class ProductoHotmart {

    @Id
    @Column(name = "producto_id")
    private String productoId;

    @Column(name = "evento_id", nullable = false)
    private UUID eventoId;

    @Column(name = "creado_en", nullable = false)
    private Instant creadoEn;

    protected ProductoHotmart() {
    }

    public ProductoHotmart(String productoId, UUID eventoId, Instant creadoEn) {
        this.productoId = productoId;
        this.eventoId = eventoId;
        this.creadoEn = creadoEn;
    }

    public UUID getEventoId() {
        return eventoId;
    }
}
