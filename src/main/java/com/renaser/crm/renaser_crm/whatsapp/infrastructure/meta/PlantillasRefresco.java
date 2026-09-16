package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import org.springframework.scheduling.annotation.Scheduled;

/**
 * Dispara {@link SincronizadorPlantillas} al arrancar y cada cierto tiempo.
 *
 * <p>Está separado del sincronizador <b>a propósito</b>: {@code sincronizar()} es
 * {@code @Transactional}, y llamarlo desde un método de su propia clase no pasa por el proxy de
 * Spring, así que la transacción no existiría y los cambios sobre entidades gestionadas no se
 * guardarían. Es el mismo motivo por el que {@code InboxProcesador} e {@code InboxTransaccion}
 * son dos clases.
 *
 * <p>El primer disparo es inmediato: interesa que la tabla esté poblada antes de que el worker
 * de la agenda intente el primer envío. Los siguientes existen porque Meta puede pausar o
 * revocar una plantilla ya aprobada sin avisar.
 */
public class PlantillasRefresco {

    private final SincronizadorPlantillas sincronizador;

    public PlantillasRefresco(SincronizadorPlantillas sincronizador) {
        this.sincronizador = sincronizador;
    }

    @Scheduled(fixedDelayString = "${renaser.canal.meta.plantillas-refresco-ms}", initialDelay = 0)
    public void refrescar() {
        sincronizador.sincronizar();
    }
}
