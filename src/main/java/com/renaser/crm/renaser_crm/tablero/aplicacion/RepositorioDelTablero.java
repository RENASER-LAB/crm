package com.renaser.crm.renaser_crm.tablero.aplicacion;

import com.renaser.crm.renaser_crm.tablero.dominio.Cifras;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el tablero lee del resto de las tablas (solo lecturas) y del gasto. Lo implementa {@code infraestructura.TableroJdbc}. */
public interface RepositorioDelTablero {

    record Campana(UUID id, String nombre, String codigo) {
    }

    record Anuncio(UUID id, UUID campanaId, String nombre, String codigo) {
    }

    /** Una persona que llegó por la campaña; {@code varianteId} es el anuncio por el que llegó (nulo si fue por el enlace general). */
    record Lead(String telefono, UUID varianteId) {
    }

    /** Lo gastado en un día: {@code varianteId} nulo es gasto de toda la campaña. */
    record Gasto(UUID varianteId, LocalDate dia, BigDecimal monto, String origen) {
    }

    /** El contexto de una campaña: su evento y su marca. */
    record Contexto(UUID campanaId, UUID eventoId, UUID marcaId) {
    }

    List<Campana> campanas(UUID marcaId);

    List<Anuncio> anuncios(UUID campanaId);

    Optional<Contexto> contexto(UUID campanaId);

    List<Lead> leads(UUID campanaId, Instant desde, Instant hasta);

    Cifras.Hechos hechos(Contexto contexto, Instant desde, Instant hasta);

    List<Gasto> gasto(UUID campanaId, LocalDate desde, LocalDate hasta);
}
