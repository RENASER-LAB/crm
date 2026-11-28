package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.shared.ports.EtapaDeLaPersona;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * La etapa de cada persona de una marca (spec 043, C-02) sobre el mismo índice de contactos y la misma derivación {@link EtapaOportunidad#derivar}
 * que usa la consola: no hay otra manera de calcular una etapa. Con varios eventos de la marca vale la más avanzada que siga viva.
 */
@Component
class EtapaDeLaPersonaImpl implements EtapaDeLaPersona {

    private final IndiceContactos indice;
    private final JdbcClient jdbc;

    EtapaDeLaPersonaImpl(IndiceContactos indice, JdbcClient jdbc) {
        this.indice = indice;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, String> etapas(UUID marcaId, Collection<String> telefonos) {
        Set<UUID> eventos = jdbc.sql("select id from crm.evento where marca_id = ?").param(marcaId).query(UUID.class).set();
        var construido = indice.construir();
        Map<String, String> etapas = new HashMap<>();
        for (String telefono : telefonos) {
            var oportunidades = construido.de(telefono).map(p -> p.oportunidades().stream()
                    .filter(o -> eventos.contains(o.eventoId())).map(o -> o.etapa().etapa()).collect(Collectors.toList()))
                    .orElse(java.util.List.of());
            etapas.put(telefono, oportunidades.isEmpty() ? EtapaOportunidad.NUEVO.name()
                    : oportunidades.stream().filter(e -> e != EtapaOportunidad.PERDIDO).max(Comparator.naturalOrder())
                            .orElse(EtapaOportunidad.PERDIDO).name());
        }
        return etapas;
    }
}
