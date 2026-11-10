package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * El puntaje base de un interesado (spec 031, FR-001 a FR-003): una suma de señales con peso, <b>pura</b> y determinista
 * (los mismos datos y el mismo reloj dan el mismo resultado), sin IA. Cada señal que aplica aporta su peso completo; el
 * desglose dice cuánto aportó cada una, también las que no aplicaron (aportan 0), para que la consola lo muestre entero.
 *
 * <p>El total nunca pasa de 100: si alguien configura pesos que suman más, se recorta al final.
 */
public final class Calificador {

    private Calificador() {
    }

    /** Los pesos de cada señal y los dos umbrales (spec 031, D-01 «intención primero»). Salen de {@code renaser.seguimiento.pesos.*}. */
    public record Pesos(int respuestaSi, int etapaDia, int escribioReciente, int asistioAntes, int pagoPendiente,
                        int pocosCupos, int cuentaQueConvierte, Duration ventanaReciente, int cuposPocos) {

        /** D-01: respondió SÍ 30, llegó a DIA 20, escribió hace menos de 48 h 15, asistió antes 15, pago pendiente 10, pocos cupos 5, cuenta que convierte 5. */
        public static Pesos iniciales() {
            return new Pesos(30, 20, 15, 15, 10, 5, 5, Duration.ofHours(48), 10);
        }

        public Pesos {
            for (int p : new int[] {respuestaSi, etapaDia, escribioReciente, asistioAntes, pagoPendiente, pocosCupos,
                    cuentaQueConvierte, cuposPocos}) {
                if (p < 0) {
                    throw new IllegalArgumentException("Los pesos y umbrales de seguimiento no pueden ser negativos");
                }
            }
        }
    }

    /** Cuánto aportó una señal. {@code senal} es el código estable; {@code etiqueta}, el texto para personas. */
    public record Aporte(String senal, String etiqueta, int puntos, int maximo) {
    }

    public record Puntaje(int base, List<Aporte> desglose) {
        public Puntaje {
            desglose = List.copyOf(desglose);
        }
    }

    public static Puntaje calcular(Senales s, Pesos p, Instant ahora) {
        List<Aporte> d = new ArrayList<>();
        d.add(new Aporte("RESPUESTA_SI", "Respondió que sí al mensaje", s.respuesta() == Senales.Respuesta.SI ? p.respuestaSi() : 0,
                p.respuestaSi()));
        d.add(new Aporte("ETAPA_DIA", "Llegó a elegir su día en la landing", s.etapaDia() ? p.etapaDia() : 0, p.etapaDia()));
        boolean reciente = s.ultimaActividad() != null && !s.ultimaActividad().isBefore(ahora.minus(p.ventanaReciente()));
        d.add(new Aporte("ESCRIBIO_RECIENTE", "Escribió o llenó la landing hace poco", reciente ? p.escribioReciente() : 0,
                p.escribioReciente()));
        d.add(new Aporte("ASISTIO_ANTES", "Asistió a un evento anterior", s.asistioAntes() ? p.asistioAntes() : 0,
                p.asistioAntes()));
        d.add(new Aporte("PAGO_PENDIENTE", "Tiene un pago pendiente", s.pagoPendiente() ? p.pagoPendiente() : 0,
                p.pagoPendiente()));
        boolean pocos = s.cuposQueQuedan() != null && s.cuposQueQuedan() <= p.cuposPocos();
        d.add(new Aporte("POCOS_CUPOS", "Quedan pocos cupos", pocos ? p.pocosCupos() : 0, p.pocosCupos()));
        d.add(new Aporte("CUENTA_QUE_CONVIERTE", "Vino por una cuenta que convierte bien",
                s.cuentaQueConvierte() ? p.cuentaQueConvierte() : 0, p.cuentaQueConvierte()));
        int suma = d.stream().mapToInt(Aporte::puntos).sum();
        return new Puntaje(Math.min(100, suma), d);
    }
}
