package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Configuración de un evento leída del vault. Todos los offsets van en <b>minutos</b>.
 *
 * <p>§2.4 congela {@code EventConfig{dias[], recordatoriosMin[], qrMin, encuestaPostMin,
 * topeMensajesDia, plantillas{}}}; se añaden los campos de identidad y
 * {@code cierreRegistroMin} porque están en {@code contracts/vault-schema.md} y el intake los
 * necesita. Es un superconjunto: nada de lo congelado cambió de nombre ni de tipo.
 *
 * @param recordatoriosMin minutos antes del inicio del día en que se recuerda (ej. {@code [120, 60]})
 * @param qrMin            minutos antes del inicio en que se manda el QR
 * @param encuestaPostMin  minutos después del fin en que se manda la encuesta
 * @param cierreRegistroMin minutos antes del inicio en que se cierra el registro de ese día
 * @param recordarSinConfirmar recordatorios, ubicación y encuesta también para quien tiene entrada y no confirmó
 */
public record EventConfig(String slug, String nombre, String sede, Double lat, Double lng,
                          List<DiaConfig> dias, List<Integer> recordatoriosMin, int qrMin,
                          int encuestaPostMin, int topeMensajesDia, int cierreRegistroMin,
                          PlantillasEvento plantillas, boolean recordarSinConfirmar) {

    /** Sin la opción de recordar a quien no confirmó: la forma de antes (y la del vault). */
    public EventConfig(String slug, String nombre, String sede, Double lat, Double lng,
                       List<DiaConfig> dias, List<Integer> recordatoriosMin, int qrMin,
                       int encuestaPostMin, int topeMensajesDia, int cierreRegistroMin,
                       PlantillasEvento plantillas) {
        this(slug, nombre, sede, lat, lng, dias, recordatoriosMin, qrMin, encuestaPostMin, topeMensajesDia,
                cierreRegistroMin, plantillas, false);
    }

    public EventConfig {
        dias = dias == null ? List.of() : List.copyOf(dias);
        recordatoriosMin = recordatoriosMin == null ? List.of() : List.copyOf(recordatoriosMin);
        plantillas = plantillas == null ? PlantillasEvento.porDefecto() : plantillas;
    }
}
