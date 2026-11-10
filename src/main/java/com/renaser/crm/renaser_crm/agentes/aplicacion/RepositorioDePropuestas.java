package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.agentes.dominio.TipoDePropuesta;
import com.renaser.crm.renaser_crm.agentes.dominio.Veredicto;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto.ResultadoPrevio;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que los casos de uso de propuestas de mejora guardan y leen (V61). La implementa {@code infraestructura} con SQL. */
public interface RepositorioDePropuestas {

    record Nueva(UUID id, UUID tareaId, UUID propuestaId, UUID marcaId, String tipo, String cambio, String datoCifra,
                 BigDecimal datoValor, String cifraObjetivo, String resultadoEsperado, boolean pocaEvidencia,
                 ResultadoValidacion validacion, String regla, String detalle, Instant ahora) {
    }

    /** Una fila del acierto por tipo: el último veredicto de cada propuesta hecha. */
    record AciertoPorTipo(TipoDePropuesta tipo, int medidas, int funcionaron, int noFuncionaron, int sinEvidencia,
                          BigDecimal aciertoPct) {
    }

    void guardar(Nueva nueva);

    /** Las pendientes de la tarea pasan a descartadas (las reemplaza un reporte nuevo). Devuelve cuántas. */
    int descartarPendientesDeLaTarea(UUID tareaId, String quien, Instant ahora);

    Optional<PropuestaDeMejoraVista> propuesta(UUID id);

    /** De la más reciente a la más antigua; {@code estado} nulo = todas. */
    List<PropuestaDeMejoraVista> deLaMarca(UUID marcaId, EstadoDePropuesta estado);

    /** Las {@code HECHA}: las que se miden. */
    List<PropuestaDeMejoraVista> hechas();

    /** El JSON del contexto con el que se hizo la propuesta (lo que se le mandó a la IA). */
    Optional<String> contextoDe(UUID id);

    /** Solo si sigue {@code PENDIENTE}. */
    boolean editar(UUID id, String cambio, String resultadoEsperado, ResultadoValidacion validacion, String regla,
                   String detalle, boolean pocaEvidencia, Instant ahora);

    /** {@code PENDIENTE → APROBADA}. Falso si ya no estaba pendiente. */
    boolean aprobar(UUID id, String quien, String responsable, LocalDate fechaLimite, Instant ahora);

    /** {@code PENDIENTE → DESCARTADA}. Falso si ya no estaba pendiente. */
    boolean descartar(UUID id, String quien, Instant ahora);

    /** Solo si sigue {@code APROBADA}. */
    boolean cambiarTarea(UUID id, String responsable, LocalDate fechaLimite, Instant ahora);

    /**
     * {@code APROBADA → HECHA}: desde {@code ahora} corre la medición y se guarda la línea base (D-07): la cifra objetivo en
     * las 2 semanas anteriores a este momento.
     */
    boolean marcarHecha(UUID id, BigDecimal lineaBase, LocalDate baseDesde, LocalDate baseHasta, Instant ahora);

    /** Falso si ya había un resultado para ese plazo (la medición es idempotente). */
    boolean guardarResultado(UUID id, UUID mejoraId, int plazoDias, LocalDate medidoEl, Veredicto veredicto,
                             BigDecimal valorAntes, BigDecimal valorDespues, BigDecimal mejoraPct, Instant ahora);

    /** Lo último que se midió de las propuestas de la marca, de lo más nuevo a lo más viejo (una fila por propuesta). */
    List<ResultadoPrevio> resultadosPrevios(UUID marcaId, int limite);

    /** Los tres tipos, con ceros si no hay nada medido. */
    List<AciertoPorTipo> aciertoPorTipo(UUID marcaId);
}
