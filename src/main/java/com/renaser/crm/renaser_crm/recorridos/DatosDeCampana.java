package com.renaser.crm.renaser_crm.recorridos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Lo que la campaña sabe de sí misma y contra lo que se revisa cada texto antes de publicarlo: un mensaje no puede
 * decir una fecha, un precio o unos cupos distintos de los de la campaña, ni usar un marcador cuyo dato no existe.
 *
 * @param nombre     nombre de la campaña
 * @param acceso     {@code GRATIS} o {@code PAGO}
 * @param precio     solo si es de pago
 * @param enlacePago solo si es de pago
 * @param comoLlegar texto de la campaña; {@code null} si no se escribió
 * @param quienDirige el de la campaña o, si no cambia, el del evento
 * @param cupos      {@code null} = sin límite
 * @param hayLugar   la campaña, un día o el evento tienen sede o dirección
 * @param dias       los días de la campaña (si no eligió, los del evento)
 */
public record DatosDeCampana(String nombre, String acceso, BigDecimal precio, String moneda, String enlacePago,
                             String comoLlegar, String quienDirige, Integer cupos, boolean hayLugar,
                             LocalTime horaRegistro, List<Dia> dias) {

    /** Un día de la campaña con su horario. */
    public record Dia(LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    public boolean dePago() {
        return "PAGO".equals(acceso);
    }
}
