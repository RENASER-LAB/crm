package com.renaser.crm.renaser_crm.scheduling.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones.Avance;

/**
 * El ritmo de las lecciones (spec 044, G5, A-03): la lección siguiente sale <b>cuando la persona responde</b> la anterior. Si no responde, a las
 * {@link #PARA_RECORDAR} de enviada la anterior se le recuerda la pregunta, y pasadas otras {@link #PARA_SEGUIR} se sigue con la siguiente
 * (libre o con plantilla, según la ventana). Es solo la decisión: no envía ni escribe.
 */
final class RitmoDeLecciones {

    static final Duration PARA_RECORDAR = Duration.ofHours(24);
    static final Duration PARA_SEGUIR = Duration.ofHours(24);
    /** Si la anterior nunca sale (falló), la cadena no se queda colgada para siempre. */
    static final Duration TOPE_SIN_ANTERIOR = Duration.ofDays(7);
    static final Duration REVISAR_SIN_ANTERIOR = Duration.ofMinutes(5);

    sealed interface Decision permits Enviar, Esperar, Recordar {
    }

    /** Sale la lección. */
    record Enviar() implements Decision {
    }

    /** Todavía no: la fila vuelve a dormir hasta ese momento. */
    record Esperar(Instant hasta) implements Decision {
    }

    /** Se recuerda la pregunta anterior y la fila duerme hasta {@code seguirEn}. */
    record Recordar(Instant seguirEn) implements Decision {
    }

    private RitmoDeLecciones() {
    }

    static Decision decidir(Optional<Avance> anterior, Instant ahora, Instant programadaPara) {
        if (anterior.isEmpty()) {
            return programadaPara.plus(TOPE_SIN_ANTERIOR).isBefore(ahora) ? new Enviar() : new Esperar(ahora.plus(REVISAR_SIN_ANTERIOR));
        }
        Avance a = anterior.get();
        if (a.respondidaEn() != null) {
            return new Enviar();
        }
        if (a.recordadaEn() != null) {
            Instant sigue = a.recordadaEn().plus(PARA_SEGUIR);
            return ahora.isBefore(sigue) ? new Esperar(sigue) : new Enviar();
        }
        Instant recuerda = a.enviadaEn().plus(PARA_RECORDAR);
        return ahora.isBefore(recuerda) ? new Esperar(recuerda) : new Recordar(ahora.plus(PARA_SEGUIR));
    }
}
