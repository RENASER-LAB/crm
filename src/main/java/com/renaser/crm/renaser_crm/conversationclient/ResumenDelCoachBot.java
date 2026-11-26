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
 * <p>Forma que se espera: {@code {"cifras": {"nombre": número}, "objeciones": [{"etiqueta": "...", "veces": n}], "motivos_pase": [...]}}.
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
            Map<String, BigDecimal> cifras = new LinkedHashMap<>();
            r.cuerpo().path("cifras").properties().forEach(e -> {
                if (e.getValue().isNumber() && e.getKey().matches("[A-Za-z0-9_]{1,60}")) cifras.put("scorecard_" + e.getKey(), e.getValue().decimalValue());
            });
            return Optional.of(new Resumen(cifras, etiquetas(r.cuerpo().path("objeciones")), etiquetas(r.cuerpo().path("motivos_pase"))));
        } catch (RuntimeException e) {
            log.warn("coach.resumen_semana no disponible ({})", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** «etiqueta (n veces)»: solo letras, números y signos comunes; nada que parezca un teléfono. */
    private static List<String> etiquetas(JsonNode lista) {
        List<String> salida = new ArrayList<>();
        for (JsonNode e : lista) {
            String etiqueta = e.path("etiqueta").asString("").replaceAll("[^\\p{L}\\p{N} ._,/-]", "").strip();
            if (etiqueta.isEmpty() || com.renaser.crm.renaser_crm.shared.DatosPersonales.contieneOdocumento(etiqueta)) continue;
            if (etiqueta.length() > ETIQUETA_MAXIMA) etiqueta = etiqueta.substring(0, ETIQUETA_MAXIMA);
            salida.add(e.path("veces").isNumber() ? etiqueta + " (" + e.path("veces").asInt() + ")" : etiqueta);
            if (salida.size() >= 10) break;
        }
        return salida;
    }
}
