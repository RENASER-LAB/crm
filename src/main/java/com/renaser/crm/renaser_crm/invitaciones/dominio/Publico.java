package com.renaser.crm.renaser_crm.invitaciones.dominio;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Quién puede recibir la invitación a un evento (FR-001 a FR-003): quienes escribieron a alguno de los números del evento,
 * con número de teléfono, menos los inscritos en ese evento, los que tienen baja y los ya invitados. Reglas puras.
 */
public final class Publico {

    /** Alguien que le escribió al bot; {@code cuentaId} es el número al que escribió (nulo = el principal). */
    public record Persona(String telefono, String nombre, UUID cuentaId) {
    }

    private Publico() {
    }

    /**
     * @param contactos todos los que escribieron, en el orden del bot y número por número; la primera aparición de cada
     *                  teléfono manda (así se le invita por el número en el que más recientemente escribió)
     * @return los que pueden recibir la invitación, sin repetidos y en el mismo orden
     */
    public static List<Persona> calcular(List<Persona> contactos, Set<String> inscritos, Set<String> conBaja,
                                         Set<String> yaInvitados) {
        Set<String> vistos = new LinkedHashSet<>();
        List<Persona> publico = new ArrayList<>();
        for (Persona p : contactos) {
            String tel = p.telefono();
            if (tel == null || tel.isBlank() || !vistos.add(tel)) {
                continue;
            }
            if (inscritos.contains(tel) || conBaja.contains(tel) || yaInvitados.contains(tel)) {
                continue;
            }
            publico.add(p);
        }
        return publico;
    }
}
