package com.renaser.crm.renaser_crm.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Todo lo que la pantalla de un evento muestra y edita. */
public record EventoDetalle(UUID id, String slug, String nombre, String descripcion, boolean publicado,
                            Lugar lugar, List<Dia> dias, Mensajeria mensajeria, List<Info> info,
                            Plantillas plantillas, String enlaceRegistro, boolean inscripcionWhatsapp) {

    public record Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
    }

    public record Dia(UUID id, LocalDate fecha,
                      @JsonFormat(pattern = "HH:mm") LocalTime inicio,
                      @JsonFormat(pattern = "HH:mm") LocalTime fin,
                      long inscritos) {
    }

    /** @param origen de dónde sale hoy: {@code CRM}, {@code VAULT} o {@code DEFECTO} */
    public record Mensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                             int topeMensajesDia, int cierreRegistroMin, String origen) {
    }

    public record Info(String tipo, String texto) {
    }

    public record Plantillas(String confirmacion, String recordatorio, String ubicacion, String qr,
                             String encuesta) {
    }
}
