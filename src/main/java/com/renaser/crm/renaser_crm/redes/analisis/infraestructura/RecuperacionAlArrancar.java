package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.AlmacenDeExplicaciones;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.RegistroDeLecturas;

/**
 * Al arrancar, lo que un proceso anterior dejó «en curso» ya no lo está leyendo nadie (corre una sola instancia): sin esto, una
 * lectura caída bloquea «Actualizar ahora» hasta 60 minutos y una explicación queda en curso hasta 30. Una lectura queda
 * {@code FALLIDA} con su motivo; una explicación también, y la persona puede pedirla de nuevo. Solo existe con el módulo
 * encendido.
 */
@Component
@ConditionalOnProperty(name = "renaser.redes.analisis.habilitado", havingValue = "true")
public class RecuperacionAlArrancar {

    private static final Logger log = LoggerFactory.getLogger(RecuperacionAlArrancar.class);
    static final String EXPLICACION_INTERRUMPIDA = "El análisis se interrumpió antes de terminar. Prueba de nuevo.";

    private final RegistroDeLecturas lecturas;
    private final AlmacenDeExplicaciones explicaciones;
    private final Clock reloj;

    RecuperacionAlArrancar(RegistroDeLecturas lecturas, AlmacenDeExplicaciones explicaciones, Clock reloj) {
        this.lecturas = lecturas;
        this.explicaciones = explicaciones;
        this.reloj = reloj;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void alArrancar() {
        try {
            recuperar();
        } catch (RuntimeException e) {
            log.warn("redes.analisis no se pudo recuperar lo que quedó en curso ({})", e.getClass().getSimpleName());
        }
    }

    public void recuperar() {
        var ahora = reloj.instant();
        int lecturasCaidas = lecturas.interrumpirEnCurso("La lectura anterior se interrumpió antes de terminar.", ahora);
        // Todas las que empezaron antes de este instante: ya no hay quien las esté atendiendo.
        int explicacionesCaidas = explicaciones.interrumpirEnCursoDesde(ahora.plus(Duration.ofSeconds(1)), EXPLICACION_INTERRUMPIDA, ahora);
        if (lecturasCaidas + explicacionesCaidas > 0) {
            log.info("redes.analisis al arrancar: {} lecturas y {} explicaciones interrumpidas", lecturasCaidas, explicacionesCaidas);
        }
    }
}
