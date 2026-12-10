package com.renaser.crm.renaser_crm.shared.ports;

import java.util.Map;
import java.util.UUID;

/**
 * Pedirle al bot que mande una plantilla a una persona de una difusión (specs/046, {@code POST /v1/difusion}). El CRM
 * decide a quién, por qué número y con qué permiso; el bot comprueba la baja, el calendario de contacto y la evidencia del
 * permiso, y decide si sale la plantilla, nada, o si se reintenta después. Lo implementa {@code conversationclient}. La
 * respuesta y el error son los mismos de {@link InteresAlBot}: el bot contesta igual.
 */
public interface DifusionAlBot {

    /** El bot no contestó (red, tiempo, 5xx, 429) o no acepta la credencial: se reintenta con la misma clave. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }

    /** La plantilla aprobada con sus variables {@code "1"}, {@code "2"}…, ya llenas para esa persona. */
    record Plantilla(String nombre, String idioma, Map<String, String> variables) {
    }

    /**
     * El permiso de esa persona, con la evidencia que el bot guarda como autorización de campaña.
     *
     * @param origen      {@code IMPORTADO_ACEPTO} o {@code INSCRITO_EVENTO}
     * @param aceptadoEn  ISO-8601 en UTC
     * @param evidencia   texto por clave: archivo y fila, o el asistente
     */
    record Consentimiento(String origen, String texto, String version, String aceptadoEn, Map<String, String> evidencia) {
    }

    /**
     * @param cuentaId        la cuenta del bot (el número) por la que sale; nula = el principal
     * @param interlocutor    el celular solo con dígitos y código de país, como lo conoce el bot
     * @param difusionEnvioId es también la {@code Idempotency-Key}
     * @param categoria       la categoría de Meta de la plantilla ({@code MARKETING}, {@code UTILITY} o
     *                        {@code AUTHENTICATION}); nula si no se conoce
     */
    record Solicitud(UUID cuentaId, String interlocutor, String nombre, UUID difusionEnvioId, Plantilla plantilla,
                     Consentimiento consentimiento, String categoria) {
    }

    /** @throws NoDisponible si el bot no contestó algo utilizable */
    InteresAlBot.Respuesta pedir(Solicitud solicitud);
}
