package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Alta o edición de un evento. En la edición se ignoran {@code slug} y {@code dias}: el slug está en
 * enlaces ya repartidos y los días tienen sus propias rutas.
 *
 * <p>{@code inscripcionWhatsapp} ausente deja lo que había: una consola vieja (en caché de la PWA) que no
 * conoce el campo no puede apagarla sin querer, ni recibir un 400 al guardar.
 */
public record EventoGuardar(String slug, @NotBlank String nombre, String descripcion, boolean publicado,
                            @Valid Lugar lugar, @NotNull @Valid Mensajeria mensajeria,
                            List<Info> info, @Valid List<DiaGuardar> dias, Boolean inscripcionWhatsapp) {

    public record Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
    }

    public record Mensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                             int topeMensajesDia, int cierreRegistroMin) {
    }

    public record Info(@NotBlank String tipo, String texto) {
    }
}
