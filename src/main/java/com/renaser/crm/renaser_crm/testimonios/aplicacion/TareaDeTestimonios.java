package com.renaser.crm.renaser_crm.testimonios.aplicacion;

import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import com.renaser.crm.renaser_crm.testimonios.dominio.Testimonio;
import com.renaser.crm.renaser_crm.testimonios.infraestructura.TestimoniosJdbc;
import java.time.Clock;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Borra el archivo de los testimonios revocados cuando se cumplen sus 7 días (spec 044, G8, C-13). Con ShedLock corre en una sola instancia; y aunque
 * corrieran dos, borrar es idempotente y solo una logra vaciar la clave del testimonio, así que cada archivo se borra y se audita una vez. Los
 * testimonios que no están revocados no se tocan.
 */
@Component
public class TareaDeTestimonios {

    private static final Logger log = LoggerFactory.getLogger(TareaDeTestimonios.class);

    private final TestimoniosJdbc repositorio;
    private final AlmacenDeArchivos almacen;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public TareaDeTestimonios(TestimoniosJdbc repositorio, AlmacenDeArchivos almacen, AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.almacen = almacen;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Scheduled(fixedDelayString = "${renaser.testimonios.borrado-intervalo-ms:3600000}",
               initialDelayString = "${renaser.testimonios.borrado-intervalo-ms:3600000}")
    @SchedulerLock(name = "borrarArchivosDeTestimoniosRevocados", lockAtMostFor = "PT10M", lockAtLeastFor = "PT30S")
    public void alPasarElTiempo() {
        borrarVencidos(reloj.instant());
    }

    /** @return cuántos archivos borró esta pasada */
    public int borrarVencidos(Instant ahora) {
        int borrados = 0;
        for (Testimonio t : repositorio.conArchivoPorBorrar(ahora)) {
            try {
                almacen.borrar(t.archivoClave());
                if (repositorio.soltarArchivo(t.id(), t.archivoClave(), ahora)) {
                    auditoria.registrar("sistema", Acciones.TESTIMONIO_ARCHIVO_BORRADO, "TESTIMONIO", t.id(), null, null);
                    borrados++;
                }
            } catch (RuntimeException e) {
                log.error("testimonios.borrado_fallo id={} causa={} - el archivo de un testimonio retirado sigue guardado: revisa el permiso s3:DeleteObject del IAM", t.id(), e.toString(), e);
            }
        }
        return borrados;
    }
}
