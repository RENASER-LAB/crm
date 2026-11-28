package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * La etapa del embudo de cada persona de una marca (spec 043, C-02): la más avanzada entre sus oportunidades en los eventos de la marca,
 * derivada del estado real (R1, spec 037). La implementa {@code api} sobre {@code EtapaOportunidad.derivar}; la consume {@code experimentos}
 * sin importar sus tripas.
 */
public interface EtapaDeLaPersona {

    /** Las etapas que cuentan como avance, de la menos a la más avanzada. «PERDIDO» queda fuera: nunca es avanzar. */
    List<String> ORDEN = List.of("NUEVO", "INTERESADO", "INSCRITO", "CONFIRMADO", "ASISTIO", "CITA", "CLIENTE");

    /** La etapa de cada teléfono pedido: {@code PERDIDO} si todas sus oportunidades lo están, {@code NUEVO} si no tiene ninguna. */
    Map<String, String> etapas(UUID marcaId, Collection<String> telefonos);
}
