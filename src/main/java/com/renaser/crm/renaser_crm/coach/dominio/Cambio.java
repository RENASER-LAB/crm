package com.renaser.crm.renaser_crm.coach.dominio;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Un cambio guardado del informe (spec 043, FR-19 a FR-21, FR-25): su antes y después exactos, la cifra que lo respalda, lo que dijo el Validador
 * y su ciclo {@code PENDIENTE → APLICADO → REVERTIDO} o {@code PENDIENTE → DESCARTADO}. {@code versionBase} es la versión vigente cuando se
 * generó; {@code versionCreada} y {@code versionPrevia} son lo que nació al aprobar y a lo que se vuelve al revertir.
 */
public record Cambio(UUID id, UUID informeId, int orden, String tipo, String objetivo, String titulo, String antes, String despues, String datoCifra,
                     BigDecimal datoValor, String resultadoEsperado, String validacion, String regla, String detalle, Estado estado,
                     Integer versionBase, Integer versionCreada, Integer versionPrevia, String decididoPor, Instant decididoEn,
                     String revertidoPor, Instant revertidoEn) {

    public enum Estado { PENDIENTE, APLICADO, DESCARTADO, REVERTIDO }

    public boolean bloqueado() {
        return "BLOQUEADO".equals(validacion);
    }
}
