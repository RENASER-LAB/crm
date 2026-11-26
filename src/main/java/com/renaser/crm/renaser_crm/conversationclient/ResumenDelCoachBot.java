package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.ResumenDelCoach;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * El resumen de la semana que el bot da al coach (spec 043, FR-18). Solo toma números y etiquetas cortas: aunque el bot mandara algo más, ni un
 * teléfono ni un texto de mensaje pasan de aquí. Si el bot no responde o no lo maneja, vacío: el informe sale con las cifras del CRM.
 *
 * <p>Forma del bot ({@code ResumenSemana}): calificadas, promedio_total, con_veto, por_criterio, vetos y mejoras_frecuentes [{texto, veces}]. Las ganadoras no se piden.
 */
@Service
class ResumenDelCoachBot implements ResumenDelCoach {

    private static final Logger log = LoggerFactory.getLogger(ResumenDelCoachBot.class);
    private static final int ETIQUETA_MAXIMA = 60;

    private final ObjectProvider<BandejaConversacion> bot;

    ResumenDelCoachBot(ObjectProvider<BandejaConversacion> bot) {
        this.bot = bot;
    }

    @Override
    public Optional<Resumen> semana(UUID marcaId, LocalDate desde, LocalDate hasta) {
        BandejaConversacion b = bot.getIfAvailable();
        if (b == null) return Optional.empty();
        try {
            var r = b.coachResumenSemana(marcaId, desde, hasta);
            if (!r.ok() || r.cuerpo() == null) return Optional.empty();
            JsonNode c = r.cuerpo();
            Map<String, BigDecimal> cifras = new LinkedHashMap<>();
            numero(cifras, "scorecard_calificadas", c.path("calificadas"));
            numero(cifras, "scorecard_promedio_total", c.path("promedio_total"));
            numero(cifras, "scorecard_con_veto", c.path("con_veto"));
            c.path("por_criterio").properties().forEach(e -> {
                if (e.getKey().matches("[A-Za-z0-9_]{1,40}")) numero(cifras, "scorecard_criterio_" + e.getKey(), e.getValue());
            });
            c.path("vetos").properties().forEach(e -> {
                if (e.getKey().matches("[A-Za-z0-9_]{1,40}")) numero(cifras, "scorecard_veto_" + e.getKey(), e.getValue());
            });
            // Las mejoras más repetidas ({texto, veces}) son lo que el modelo sabe de «objeciones»; los motivos de pase no los da el bot todavía.
            List<String> mejoras = new ArrayList<>();
            for (JsonNode m : c.path("mejoras_frecuentes")) {
                String texto = m.path("texto").asString("").replaceAll("[^\\p{L}\\p{N} ._,/-]", "").strip();
                if (texto.isEmpty() || com.renaser.crm.renaser_crm.shared.DatosPersonales.contieneOdocumento(texto)) continue;
                mejoras.add((texto.length() > ETIQUETA_MAXIMA ? texto.substring(0, ETIQUETA_MAXIMA) : texto) + " (" + m.path("veces").asInt(0) + ")");
                if (mejoras.size() >= 10) break;
            }
            return Optional.of(new Resumen(cifras, mejoras, List.of()));
        } catch (RuntimeException e) {
            log.warn("coach.resumen_semana no disponible ({})", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private static void numero(Map<String, BigDecimal> cifras, String nombre, JsonNode valor) {
        if (valor.isNumber()) cifras.put(nombre, valor.decimalValue());
    }
}
