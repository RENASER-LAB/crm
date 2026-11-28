package com.renaser.crm.renaser_crm.coach.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** El informe semanal de una marca (spec 043, FR-17): las cifras que armó el CRM, lo que redactó el modelo y sus cambios. */
public record Informe(UUID id, UUID marcaId, LocalDate desde, LocalDate hasta, Estado estado, String motivo, String contexto, String huella,
                      String resumen, String proveedor, String modelo, Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd,
                      Instant creadoEn, Instant actualizadoEn, List<Cambio> cambios) {

    public enum Estado { PENDIENTE, EN_CURSO, LISTO, SIN_MODELO, FALLIDO, PAUSADO_POR_TOPE }

    public Informe conCambios(List<Cambio> lista) {
        return new Informe(id, marcaId, desde, hasta, estado, motivo, contexto, huella, resumen, proveedor, modelo, tokensEntrada, tokensSalida, costoUsd,
                creadoEn, actualizadoEn, lista);
    }
}
