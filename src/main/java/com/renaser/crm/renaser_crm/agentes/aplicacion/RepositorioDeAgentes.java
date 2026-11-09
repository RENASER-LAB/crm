package com.renaser.crm.renaser_crm.agentes.aplicacion;

import com.renaser.crm.renaser_crm.agentes.dominio.EstadoTarea;
import com.renaser.crm.renaser_crm.agentes.dominio.ResultadoValidacion;
import com.renaser.crm.renaser_crm.agentes.dominio.Tarea;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lo que los casos de uso necesitan guardar y leer de las tablas de agentes. La implementa {@code infraestructura} con SQL. */
public interface RepositorioDeAgentes {

    record Creada(Tarea tarea, boolean nueva) {
    }

    // ------------------------------------------------------------------ tareas

    Optional<Tarea> tarea(UUID id);

    Optional<Tarea> tareaPorClave(String alcanceTipo, UUID alcanceId, LocalDate desde);

    /** Inserta la tarea; si otro pedido ganó la carrera por la misma clave, devuelve la que ya estaba. */
    Creada crearTarea(Tarea nueva);

    List<Tarea> tareasDelAlcance(String alcanceTipo, UUID alcanceId);

    /** La pendiente más vieja: la cola es de una a la vez. */
    Optional<Tarea> siguientePendiente();

    /** {@code PENDIENTE → EN_CURSO} y un intento más. Falso si otro la tomó antes. */
    boolean reclamar(UUID id, Instant ahora);

    /** Pasa {@code desde → hacia} con su motivo. Falso si la tarea ya no estaba en {@code desde}. */
    boolean cambiarEstado(UUID id, EstadoTarea desde, EstadoTarea hacia, String motivo, Instant ahora);

    /** Vuelve a {@code PENDIENTE} desde un estado final. Falso si la tarea sigue en proceso. */
    boolean reencolar(UUID id, boolean regenerar, Instant ahora);

    /** Las {@code EN_CURSO} sin movimiento desde {@code antes}. */
    List<Tarea> enCursoDesde(Instant antes);

    // ------------------------------------------------------------------ contexto y propuestas

    void guardarContexto(UUID id, UUID tareaId, String contenido, String huella, String versionInstrucciones, Instant ahora);

    /** La huella del contexto con el que se hizo la última propuesta de la tarea. */
    Optional<String> huellaDeLaUltimaPropuesta(UUID tareaId);

    record NuevaPropuesta(UUID id, UUID tareaId, UUID contextoId, String texto, String proveedor, String modelo,
                          String esfuerzo, Integer tokensEntrada, Integer tokensSalida, BigDecimal costoUsd,
                          Instant creadaEn) {
    }

    void guardarPropuesta(NuevaPropuesta propuesta);

    void guardarValidacion(UUID id, UUID propuestaId, ResultadoValidacion resultado, String regla, String detalle,
                           Instant ahora);

    void guardarDecision(UUID id, UUID propuestaId, String quien, String accion, String textoFinal, String huella,
                         Instant ahora);

    /** USD gastados en propuestas creadas desde {@code desde}. */
    BigDecimal gastoDesde(Instant desde);

    // ------------------------------------------------------------------ lectura

    Optional<ReporteVista> reporte(UUID tareaId);

    List<ReporteVista> reportesDelAlcance(String alcanceTipo, UUID alcanceId);

    Optional<ReporteVista.PropuestaVista> propuesta(UUID propuestaId);
}
