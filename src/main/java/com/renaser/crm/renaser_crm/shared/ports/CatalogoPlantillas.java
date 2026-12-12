package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Las plantillas de WhatsApp que conoce el CRM, con su estado en Meta.
 *
 * <p>Implementa {@code whatsapp/} (tabla {@code plantilla_whatsapp}, V19). La consume la gestión de
 * eventos para no dejar elegir, para un paso del flujo, una plantilla que no saldría.
 */
public interface CatalogoPlantillas {

    /** La plantilla con ese nombre en el idioma con el que se envía. */
    Optional<Plantilla> buscar(String nombre);

    /** Los textos guardados con ese nombre e idioma, uno por cuenta de WhatsApp: para mostrar lo que se mandó. */
    List<Texto> textos(String nombre, String idioma);

    /** @param cuentaId {@code null} es la cuenta por defecto del CRM; si no, la del número en el bot */
    record Texto(UUID cuentaId, String cuerpo, List<String> botones, String cabecera) {
    }

    /**
     * @param estado    EN_REVISION, APROBADA, RECHAZADA, PAUSADA o DESACTIVADA
     * @param variables el mayor {@code {{n}}} del cuerpo (0 si no tiene)
     * @param cabecera  formato de la cabecera ({@code IMAGE}, {@code TEXT}…) o {@code null}
     */
    record Plantilla(String nombre, String idioma, String estado, int variables, String cabecera) {

        public boolean aprobada() {
            return "APROBADA".equals(estado);
        }

        public boolean conImagen() {
            return "IMAGE".equalsIgnoreCase(cabecera);
        }
    }
}
