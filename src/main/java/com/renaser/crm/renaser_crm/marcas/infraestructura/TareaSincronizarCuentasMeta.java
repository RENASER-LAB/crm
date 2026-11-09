package com.renaser.crm.renaser_crm.marcas.infraestructura;

import com.renaser.crm.renaser_crm.marcas.aplicacion.SincronizarCuentasMeta;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * La sincronización diaria de las cuentas de Meta (spec 029, regla 9). Con ShedLock: si el CRM corre en más de una
 * instancia, la hace una sola. Solo existe con {@code renaser.marcas.meta.habilitado=true}; {@code cron = -} la apaga.
 */
@Component
@ConditionalOnProperty(name = "renaser.marcas.meta.habilitado", havingValue = "true")
class TareaSincronizarCuentasMeta {

    private static final Logger log = LoggerFactory.getLogger(TareaSincronizarCuentasMeta.class);
    static final String NOMBRE = "marcas-sincronizar-cuentas-meta";

    private final SincronizarCuentasMeta sincronizar;

    TareaSincronizarCuentasMeta(SincronizarCuentasMeta sincronizar) {
        this.sincronizar = sincronizar;
    }

    @Scheduled(cron = "${renaser.marcas.meta.cron:0 30 4 * * *}")
    @SchedulerLock(name = NOMBRE, lockAtMostFor = "PT25M", lockAtLeastFor = "PT30S")
    void correr() {
        try {
            sincronizar.sincronizar("SISTEMA");
        } catch (RechazoConCodigoException e) {
            log.info("marcas.sincronizar diaria omitida ({})", e.getCodigo());
        } catch (RuntimeException e) {
            // Nunca el detalle: podría repetir algo de Meta.
            log.warn("marcas.sincronizar diaria falló ({})", e.getClass().getSimpleName());
        }
    }
}
