package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.dominio.EstadoCaso;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Lo que los casos de uso del Seguimiento necesitan guardar y leer. Lo implementa {@code infraestructura} con SQL; no lleva
 * reglas de negocio. Los datos de otros módulos (interesados, eventos, pagos, cupos, bajas) se leen por SQL en la
 * implementación, como hacen {@code interesados} y {@code agentes}.
 */
public interface RepositorioDeSeguimiento {

    /**
     * Un interesado con todo lo que se necesita para calificarlo y decidir si entra.
     *
     * @param estado           el del interesado de la landing (OFRECIDO o INSCRITO son los que pueden seguir)
     * @param mensajeEnviadoEn cuándo salió el mensaje único de la spec 026; nulo si no salió
     * @param cuentaId         el número del bot por el que salió ese mensaje; nulo = el principal
     * @param respuesta        {@code SI}, {@code NO} o nulo si no contestó
     * @param bajaOSupresion   BAJA de algún asistente con ese teléfono o supresión global
     * @param pagoPendiente    tiene una orden de pago de ese evento sin pagar y ninguna pagada
     * @param cuposQueQuedan   nulo = sin límite
     * @param acceso           {@code PAGO} o {@code GRATIS}
     */
    record Candidato(UUID interesadoId, String telefono, String nombre, UUID eventoId, String eventoNombre, UUID marcaId,
                     String marcaNombre, String estado, String etapa, Instant ultimaActividad, String campanaCodigo,
                     Instant mensajeEnviadoEn, UUID cuentaId, String respuesta, boolean bajaOSupresion,
                     boolean pagoPendiente, boolean asistioAntes, Integer cuposQueQuedan, boolean cuentaQueConvierte,
                     String acceso, String consentimientoVersion, String consentimientoTexto,
                     Instant consentimientoEn) {
    }

    /** El evento tal como se lo dice a la persona: «S/ 30.00» y «sáb 15/11 18:00». Nulos si no tiene. */
    record EventoParaMensaje(UUID id, String nombre, String campanaCodigo, String precio, String dia) {
    }

    record PuntajeGuardado(UUID interesadoId, UUID marcaId, UUID eventoId, int base, String desglose, int ajuste,
                           String motivoAjuste, String etiquetas, String huella, String huellaLectura, Instant calculadoEn,
                           Instant leidoEn) {
    }

    /** El caso tal como está guardado. */
    record Caso(UUID interesadoId, EstadoCaso estado, String borrador, String modalidad, boolean verificarPago,
                UUID eventoOfrecidoId, String validacion, String regla, String detalle, String motivoBloqueo,
                String tomadoPor, Instant tomadoEn, String decididoPor, Instant decididoEn, String textoFinal,
                String huellaAprobada, String envioResultado, String envioMotivo, Instant envioEn, String envioId,
                Instant analisisPedidoEn, Instant analizadoEn) {

        public Caso con(EstadoCaso nuevo) {
            return new Caso(interesadoId, estado.pasarA(nuevo), borrador, modalidad, verificarPago, eventoOfrecidoId,
                    validacion, regla, detalle, motivoBloqueo, tomadoPor, tomadoEn, decididoPor, decididoEn, textoFinal,
                    huellaAprobada, envioResultado, envioMotivo, envioEn, envioId, analisisPedidoEn, analizadoEn);
        }
    }

    record Comentario(String autor, String texto, Instant creadoEn) {
    }

    /** Una fila de la bandeja: el caso con el interesado, su puntaje y lo que se muestra. */
    record Fila(UUID interesadoId, String nombre, String telefono, UUID marcaId, String marcaNombre, UUID eventoId,
                String eventoNombre, String acceso, String etapa, Instant ofrecidoEn, Instant ultimaActividad,
                PuntajeGuardado puntaje, Caso caso) {
    }

    /** Un rango del reporte de acierto. */
    record Rango(int desde, int hasta, long calificados, long inscritos, long pagaron, long asistieron) {
    }

    // ------------------------------------------------------------------ interesados

    /** Los interesados que pueden estar en seguimiento (OFRECIDO, o INSCRITO con el mensaje único ya enviado). */
    List<Candidato> candidatos();

    List<Candidato> candidatosDelTelefono(String telefono);

    Optional<Candidato> candidato(UUID interesadoId);

    Optional<EventoParaMensaje> eventoParaMensaje(UUID eventoId, String campanaCodigo, LocalDate hoy);

    /**
     * Los otros eventos publicados de la marca, con un día por delante, a los que esa persona todavía no se inscribió ni
     * se le ofrecieron (ni en el mensaje único ni en un seguimiento anterior).
     */
    List<EventoParaMensaje> otrosEventosOfrecibles(UUID marcaId, UUID eventoActual, String telefono, LocalDate hoy);

    /** El número del evento (orden 0); vacío = el principal. */
    Optional<UUID> cuentaDelEvento(UUID eventoId);

    Optional<String> telefonoDelAsistente(UUID asistenteId);

    // ------------------------------------------------------------------ puntajes y casos

    Optional<PuntajeGuardado> puntaje(UUID interesadoId);

    /** Crea o actualiza el puntaje base y su desglose; no toca lo que leyó la IA. */
    void guardarPuntajeBase(PuntajeGuardado puntaje);

    /** Lo que leyó la IA y su huella; el puntaje base no cambia. */
    void guardarLectura(UUID interesadoId, int ajuste, String motivoAjuste, String etiquetas, String huellaLectura,
                        Instant ahora);

    Optional<Caso> caso(UUID interesadoId);

    /** Crea el caso en {@code SIN_ANALISIS} si no existe; devuelve el que haya. */
    Caso asegurarCaso(UUID interesadoId, Instant ahora);

    /** Escribe todo el caso; quien llama ya validó la transición. */
    void guardarCaso(Caso caso, Instant ahora);

    /**
     * El candado del envío: marca el caso «enviando» solo si está en {@code BORRADOR} y nadie más lo está enviando (o ese
     * envío es más viejo que {@code vencidoAntes}). Un {@code UPDATE} condicional: de dos aprobaciones a la vez, gana una.
     */
    boolean reclamarEnvio(UUID interesadoId, Instant ahora, Instant vencidoAntes);

    /** Suelta el candado si sigue puesto (el envío terminó o falló antes de dejar su resultado). */
    void liberarEnvio(UUID interesadoId);

    /** Marca que hay una lectura pedida (botón o lectura diaria). */
    void pedirAnalisis(UUID interesadoId, Instant ahora, boolean manual);

    /** Hay tareas de agentes (reportes de la spec 028 y 032) esperando en la cola: tienen prioridad sobre el Seguimiento. */
    boolean hayTareasDeAgentesPendientes();

    /** Los que tienen una lectura pedida: primero las que pidió una persona («Analizar», «Recalcular») y luego la diaria; cada grupo, de la más antigua a la más nueva. */
    List<UUID> analisisPedidos(int lote);

    /** Los {@code n} de mayor puntaje base de cada marca, entre los que siguen sin decidir y con puntaje. */
    List<UUID> topPorMarca(int n);

    /** La bandeja de una marca (y, opcionalmente, de un evento), del mayor puntaje al menor. */
    List<Fila> listar(UUID marcaId, UUID eventoId, EstadoCaso estado);

    Optional<Fila> fila(UUID interesadoId);

    // ------------------------------------------------------------------ comentarios, costos y resultados

    void guardarComentario(UUID interesadoId, String autor, String texto, Instant ahora);

    List<Comentario> comentarios(UUID interesadoId);

    void guardarCostoDeLectura(UUID interesadoId, String proveedor, String modelo, Integer tokensEntrada,
                               Integer tokensSalida, BigDecimal costoUsd, String validacion, String regla, Instant ahora);

    /** Lo gastado en IA desde {@code desde}: reportes de agentes y lecturas de seguimiento. */
    BigDecimal gastoDesde(Instant desde);

    /** Anota el resultado real de los que se inscribieron, pagaron o asistieron; devuelve cuántos cambió. */
    int registrarResultados(Instant ahora);

    List<Rango> acierto(UUID marcaId);
}
