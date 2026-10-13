package com.renaser.crm.renaser_crm.pagos;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.springframework.data.domain.Persistable;

/** Un aviso de Hotmart ya procesado ({@code hotmart_aviso}, V34): Hotmart reintenta y puede repetir. */
@Entity
@Table(name = "hotmart_aviso")
public class AvisoRecibido implements Persistable<String> {

    @Id
    private String id;

    private String transaccion;

    @Column(nullable = false)
    private String aviso;

    @Column(name = "recibido_en", nullable = false)
    private Instant recibidoEn;

    protected AvisoRecibido() {
    }

    AvisoRecibido(String id, String transaccion, String aviso, Instant recibidoEn) {
        this.id = id;
        this.transaccion = transaccion;
        this.aviso = aviso;
        this.recibidoEn = recibidoEn;
    }

    @Override
    public String getId() {
        return id;
    }

    /** Siempre un insert: si el id ya está, la clave primaria lo rechaza. */
    @Override
    public boolean isNew() {
        return true;
    }
}
