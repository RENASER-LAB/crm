package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Clock;
import java.util.UUID;

import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.AnalisisProperties;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * «Actualizar ahora» (FR-007): abre una lectura y la deja corriendo en segundo plano. Dos veces seguidas corre una sola: la
 * segunda dice que ya hay una en curso ({@code 409 lectura_en_curso}). Con el módulo apagado no hace nada: ninguna consulta
 * a Meta (FR-003).
 */
@Service
public class LanzarLectura {

    private final AnalisisProperties propiedades;
    private final RegistroDeLecturas lecturas;
    private final LeerCuentas leer;
    private final Clock reloj;
    private final TaskExecutor ejecutor;

    public LanzarLectura(AnalisisProperties propiedades, RegistroDeLecturas lecturas, LeerCuentas leer, Clock reloj) {
        this.propiedades = propiedades;
        this.lecturas = lecturas;
        this.leer = leer;
        this.reloj = reloj;
        SimpleAsyncTaskExecutor hilos = new SimpleAsyncTaskExecutor("analisis-lectura-");
        hilos.setVirtualThreads(true);
        this.ejecutor = hilos;
    }

    /** @return el id de la lectura abierta */
    public UUID lanzar() {
        if (!propiedades.habilitado()) throw new RecursoNoEncontradoException("El análisis de contenido está apagado.");
        UUID id = lecturas.iniciar(Origen.A_PEDIDO, reloj.instant()).orElseThrow(() ->
                new RechazoConCodigoException(409, "lectura_en_curso", "Ya hay una lectura en curso."));
        Runnable trabajo = () -> leer.leer(id, false);
        if (propiedades.asincrono()) {
            ejecutor.execute(trabajo);
        } else {
            trabajo.run();
        }
        return id;
    }
}
