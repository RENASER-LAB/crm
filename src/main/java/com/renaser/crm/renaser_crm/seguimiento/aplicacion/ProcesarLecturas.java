package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Procesa <b>una</b> lectura pedida de la cola (spec 031, D-06: una tarea a la vez). Si la lectura falla, se cierra el pedido
 * para no repetirla en bucle: el interesado queda con su puntaje base.
 *
 * <p><b>Prioridad (D-15):</b> una tarea que una persona pidió desde la consola (un reporte de la spec 028 o 032 en
 * {@code agente_tarea}) va antes que el Seguimiento automático. Este orquestador comparte el candado con la cola de
 * agentes; en su vuelta cede el turno mientras haya tareas de agentes pendientes (y los agentes estén encendidos, para no
 * esperar a una cola que nadie procesa). Entre los pedidos de Seguimiento, el de «Analizar» o «Recalcular» va antes que la
 * lectura diaria. El tope de gasto y la caché por huella siguen en {@link AnalizarInteresado}.
 */
@Service
public class ProcesarLecturas {

    private static final Logger log = LoggerFactory.getLogger(ProcesarLecturas.class);

    private final RepositorioDeSeguimiento repositorio;
    private final AnalizarInteresado analizar;

    private final boolean agentesEncendidos;

    public ProcesarLecturas(RepositorioDeSeguimiento repositorio, AnalizarInteresado analizar,
                            @org.springframework.beans.factory.annotation.Value("${renaser.agentes.habilitado:false}") boolean agentesEncendidos) {
        this.repositorio = repositorio;
        this.analizar = analizar;
        this.agentesEncendidos = agentesEncendidos;
    }

    /** @return falso si no había ninguna lectura pedida */
    public boolean procesarSiguiente() {
        if (agentesEncendidos && repositorio.hayTareasDeAgentesPendientes()) {
            return false; // D-15: primero lo que pidió una persona en la cola de agentes
        }
        List<UUID> pedidos = repositorio.analisisPedidos(1);
        if (pedidos.isEmpty()) {
            return false;
        }
        UUID id = pedidos.get(0);
        try {
            analizar.analizar(id);
        } catch (RuntimeException e) {
            log.warn("seguimiento.lectura_error id={} tipo={}", id, e.getClass().getSimpleName());
            repositorio.caso(id).ifPresent(c -> repositorio.guardarCaso(new RepositorioDeSeguimiento.Caso(c.interesadoId(),
                    c.estado(), c.borrador(), c.modalidad(), c.verificarPago(), c.eventoOfrecidoId(), c.validacion(), c.regla(),
                    c.detalle(), c.motivoBloqueo(), c.tomadoPor(), c.tomadoEn(), c.decididoPor(), c.decididoEn(), c.textoFinal(),
                    c.huellaAprobada(), c.envioResultado(), c.envioMotivo(), c.envioEn(), c.envioId(), null, c.analizadoEn()),
                    java.time.Instant.now()));
        }
        return true;
    }
}
