package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import java.util.Comparator;
import java.util.List;

/**
 * Dónde es un día: el único sitio que decide entre el lugar del día y el del evento.
 *
 * <p>Con las campañas con fechas (V18) el evento puede ser solo un nombre y cada día traer su sede.
 * Regla: <b>si el día tiene sede o dirección propias, manda el día entero</b> (sede, dirección,
 * enlace y pin); si no, el del evento. No se mezclan: la dirección de un lugar con el pin de otro
 * mandaría a la gente al sitio equivocado.
 */
public final class LugarDeDia {

    private LugarDeDia() {
    }

    public static Lugar de(DiaEvento dia, Evento evento) {
        Lugar base = dia != null && dia.tieneLugarPropio()
                ? new Lugar(dia.getSede(), dia.getDireccion(), dia.getMapsUrl(), dia.getLat(), dia.getLng())
                : delEvento(evento);
        // El enlace de la sesión es del día aunque la sede sea la del evento (spec 039).
        String enlace = dia == null ? null : dia.getEnlaceVirtual();
        return enlace == null || enlace.isBlank() ? base : base.conEnlaceVirtual(enlace);
    }

    public static Lugar delEvento(Evento evento) {
        return evento == null ? Lugar.VACIO
                : new Lugar(evento.getSede(), evento.getDireccion(), evento.getMapsUrl(), evento.getLat(),
                        evento.getLng());
    }

    /**
     * Para quien no tiene un día concreto entre manos («¿dónde es?» sin más): el del evento si lo
     * tiene; si el evento es solo un nombre, el del primero de {@code dias} que tenga lugar propio.
     * Quien llama pasa los días que importan (los que aún no terminaron, por ejemplo).
     */
    public static Lugar principal(Evento evento, List<DiaEvento> dias) {
        Lugar delEvento = delEvento(evento);
        if (delEvento.conocido() || dias == null) {
            return delEvento;
        }
        return dias.stream()
                .filter(DiaEvento::tieneLugarPropio)
                .min(Comparator.comparing(DiaEvento::getFecha).thenComparing(DiaEvento::getInicio))
                .map(d -> de(d, evento))
                .orElse(delEvento);
    }
}
