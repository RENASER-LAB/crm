package com.renaser.crm.renaser_crm.tablero.aplicacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * La lectura del gasto de una cuenta de anuncios en la Marketing API de Meta (spec 043, FR-31, A-03): lista y <b>apagada</b> hasta que Ricardo la
 * encienda con el permiso {@code ads_read} probado. <b>Nunca lanza</b>: un fallo es {@link Resultado#noDisponible(String)} con un motivo cerrado.
 */
public interface LecturaDeGastoMeta {

    record Fila(String nombreAnuncio, LocalDate dia, BigDecimal monto, String moneda) {
    }

    /** @param motivo {@code limite_de_uso}, {@code permiso}, {@code sin_token}, {@code salida_invalida} o {@code error} */
    record Resultado(boolean disponible, String motivo, List<Fila> filas) {
        public Resultado {
            filas = filas == null ? List.of() : List.copyOf(filas);
        }

        public static Resultado noDisponible(String motivo) {
            return new Resultado(false, motivo, List.of());
        }
    }

    Resultado leer(String idExternoCuenta, LocalDate desde, LocalDate hasta);
}
