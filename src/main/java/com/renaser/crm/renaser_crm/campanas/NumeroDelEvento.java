package com.renaser.crm.renaser_crm.campanas;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * El número de WhatsApp al que llevan los enlaces de un evento (spec 025): su primer número ({@code orden 0} de
 * {@code crm.evento_numero}) y, si el evento no eligió ninguno, el de siempre ({@code renaser.campanas.whatsapp.numero}).
 * Lo usan el botón de la landing, la lista de verificación de la campaña y el botón de Instagram y Facebook hacia
 * WhatsApp; todos arman el mismo mensaje con el código de la campaña.
 *
 * <p>Los números se leen por SQL: son de {@code attendee} y aquí solo se necesita el primero. Siempre dígitos con código
 * de país, sin «+», listos para {@code wa.me}.
 */
@Component
public class NumeroDelEvento {

    private final JdbcClient jdbc;
    private final CampanasProperties propiedades;

    public NumeroDelEvento(JdbcClient jdbc, CampanasProperties propiedades) {
        this.jdbc = jdbc;
        this.propiedades = propiedades;
    }

    /** El número de los enlaces del evento; vacío si ni el evento ni la configuración tienen uno. */
    public String de(UUID eventoId) {
        if (eventoId != null) {
            String propio = jdbc.sql("select numero_visible from crm.evento_numero where evento_id = :e and orden = 0")
                    .param("e", eventoId).query(String.class).optional().map(NumeroDelEvento::digitos).orElse("");
            if (!propio.isEmpty()) {
                return propio;
            }
        }
        return porDefecto();
    }

    /** Lo mismo desde la campaña. Una campaña que ya no existe usa el de siempre. */
    public String deCampana(UUID campanaId) {
        UUID evento = campanaId == null ? null
                : jdbc.sql("select evento_id from crm.campana where id = :c").param("c", campanaId)
                        .query(UUID.class).optional().orElse(null);
        return de(evento);
    }

    /** El de {@code renaser.campanas.whatsapp.numero}: el número principal de Renaser. */
    public String porDefecto() {
        return propiedades.whatsapp() == null || propiedades.whatsapp().numero() == null ? ""
                : digitos(propiedades.whatsapp().numero());
    }

    private static String digitos(String numero) {
        return numero == null ? "" : numero.replaceAll("\\D", "");
    }
}
