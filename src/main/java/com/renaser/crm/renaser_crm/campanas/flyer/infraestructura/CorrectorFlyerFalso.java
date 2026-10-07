package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorrectorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Sin agente ({@code renaser.agente.modo=fake}, lo de siempre en local), para las pruebas y el e2e
 * (T064). Responde siempre igual según lo que se le pida, sin leer el texto como un modelo:
 *
 * <ul>
 *   <li>si nombra lo que no se cambia desde el chat —fechas, horas, sedes, contactos, el diseño, la
 *   foto, el rol, los cupos o la modalidad—, {@code NO_PERMITIDO};</li>
 *   <li>si es una pregunta, {@code RESPUESTA}, sin cambio;</li>
 *   <li>si no, {@code CAMBIO}: alterna el titular entre dos frases fijas y deja lo demás igual.</li>
 * </ul>
 *
 * El uso va en {@code null}, así que el costo sale «desconocido», como con {@link RedactorFlyerFalso}.
 */
public class CorrectorFlyerFalso implements CorrectorFlyer {

    static final String TITULAR = "Tu tiempo también cuenta";
    static final String OTRO_TITULAR = "Hoy también es tu turno";
    static final String CAMBIADO = "Cambié el titular, como pediste.";
    static final String CONTESTADO = "Lo veo claro y directo. Si quieres un cambio, pídemelo en concreto: por ejemplo, "
            + "«el titular más corto».";
    static final String NO_SE_PUEDE = "Eso no lo cambio desde el chat: las fechas, horas y sedes salen de la campaña, "
            + "la imagen no lleva contactos, y el diseño, la foto, el rol, los cupos y la modalidad se cambian en esta "
            + "pantalla. Sí puedo cambiar el texto.";

    /** Sobre el texto sin tildes y en minúsculas; con límites de palabra, para que «ahora» no sea «hora». */
    private static final Pattern NO_PERMITIDO = Pattern.compile(
            "\\b(fechas?|horas?|horario|sedes?|telefonos?|whatsapp|celular|enlaces?|link|correos?|qr|disenos?|colou?r(es)?"
                    + "|fotos?|rol|cupos?|modalidad|presencial|virtual)\\b|@");

    @Override
    public Resultado corregir(Peticion p) {
        String pedido = plano(p.instruccion());
        if (NO_PERMITIDO.matcher(pedido).find()) {
            return new Resultado(true, null, Tipo.NO_PERMITIDO, NO_SE_PUEDE, null, null, null, null, true);
        }
        if (pedido.contains("?")) {
            return new Resultado(true, null, Tipo.RESPUESTA, CONTESTADO, null, null, null, null, true);
        }
        ContenidoFlyer c = p.contenido();
        String titular = TITULAR.equals(c.titular()) ? OTRO_TITULAR : TITULAR;
        RedactorFlyer.Borrador borrador = new RedactorFlyer.Borrador(c.antetitulo(), titular, c.titularAcento(),
                c.bajada(), c.pregunta(), c.etiquetas(), c.puntos(), c.accion(), c.pie(), c.notaMargen());
        return new Resultado(true, null, Tipo.CAMBIO, CAMBIADO, borrador, p.fotoIdeal(), null, null, true);
    }

    private static String plano(String texto) {
        String sinTildes = Normalizer.normalize(texto == null ? "" : texto, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sinTildes.toLowerCase(Locale.ROOT);
    }
}
