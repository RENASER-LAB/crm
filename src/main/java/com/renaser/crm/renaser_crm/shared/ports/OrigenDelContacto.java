package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * De dónde viene quien escribe al bot (FR-026), para llevarlo por la ruta de su campaña. Lo
 * implementa {@code campanas}. El bot solo lo consulta con {@code renaser.campanas.bot=true}.
 *
 * <p>Orden: el código {@code (c:…)} del mensaje → su atribución más reciente → su registro en un
 * evento próximo → interesado con campaña → recorrido de las últimas 24 h con campaña. Corta en
 * la primera que encuentra.
 */
public interface OrigenDelContacto {

    /**
     * Contrato de texto nuevo (specs/001-campanas-landing-html/contracts/bot-texto-campana.md). El
     * {@code :} impide que el patrón del slug, {@code (renaser-riqueza-16)}, lo capture nunca.
     */
    Pattern CODIGO = Pattern.compile("\\(c:([0-9a-hjkmnp-tv-z]{8})\\)", Pattern.CASE_INSENSITIVE);

    enum Fuente { CODIGO, ATRIBUCION, REGISTRO, INTERESADO, RECORRIDO }

    /**
     * @param campanaId   null si solo se sabe el evento (por ejemplo, un registro sin campaña)
     * @param varianteId  null si llegó por el enlace general de la campaña
     * @param diaEventoId el día de la campaña, si lo tiene
     * @param rutaActiva  la campaña tiene ruta del bot propia encendida
     */
    record Origen(UUID eventoId, UUID campanaId, UUID varianteId, UUID diaEventoId, boolean rutaActiva,
                  Fuente fuente) {
    }

    Optional<Origen> resolver(String telefonoNormalizado, String texto);

    /**
     * La campaña por la que llegó a <b>este</b> evento (al inscribirse por el bot). No es {@link #resolver} filtrado
     * después: alguien que ya vino a otro evento tiene una atribución más reciente de ese otro, y filtrarla al final
     * dejaba la inscripción nueva sin campaña. Aquí cada fuente se busca solo dentro del evento.
     */
    default Optional<Origen> resolverEnEvento(String telefonoNormalizado, UUID eventoId) {
        return resolver(telefonoNormalizado, null).filter(o -> o.campanaId() != null && eventoId.equals(o.eventoId()));
    }

    static Optional<String> codigoEn(String texto) {
        if (texto == null) {
            return Optional.empty();
        }
        Matcher m = CODIGO.matcher(texto);
        return m.find() ? Optional.of(m.group(1).toLowerCase(java.util.Locale.ROOT)) : Optional.empty();
    }

    /** Con el interruptor apagado o sin el módulo: nunca sabe nada, y el bot es el de siempre. */
    OrigenDelContacto NINGUNO = (telefono, texto) -> Optional.empty();
}
