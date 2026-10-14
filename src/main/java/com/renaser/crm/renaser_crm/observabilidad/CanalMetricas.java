package com.renaser.crm.renaser_crm.observabilidad;

import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Métricas del canal sobre Micrometer, que ya viene con Actuator.
 *
 * <p>Deliberadamente corto: contadores de lo que importa responder a las 19:00 del día 2
 * («¿cuántos salieron?», «¿cuántos suprimió el gate?»). No es una
 * plataforma de observabilidad; los logs estructurados siguen siendo la fuente principal.
 */
@Component
public class CanalMetricas {

    private final MeterRegistry registro;

    public CanalMetricas(MeterRegistry registro) {
        this.registro = registro;
    }

    public void recibido() {
        registro.counter("whatsapp.inbound", "resultado", "recibido").increment();
    }

    public void duplicado() {
        registro.counter("whatsapp.inbound", "resultado", "duplicado").increment();
    }

    public void procesado() {
        registro.counter("whatsapp.inbound", "resultado", "procesado").increment();
    }

    public void firmaInvalida() {
        registro.counter("whatsapp.inbound", "resultado", "firma_invalida").increment();
    }

    public void enviado(OrigenEnvio origen) {
        registro.counter("whatsapp.outbound", "resultado", "enviado", "origen", origen.name()).increment();
    }

    public void fallido(OrigenEnvio origen) {
        registro.counter("whatsapp.outbound", "resultado", "fallido", "origen", origen.name()).increment();
    }

    public void noEnviado(Decision.Resultado decision) {
        registro.counter("whatsapp.outbound", "resultado", decision.name().toLowerCase()).increment();
    }

    public void envioTardio() {
        registro.counter("scheduling.envio", "tipo", "tardio").increment();
    }
}
