package com.renaser.crm.renaser_crm.attendee;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * El menú principal del bot tal como lo guardó el equipo. Hay como mucho una fila ({@code id = 1},
 * ver V12): mientras no exista, {@link RespuestasDelBot} entrega el de por defecto.
 *
 * <p>Las opciones van como JSON en texto (sin {@code jsonb}: H2); las lee y escribe
 * {@link RespuestasDelBot}, que es quien sabe su forma.
 */
@Entity
@Table(name = "bot_menu")
public class MenuDelBot {

    /** La única fila. */
    static final int UNICO = 1;

    @Id
    private Integer id;

    @Column(nullable = false)
    private String saludo;

    @Column(nullable = false)
    private String opciones;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected MenuDelBot() {
    }

    MenuDelBot(String saludo, String opciones, Instant ahora) {
        this.id = UNICO;
        this.saludo = saludo;
        this.opciones = opciones;
        this.actualizadoEn = ahora;
    }

    void cambiar(String saludo, String opciones, Instant ahora) {
        this.saludo = saludo;
        this.opciones = opciones;
        this.actualizadoEn = ahora;
    }

    public String getSaludo() {
        return saludo;
    }

    public String getOpciones() {
        return opciones;
    }

    public Instant getActualizadoEn() {
        return actualizadoEn;
    }
}
