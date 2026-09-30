package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Con qué texto se arregla un hallazgo, para el botón «Arreglar» de la revisión. El arreglo cambia
 * el fragmento en el HTML y sube una versión nueva, que se revisa sola.
 *
 * <ul>
 *   <li>Fechas (día de la semana, fuera del evento, mes, año): la sugerencia del detector solo si
 *       lleva a un día del evento, y una propuesta por cada día del evento escrita en el estilo del
 *       original («Vie. 18» → «Mié. 30»). «Sábado 26» en un evento del jueves 1 de octubre no se
 *       arregla con «Lunes 26» (el 26 de octubre existe, pero no es del evento).</li>
 *   <li>Lo que encontró la IA (hora, sede…): su sugerencia si es un texto y no una instrucción.</li>
 *   <li>El formulario y el día de la campaña no se arreglan cambiando un texto: sin propuestas.</li>
 * </ul>
 */
@Component
public class PropuestasDeArreglo {

    private static final Locale ES = Locale.forLanguageTag("es-PE");
    /** Los que no se arreglan reemplazando un texto del HTML. */
    private static final Set<Tipo> NO_ARREGLABLES = Set.of(Tipo.FORMULARIO_INCOMPLETO, Tipo.DIA_DE_CAMPANA_AUSENTE,
            Tipo.OFRECE_OTROS_DIAS);
    /** Una sugerencia que empieza así es una instrucción para diseño, no el texto que va en la landing. */
    private static final List<String> INSTRUCCIONES = List.of("usa ", "revisa", "confirma", "añade", "agrega",
            "cambia", "corrige", "quita", "pon ", "si ", "el ", "la ", "no ");
    private static final int MAX_SUGERENCIA = 120;
    private static final Set<Tipo> DE_FECHA = Set.of(Tipo.DIA_SEMANA_INCORRECTO, Tipo.FECHA_FUERA_DEL_EVENTO,
            Tipo.MES_INCORRECTO, Tipo.ANIO_INCORRECTO);

    private final DetectorFechas fechas;

    public PropuestasDeArreglo(DetectorFechas fechas) {
        this.fechas = fechas;
    }

    /** @param etiqueta lo que ve quien elige: el día al que lleva, o «Sugerencia» */
    public record Propuesta(String texto, String etiqueta) {
    }

    public static boolean arreglable(Tipo tipo) {
        return !NO_ARREGLABLES.contains(tipo);
    }

    public List<Propuesta> de(Tipo tipo, String fragmento, String sugerencia, DatosEvento evento) {
        if (!arreglable(tipo) || fragmento == null || fragmento.isBlank()) {
            return List.of();
        }
        List<Propuesta> salida = new ArrayList<>();
        if (DE_FECHA.contains(tipo)) {
            // La del detector primero, pero solo si cae en un día del evento.
            if (esTexto(sugerencia) && !sugerencia.strip().equals(fragmento.strip())
                    && !fechas.diasMencionados(sugerencia, evento).isEmpty()) {
                salida.add(new Propuesta(sugerencia.strip(), etiqueta(fechas.diasMencionados(sugerencia, evento).getFirst())));
            }
            // Con día de campaña, ese primero: es a donde va esta landing.
            List<DatosEvento.Dia> dias = new ArrayList<>(evento.dias());
            evento.diaDeLaCampana().ifPresent(d -> {
                dias.remove(d);
                dias.addFirst(d);
            });
            for (DatosEvento.Dia d : dias) {
                String texto = DetectorFechas.reescribir(fragmento, d.fecha());
                if (!texto.equals(fragmento) && salida.stream().noneMatch(p -> p.texto().equals(texto))) {
                    salida.add(new Propuesta(texto, etiqueta(d)));
                }
            }
        }
        if (salida.isEmpty() && !DE_FECHA.contains(tipo) && esTexto(sugerencia)
                && !sugerencia.strip().equals(fragmento.strip())) {
            salida.add(new Propuesta(sugerencia.strip(), "Sugerencia"));
        }
        return salida;
    }

    private static boolean esTexto(String sugerencia) {
        if (sugerencia == null || sugerencia.isBlank() || sugerencia.length() > MAX_SUGERENCIA) {
            return false;
        }
        String s = sugerencia.strip().toLowerCase(ES);
        return INSTRUCCIONES.stream().noneMatch(s::startsWith);
    }

    private static String etiqueta(DatosEvento.Dia d) {
        String dia = d.fecha().getDayOfWeek().getDisplayName(TextStyle.FULL, ES);
        return Character.toUpperCase(dia.charAt(0)) + dia.substring(1) + " "
                + String.format("%02d/%02d", d.fecha().getDayOfMonth(), d.fecha().getMonthValue());
    }
}
