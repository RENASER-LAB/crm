package com.renaser.crm.renaser_crm.campanas.dominio;

import java.util.Arrays;
import java.util.Optional;

/**
 * Los ocho playbooks de fábrica del Encargo (spec 039, C4). El tipo marca a la campaña modelo
 * ({@code campana.playbook}); el nombre es el que el Encargo les da. Solo tienen contenido los que el equipo
 * revisó: hoy el evento gratuito y el de pago.
 */
public enum TipoDePlaybook {
    EVENTO_GRATUITO("Evento gratuito"),
    EVENTO_PAGADO("Evento pagado"),
    MASTERCLASS_VIRTUAL("Masterclass virtual"),
    RETIRO("Retiro"),
    CITA_UNO_A_UNO("Cita uno a uno"),
    VENTA_PRODUCTO("Venta de producto"),
    FIDELIZACION("Fidelización"),
    REACTIVACION("Reactivación");

    private final String nombre;

    TipoDePlaybook(String nombre) {
        this.nombre = nombre;
    }

    public String nombre() {
        return nombre;
    }

    public static Optional<TipoDePlaybook> de(String valor) {
        return Arrays.stream(values()).filter(t -> t.name().equals(valor)).findFirst();
    }
}
