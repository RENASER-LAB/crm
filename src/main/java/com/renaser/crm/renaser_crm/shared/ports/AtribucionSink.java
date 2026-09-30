package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Vincula un registro con la campaña y la variante de donde vino ({@code campanas} lo implementa).
 *
 * <p>Lo llaman {@code intake} (landing: el código viaja en {@code origen.campana}) y la inscripción
 * por chat (el código salió del enlace {@code (c:…)} o del origen que encontró el bot). Nunca lanza
 * por un código desconocido: un registro no se pierde por un problema de atribución.
 */
public interface AtribucionSink {

    enum Canal { LANDING, WHATSAPP }

    /**
     * @param codigo  código de variante o de campaña; {@code null} o desconocido = no hace nada
     * @param version número de versión del HTML final, si viene de la landing
     * @param utm     utm_source, utm_campaign, utm_content, ctwa_clid (los que haya)
     */
    void atribuir(UUID asistenteId, UUID eventoId, String codigo, Integer version, Canal canal,
                  Map<String, String> utm);

    /** La atribución más reciente del asistente, para la ficha y el bot. */
    Optional<CampanaAtribuida> ultimaDe(UUID asistenteId);

    record CampanaAtribuida(UUID campanaId, String campana, UUID varianteId, String variante,
                            Integer version, String canal) {
    }

    /** Sin el módulo de campañas (o en tests que no lo cargan): no atribuye nada. */
    AtribucionSink NINGUNA = new AtribucionSink() {
        @Override
        public void atribuir(UUID asistenteId, UUID eventoId, String codigo, Integer version, Canal canal,
                             Map<String, String> utm) {
        }

        @Override
        public Optional<CampanaAtribuida> ultimaDe(UUID asistenteId) {
            return Optional.empty();
        }
    };
}
