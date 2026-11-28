package com.renaser.crm.renaser_crm.shared.ports;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Las lecciones que le tocan a una persona al confirmarse su inscripción (spec 044, G5): las de la campaña de donde vino, y solo si la
 * campaña las tiene encendidas. Lo implementa {@code leccion}; lo usa {@code scheduling}. Vacío = ninguna: todo sigue como antes.
 * El texto de cada paso ya viene armado: la redacción que le toca a esta persona (estable) y la pregunta al final.
 */
public interface LeccionesDe {

    Optional<Plan> para(UUID asistenteId, UUID eventoId);

    /** Una lección concreta de la campaña de la persona (para enviarla cuando despierta su fila). */
    Optional<Paso> paso(UUID asistenteId, UUID eventoId, int orden);

    record Plan(UUID campanaId, List<Paso> pasos) {
    }

    /**
     * @param tipo       {@code LECCION} o {@code PEDIDO_RESUMEN}
     * @param tipoPieza  {@code IMAGEN}, {@code VIDEO}, {@code DOCUMENTO} o {@code AUDIO}; {@code null} = solo texto
     * @param plantillaRespaldo para la ventana cerrada; {@code null} = no sale fuera de la ventana
     */
    record Paso(int orden, int diasDespues, LocalTime hora, String tipo, String texto, String tipoPieza, String archivoClave,
                String archivoNombre, String archivoMime, String plantillaRespaldo) {
        /** La pregunta de cierre: el último párrafo del texto (la agenda la arma siempre al final). */
        public String pregunta() {
            int corte = texto.lastIndexOf("\n\n");
            return corte < 0 ? texto : texto.substring(corte + 2);
        }

        public boolean esAudio() {
            return "AUDIO".equals(tipoPieza);
        }
    }

    LeccionesDe NINGUNA = new LeccionesDe() {
        @Override
        public Optional<Plan> para(UUID asistenteId, UUID eventoId) {
            return Optional.empty();
        }

        @Override
        public Optional<Paso> paso(UUID asistenteId, UUID eventoId, int orden) {
            return Optional.empty();
        }
    };
}
