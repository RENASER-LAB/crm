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
 * @param cobraElCrm de pago y cobrando con el CRM (specs/018): el enlace de pago es el de cada persona
 * @param hayEnlace  algún día de la campaña tiene el enlace de la sesión en línea (spec 039, marcador {{enlace}})
 * @param hayBienvenida la campaña (o, si no tiene, su evento) tiene pasos de bienvenida: lo que pide {@code ENVIAR_BIENVENIDA}
 */
public record DatosDeCampana(String nombre, String acceso, BigDecimal precio, String moneda, String enlacePago,
                             String comoLlegar, String quienDirige, Integer cupos, boolean hayLugar,
                             LocalTime horaRegistro, List<Dia> dias, boolean cobraElCrm, boolean hayEnlace,
                             boolean hayBienvenida) {

    /** Sin saber si hay bienvenida: la forma de antes de los flujos (spec 039, R4). */
    public DatosDeCampana(String nombre, String acceso, BigDecimal precio, String moneda, String enlacePago,
                          String comoLlegar, String quienDirige, Integer cupos, boolean hayLugar,
                          LocalTime horaRegistro, List<Dia> dias, boolean cobraElCrm, boolean hayEnlace) {
        this(nombre, acceso, precio, moneda, enlacePago, comoLlegar, quienDirige, cupos, hayLugar, horaRegistro, dias,
                cobraElCrm, hayEnlace, false);
    }

    /** Sin enlace de la sesión: la forma de antes de la spec 039. */
    public DatosDeCampana(String nombre, String acceso, BigDecimal precio, String moneda, String enlacePago,
                          String comoLlegar, String quienDirige, Integer cupos, boolean hayLugar,
                          LocalTime horaRegistro, List<Dia> dias, boolean cobraElCrm) {
        this(nombre, acceso, precio, moneda, enlacePago, comoLlegar, quienDirige, cupos, hayLugar, horaRegistro, dias,
                cobraElCrm, false);
    }

    /** Cobrando con un enlace de afuera, como antes de V45. */
    public DatosDeCampana(String nombre, String acceso, BigDecimal precio, String moneda, String enlacePago,
                          String comoLlegar, String quienDirige, Integer cupos, boolean hayLugar,
                          LocalTime horaRegistro, List<Dia> dias) {
        this(nombre, acceso, precio, moneda, enlacePago, comoLlegar, quienDirige, cupos, hayLugar, horaRegistro, dias,
                false);
    }

    /** Un día de la campaña con su horario. */
    public record Dia(LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    public boolean dePago() {
        return "PAGO".equals(acceso);
    }
}
