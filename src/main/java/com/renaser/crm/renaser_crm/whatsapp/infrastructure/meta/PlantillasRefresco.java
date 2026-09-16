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

    // El prefijo es `renaser.meta`, no `renaser.canal.meta`: MetaProperties cuelga de la raiz
    // aunque conceptualmente sea parte del canal. Escribirlo mal no lo detecta nada hasta que
    // alguien arranca con proveedor=meta, porque este bean no existe en ningun otro perfil.
    @Scheduled(fixedDelayString = "${renaser.meta.plantillas-refresco-ms}", initialDelay = 0)
    public void refrescar() {
        sincronizador.sincronizar();
    }
}
