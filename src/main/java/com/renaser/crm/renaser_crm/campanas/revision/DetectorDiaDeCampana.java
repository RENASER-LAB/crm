package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Origen;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * La landing de una campaña atada a un día tiene que promocionar ese día.
 *
 * <ul>
 *   <li>Si no lo menciona en ningún sitio: <b>bloquea</b>. Es la landing de otra campaña subida al
 *       sitio equivocado, o una copia que nadie adaptó.</li>
 *   <li>Si el selector ofrece además otros días del evento: <b>aviso</b> (clarificación 3). Se
 *       permite: quien elige otro día se registra a ese día, atribuido a esta campaña. Pero
 *       marketing tiene que saber que su anuncio del miércoles también vende el sábado.</li>
 * </ul>
 *
 * <p>Las fechas las lee {@link DetectorFechas}: una sola forma de entender «MIÉ. 16».
 */
@Component
public class DetectorDiaDeCampana implements DetectorIncongruencias {

    private static final Locale ES = Locale.forLanguageTag("es-PE");

    private final DetectorFechas fechas;

    public DetectorDiaDeCampana(DetectorFechas fechas) {
        this.fechas = fechas;
    }

    @Override
    public List<HallazgoPropuesto> detectar(LandingLeida landing, DatosEvento evento) {
        Optional<DatosEvento.Dia> dia = evento.diaDeLaCampana();
        if (dia.isEmpty()) {
            return List.of();
        }
        DatosEvento.Dia suyo = dia.get();
        String nombreDia = nombre(suyo);
        List<HallazgoPropuesto> salida = new ArrayList<>();

        boolean mencionado = landing.fragmentos().stream()
                .anyMatch(f -> fechas.diasMencionados(f.texto(), evento).stream().anyMatch(evento::esDeLaCampana));
        if (!mencionado) {
            salida.add(new HallazgoPropuesto(Tipo.DIA_DE_CAMPANA_AUSENTE, Severidad.BLOQUEANTE, Origen.DETERMINISTA,
                    "(la landing no menciona el " + nombreDia + ")",
                    "La campaña es del " + nombreDia,
                    "Menciona el " + nombreDia + " en la landing o cambia el día de la campaña"));
        }

        List<String> otras = landing.opciones().stream()
                .filter(o -> fechas.diaDeOpcion(o, evento).filter(d -> !evento.esDeLaCampana(d)).isPresent())
                .toList();
        if (!otras.isEmpty()) {
            salida.add(new HallazgoPropuesto(Tipo.OFRECE_OTROS_DIAS, Severidad.AVISO, Origen.DETERMINISTA,
                    String.join(" · ", otras),
                    "La campaña es del " + nombreDia + " y el selector ofrece otros días",
                    "Si es a propósito, no hace falta tocar nada: quien elija otro día se registra a ese día, "
                            + "atribuido a esta campaña"));
        }
        return salida;
    }

    private static String nombre(DatosEvento.Dia d) {
        return d.fecha().getDayOfWeek().getDisplayName(TextStyle.FULL, ES) + " " + d.fecha().getDayOfMonth()
                + " de " + d.fecha().getMonth().getDisplayName(TextStyle.FULL, ES);
    }
}
