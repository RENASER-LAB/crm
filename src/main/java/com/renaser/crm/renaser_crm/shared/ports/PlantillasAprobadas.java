package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.UUID;

/**
 * Las plantillas de WhatsApp que se pueden enviar <b>ahora</b> desde un número: solo las que Meta tiene APROBADAS en la
 * cuenta de ese número (spec 046, FR-010). Lo implementa {@code whatsapp/plantillas}; lo consume {@code difusiones}.
 */
public interface PlantillasAprobadas {

    /**
     * @param categoria  UTILIDAD o MARKETING
     * @param variables  el mayor {@code {{n}}} del cuerpo (0 si no tiene)
     * @param botones    el texto de cada botón de respuesta rápida
     */
    record Aprobada(String nombre, String idioma, String categoria, String cuerpo, int variables, List<String> botones) {
    }

    /**
     * @param cuentaId el número (cuenta del bot); nulo = el principal
     * @throws com.renaser.crm.renaser_crm.shared.RechazoConCodigoException 422 {@code numero_desconocido} o 503
     *                                                                       {@code bot_no_disponible}
     */
    List<Aprobada> de(UUID cuentaId);
}
