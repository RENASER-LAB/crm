package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.coach.dominio.Cambio;
import com.renaser.crm.renaser_crm.coach.dominio.Informe;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que el coach necesita de {@code coach_informe}, {@code coach_cambio} y {@code coach_marca}. Lo implementa {@code infraestructura.CoachJdbc}. */
public interface RepositorioDelCoach {

    record Interruptores(boolean califica, boolean informe) {
    }

    /** Lo que quedó tras llamar al modelo (o por qué no se llamó). */
    record Resultado(Informe.Estado estado, String motivo, String resumen, String proveedor, String modelo, Integer tokensEntrada, Integer tokensSalida,
                     BigDecimal costoUsd) {
    }

    Interruptores interruptores(UUID marcaId);

    void guardarInterruptores(UUID marcaId, Interruptores valores, String actor, Instant ahora);

    /** Las marcas con el informe encendido. */
    List<UUID> marcasConInforme();

    Optional<Informe> informe(UUID id);

    /** Los más nuevos primero, con sus cambios. {@code marcaId} nulo = todas. */
    List<Informe> informes(UUID marcaId, int limite);

    Optional<Informe> informeDeLaSemana(UUID marcaId, LocalDate desde);

    /** Falso si ya había uno con la misma marca, semana y huella (otro pedido ganó la carrera). */
    boolean insertarInforme(Informe informe);

    /** Guarda las cifras armadas y su huella. Si otro informe de la semana ya tiene esa huella, conserva la anterior (la clave es única). */
    void guardarContexto(UUID id, String contexto, String huella, Instant ahora);

    Optional<Informe> siguientePendiente();

    boolean reclamar(UUID id, Instant ahora);

    /** Da por interrumpidos (FALLIDO) los informes EN_CURSO sin movimiento desde {@code antes}. */
    int cerrarInterrumpidos(Instant antes, String motivo, Instant ahora);

    void guardarResultado(UUID id, Resultado resultado, Instant ahora);

    void insertarCambio(Cambio cambio);

    Optional<Cambio> cambio(UUID id);

    /** {@code PENDIENTE → APLICADO}. Falso si ya no estaba pendiente. */
    boolean marcarAplicado(UUID id, Integer versionCreada, Integer versionPrevia, String objetivo, String por, Instant ahora);

    /** {@code PENDIENTE → DESCARTADO}. Falso si ya no estaba pendiente. */
    boolean marcarDescartado(UUID id, String por, Instant ahora);

    /** {@code APLICADO → REVERTIDO}. Falso si ya no estaba aplicado. */
    boolean marcarRevertido(UUID id, String por, Instant ahora);

    /** Los últimos cambios ya aplicados (o revertidos) de la marca, para contarle al modelo cómo les fue a los anteriores. */
    List<Cambio> cambiosDecididos(UUID marcaId, int limite);

    /** Los informes de {@code ids} que nadie abrió todavía. */
    java.util.Set<UUID> sinVer(java.util.Collection<UUID> ids);

    void marcarVisto(UUID id, Instant ahora);

    java.util.Map<UUID, String> nombresDeMarcas(java.util.Collection<UUID> ids);

    /** Lo gastado por informes desde {@code desde}, en USD. */
    BigDecimal gastoDesde(Instant desde);
}
