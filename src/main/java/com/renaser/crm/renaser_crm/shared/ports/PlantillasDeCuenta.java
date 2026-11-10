package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;
import java.util.UUID;

/**
 * Las plantillas en la cuenta de WhatsApp (WABA) de <b>otro número</b> del bot (spec 032, FR-013; números de la spec 025).
 *
 * <p>La cuenta por defecto del CRM (su WABA y su token) la atiende {@code GraphPlantillasMeta}; esa no pasa por aquí. Para
 * un número de otra cuenta, como el de Kelin Merma, el token vive cifrado en el bot y no sale de él: el CRM solo dice
 * <i>qué número</i> ({@code cuentaId}) y el bot habla con Meta por la WABA de ese número y con el token de ese número.
 * Por eso el token no aparece en ningún método, ni en ninguna respuesta, ni en un mensaje de error.
 *
 * <p>Lo implementa {@code conversationclient}; lo consume {@code whatsapp/plantillas}. Habla en los valores de Meta
 * ({@code UTILITY}, {@code APPROVED}…): traducir es cosa de quien gestiona las plantillas.
 */
public interface PlantillasDeCuenta {

    /**
     * Manda la plantilla a revisión en la cuenta de WhatsApp de ese número.
     *
     * @throws Rechazada   si Meta la rechaza en el acto, o el número no tiene cuenta de WhatsApp propia
     * @throws NoDisponible si el bot o Meta no respondieron
     */
    Creada crear(UUID cuentaId, Solicitud solicitud);

    /** Todas las plantillas de la cuenta de WhatsApp de ese número, con su estado. @throws NoDisponible igual que arriba */
    List<Remota> listar(UUID cuentaId);

    /** @param categoria UTILITY o MARKETING */
    record Solicitud(String nombre, String idioma, String categoria, String cuerpo, List<String> ejemplos,
                     List<String> botones) {
    }

    /** @param estado PENDING, APPROVED, REJECTED… */
    record Creada(String metaId, String estado) {
    }

    /** @param cabecera formato del HEADER (IMAGE, TEXT…) o {@code null} */
    record Remota(String metaId, String nombre, String idioma, String categoria, String estado, String motivo,
                  String cuerpo, List<String> botones, String cabecera) {
    }

    /** Meta (o el bot) dijo que no, y el motivo va en palabras de la persona. Nunca lleva un token. */
    final class Rechazada extends RuntimeException {
        public Rechazada(String motivo) {
            super(motivo);
        }
    }

    /** No hubo respuesta útil del bot o de Meta. Nunca lleva un token. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }
}
