package com.renaser.crm.renaser_crm.scheduling.application;

import java.util.Optional;
import java.util.OptionalInt;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.BienvenidaDe;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.MedioPorEnlace;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Envía un paso de la bienvenida (specs/019) cuando su fila de agenda despierta.
 *
 * <p>Lee la bienvenida <b>ahora</b>, no al programar: si el equipo la cambió, sale la de hoy; si quitó ese paso, queda
 * {@code SUPRIMIDO} con su motivo. Cómo sale (libre con la ventana abierta, plantilla de respaldo con la cerrada, reintento acotado)
 * lo resuelve {@link EnvioDePasoConRespaldo}, el mismo que usa la lección (spec 044).
 */
@Component
public class EnvioBienvenida {

    static final String SIN_PASO = "BIENVENIDA_SIN_PASO: la bienvenida cambió o se borró después de programarse";
    static final String ETIQUETA = "bienvenida";

    private final ObjectProvider<BienvenidaDe> bienvenidas;
    private final EnvioDePasoConRespaldo pasoConRespaldo;

    public EnvioBienvenida(ObjectProvider<BienvenidaDe> bienvenidas, EnvioDePasoConRespaldo pasoConRespaldo) {
        this.bienvenidas = bienvenidas;
        this.pasoConRespaldo = pasoConRespaldo;
    }

    public EnvioEjecutor.Resultado enviar(EnvioProgramadoEntity fila, MessagingContext contexto, EventConfig config) {
        OptionalInt posicion = AgendaBienvenida.posicion(fila.getPlantilla());
        BienvenidaDe fuente = bienvenidas.getIfAvailable();
        if (posicion.isEmpty() || fuente == null) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO, SIN_PASO, null);
        }
        Optional<BienvenidaDe.Paso> paso;
        try {
            paso = fuente.para(contexto.asistenteId(), contexto.evento().id())
                    .flatMap(plan -> plan.pasos().stream().filter(p -> p.posicion() == posicion.getAsInt()).findFirst());
        } catch (RuntimeException e) {
            return pasoConRespaldo.reintentar(fila, "bienvenida ilegible: " + e.getMessage());
        }
        if (paso.isEmpty()) {
            return new EnvioEjecutor.Resultado(EstadoEnvio.SUPRIMIDO, SIN_PASO, null);
        }
        BienvenidaDe.Paso p = paso.get();
        MedioPorEnlace medio;
        try {
            medio = pasoConRespaldo.medio(fila, p.tipo(), p.archivoClave(), p.archivoMime(), p.archivoNombre());
        } catch (RuntimeException e) {
            return pasoConRespaldo.reintentar(fila, "sin enlace para el archivo: " + e.getMessage());
        }
        return pasoConRespaldo.enviar(fila, contexto, config,
                new EnvioDePasoConRespaldo.Paso(ETIQUETA, p.posicion(), p.tipo(), p.texto(), medio, p.plantillaRespaldo()));
    }
}
