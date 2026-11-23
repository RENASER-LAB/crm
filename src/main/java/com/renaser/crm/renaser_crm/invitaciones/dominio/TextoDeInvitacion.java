package com.renaser.crm.renaser_crm.invitaciones.dominio;

import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * El texto de la invitación (A-02): la plantilla de marketing {@code invitacion_evento} con sus variables y el mismo
 * texto como mensaje normal, para quien escribió hace menos de 24 h. Las palabras son las de la plantilla que aprobó Meta;
 * si se cambian aquí, hay que volver a aprobarla.
 */
public final class TextoDeInvitacion {

    public static final String PLANTILLA = "invitacion_evento";
    public static final String IDIOMA = "es";
    /** Cómo se llama a quien no dejó su nombre; una variable vacía la rechaza Meta. */
    static final String SIN_NOMBRE = "amigo(a)";
    /** El nombre de ejemplo de la vista previa cuando todavía no hay nadie en el público. */
    public static final String NOMBRE_DE_EJEMPLO = "Ana";

    /** Lo que sale: la plantilla con sus variables {@code "1"}, {@code "2"} y {@code "3"}, y el texto normal. */
    public record Texto(String plantilla, String idioma, Map<String, String> variables, String normal) {
    }

    private TextoDeInvitacion() {
    }

    public static Texto armar(String nombre, String evento, String dia) {
        String primero = TextoDeInteres.primerNombre(nombre);
        if (primero.isBlank()) {
            primero = SIN_NOMBRE;
        }
        String nombreEvento = TextoDeInteres.nombres(java.util.List.of(evento));
        String normal = "Hola %s 👋\n\nTe invitamos a *%s*, el %s. Nos encantaría verte ahí.\n\n¿Te reservamos un lugar?"
                .formatted(primero, nombreEvento, dia);
        return new Texto(PLANTILLA, IDIOMA, Map.of("1", primero, "2", nombreEvento, "3", dia), normal);
    }

    /** «sáb 28/11 17:00». */
    public static String dia(LocalDateTime inicio) {
        return TextoDeInteres.dia(inicio);
    }
}
