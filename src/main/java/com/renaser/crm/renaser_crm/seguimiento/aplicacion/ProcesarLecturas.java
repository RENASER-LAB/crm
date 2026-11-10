package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Procesa <b>una</b> lectura pedida de la cola (spec 031, D-06: una tarea a la vez). Si la lectura falla, se cierra el pedido
 * para no repetirla en bucle: el interesado queda con su puntaje base.
 */
@Service
public class ProcesarLecturas {

    private static final Logger log = LoggerFactory.getLogger(ProcesarLecturas.class);

    private final RepositorioDeSeguimiento repositorio;
    private final AnalizarInteresado analizar;

    public ProcesarLecturas(RepositorioDeSeguimiento repositorio, AnalizarInteresado analizar) {
        this.repositorio = repositorio;
        this.analizar = analizar;
    }

    /** @return falso si no había ninguna lectura pedida */
    public boolean procesarSiguiente() {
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
