package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.util.List;

/**
 * Las plantillas en Meta: crearlas y leer su estado. Real: {@code GraphPlantillasMeta} sobre
 * {@code /<WABA_ID>/message_templates}. Desarrollo y pruebas: {@code FakePlantillasMeta}, que nunca
 * sale a la red.
 *
 * <p>Habla en los valores de Meta ({@code UTILITY}, {@code APPROVED}…): traducir es cosa de
 * {@link GestionPlantillas}.
 */
public interface PlantillasMeta {

    /**
     * Manda la plantilla a revisión.
     *
     * @throws PlantillaRechazadaPorMetaException si Meta la rechaza en el acto (formato, nombre ya usado…)
     * @throws MetaNoDisponibleException          si Meta no respondió
     */
    Creada crear(Solicitud solicitud);

    /** Todas las plantillas de la cuenta de WhatsApp Business, con su estado. */
    List<Remota> listar();

    /**
     * {@code true} si {@link #listar()} no sale a la red (el fake): entonces la consola, que lee la
     * lista cada pocos segundos, puede ver el cambio de estado en la misma lectura.
     */
    default boolean lecturaLocal() {
        return false;
    }

    /**
     * @param categoria UTILITY o MARKETING
     * @param ejemplos  un valor de ejemplo por variable, en orden
     * @param botones   textos de respuesta rápida
     */
    record Solicitud(String nombre, String idioma, String categoria, String cuerpo, List<String> ejemplos,
                     List<String> botones) {
    }

    /** @param estado PENDING, APPROVED, REJECTED… */
    record Creada(String metaId, String estado) {
    }

    /**
     * @param cabecera formato del HEADER (IMAGE, TEXT…) o {@code null}
     * @param botones  textos de los botones, en orden
     */
    record Remota(String metaId, String nombre, String idioma, String categoria, String estado, String motivo,
                  String cuerpo, List<String> botones, String cabecera) {
    }

    /** Meta contestó, y fue que no: el {@code detail} explica por qué, con sus palabras. */
    class PlantillaRechazadaPorMetaException extends RuntimeException {
        public PlantillaRechazadaPorMetaException(String mensaje) {
            super(mensaje);
        }
    }

    class MetaNoDisponibleException extends RuntimeException {
        public MetaNoDisponibleException(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }
}
