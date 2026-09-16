package com.renaser.crm.renaser_crm.api.dto;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.dto.ModoCheckin;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * {@code AsistenteDetalle} del OpenAPI ({@code allOf} de {@code AsistenteResumen} + historial),
 * aplanado: JSON idéntico.
 */
public record AsistenteDetalle(UUID id, String nombre, String telefono,
                               String telefonoEnmascarado, Estado estado,
                               List<LocalDate> dias, Instant ultimoContacto, List<Envio> envios,
                               List<EscaneoResumen> escaneos) {

    /** Programación de P1 ({@code envio_programado}), en solo lectura. */
    public record Envio(String plantilla, Instant sendAt, String estado) {
    }

    public record EscaneoResumen(UUID diaEventoId, Instant escaneadoEn, ModoCheckin modo) {
    }
}
