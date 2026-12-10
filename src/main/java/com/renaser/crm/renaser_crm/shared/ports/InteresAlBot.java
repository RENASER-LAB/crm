package com.renaser.crm.renaser_crm.shared.ports;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pedirle al bot el mensaje de interés para quien dejó sus datos en la landing y no se registró (specs/026,
 * {@code POST /v1/interes}). El CRM decide a qué eventos y por qué número; el bot decide si sale plantilla, mensaje normal
 * o nada, y lo envía. Lo implementa {@code conversationclient}.
 */
public interface InteresAlBot {

    /** El bot no contestó (red, tiempo, 5xx, 429) o no acepta la credencial: se reintenta con la misma clave. */
    final class NoDisponible extends RuntimeException {
        public NoDisponible(String motivo) {
            super(motivo);
        }
    }

    /**
     * Un evento del mensaje.
     *
     * @param dia    como lo lee la persona («sáb 15/11 18:00»); nulo si el evento no tiene un día que decir
     * @param precio «S/ 30.00»; nulo si el evento es gratuito
     * @param etapa  {@code DATOS} o {@code DIA}
     */
    record EventoOfrecido(UUID eventoId, String campanaCodigo, String nombre, String dia, String precio, String etapa) {
    }

    /** La plantilla de marketing con sus variables {@code "1"}, {@code "2"} y, en la del día, {@code "3"}. */
    record Plantilla(String nombre, String idioma, Map<String, String> variables) {
    }

    /**
     * @param consentimiento el que aceptó la persona al dejar sus datos (el más reciente si el mensaje junta varios eventos)
     * @param cuentaId        la cuenta del bot (el número) por la que sale; nula = el principal
     * @param interlocutor    el celular solo con dígitos y código de país, como lo conoce el bot
     * @param interesMensajeId es también la {@code Idempotency-Key}
     */
    record Solicitud(UUID cuentaId, String interlocutor, String nombre, UUID interesMensajeId,
                     List<EventoOfrecido> eventos, Plantilla plantilla, String textoNormal,
                     ConsentimientoAceptado consentimiento) {
    }

    /**
     * La autorización que cita el bot: versión y texto exactos, cuándo se aceptó (ISO-8601 con zona) y desde dónde.
     *
     * @param evidencia texto por clave (archivo y fila, o el asistente) para los orígenes de la difusión
     *                  ({@code IMPORTADO_ACEPTO}, {@code INSCRITO_EVENTO}); vacío en los demás
     */
    record ConsentimientoAceptado(String version, String texto, String aceptadoEn, String origen,
                                  Map<String, String> evidencia) {

        public ConsentimientoAceptado {
            evidencia = evidencia == null ? Map.of() : Map.copyOf(evidencia);
        }

        public ConsentimientoAceptado(String version, String texto, String aceptadoEn, String origen) {
            this(version, texto, aceptadoEn, origen, Map.of());
        }
    }

    enum Resultado { PLANTILLA, MENSAJE, OMITIDO_YA_CONVERSA, SUPRIMIDO, RECHAZADO }

    /**
     * @param retryAfter solo en un {@code RECHAZADO} por el calendario de contacto ({@code motivo calendario_…}): cuándo
     *                   vuelve a poderse; no es un rechazo definitivo
     */
    record Respuesta(Resultado resultado, String motivo, String envioId, Instant retryAfter) {

        public Respuesta(Resultado resultado, String motivo, String envioId) {
            this(resultado, motivo, envioId, null);
        }

        /** Fuera de horario o sobre el tope: se reprograma con el mismo id, no se da por perdido. */
        public boolean esReprogramable() {
            return resultado == Resultado.RECHAZADO && motivo != null && motivo.startsWith("calendario_");
        }
    }

    /** @throws NoDisponible si el bot no contestó algo utilizable */
    Respuesta pedir(Solicitud solicitud);
}
