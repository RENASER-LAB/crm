package com.renaser.crm.renaser_crm.tablero.aplicacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el tablero necesita de {@code anuncio_gasto} y de las cuentas de anuncios. Lo implementa {@code infraestructura.GastoJdbc}. */
public interface RepositorioDeGasto {

    record Cuenta(UUID id, String idExterno, UUID marcaId) {
    }

    /** Dónde cae un gasto leído de Meta: el código {@code (c:…)} del nombre del anuncio, de una campaña o de una variante. */
    record Destino(UUID marcaId, UUID campanaId, UUID varianteId) {
    }

    /** Crea o reemplaza el monto de {@code (campaña, anuncio, día, origen)}: el mismo pedido dos veces deja una sola fila. */
    void guardar(UUID marcaId, UUID campanaId, UUID varianteId, UUID cuentaId, LocalDate dia, BigDecimal monto, String moneda, String origen, String por,
                 Instant ahora);

    boolean hayManual(UUID campanaId, UUID varianteId, LocalDate dia);

    /** Quita la fila de Meta de ese día y anuncio (cuando alguien carga el dato a mano, el de Meta no se suma). */
    void quitarMeta(UUID campanaId, UUID varianteId, LocalDate dia);

    List<RepositorioDelTablero.Gasto> deLaCampana(UUID campanaId, LocalDate desde, LocalDate hasta);

    List<Cuenta> cuentasDeAnuncios();

    Optional<Destino> destinoDelCodigo(String codigo);
}
