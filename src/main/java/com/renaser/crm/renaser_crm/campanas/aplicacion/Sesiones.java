package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.montaje.MontadorLanding;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Las {@code sesiones} de registro.js a partir del mapeo: etiqueta del selector → fecha del día y
 * slug del evento. La fecha sale del día del CRM, nunca del texto del HTML (constitución V): si
 * diseño escribe «Jueves 17» y el día se movió, el registro va al día que diga el CRM.
 *
 * <p>Sin selector (landing de una campaña de un día), una sola sesión con clave la fecha ISO del
 * día de la campaña; registro.js la usa cuando no encuentra {@code <select id="session">}.
 */
final class Sesiones {

    private Sesiones() {
    }

    /**
     * @param soloConfirmadas en el HTML final solo cuenta lo que una persona confirmó; en la vista
     *                        previa vale también lo propuesto, para poder probar el formulario
     */
    static Map<String, MontadorLanding.Sesion> de(List<String> opciones, List<MapeoJson.Opcion> mapeo,
                                                   DatosEvento evento, boolean soloConfirmadas) {
        Map<String, MontadorLanding.Sesion> sesiones = new LinkedHashMap<>();
        if (opciones.isEmpty()) {
            evento.diaDeLaCampana().ifPresent(d ->
                    sesiones.put(d.fecha().toString(), new MontadorLanding.Sesion(d.fecha().toString(), evento.slug())));
            return sesiones;
        }
        Map<String, MapeoJson.Opcion> porEtiqueta = Situaciones.porEtiqueta(mapeo);
        for (String opcion : opciones) {
            MapeoJson.Opcion m = porEtiqueta.get(opcion);
            if (m == null || (soloConfirmadas && !m.confirmado())) {
                continue;
            }
            evento.dia(m.diaEventoId()).ifPresent(d ->
                    sesiones.put(opcion, new MontadorLanding.Sesion(d.fecha().toString(), evento.slug())));
        }
        return sesiones;
    }
}
