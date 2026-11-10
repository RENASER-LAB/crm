package com.renaser.crm.renaser_crm.seguimiento.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.seguimiento.dominio.Calificador.Pesos;
import com.renaser.crm.renaser_crm.seguimiento.dominio.Senales.Respuesta;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** El puntaje base (spec 031, FR-001 a FR-003 y D-01): reglas puras, sin Spring ni base. */
class CalificadorTest {

    private static final Instant AHORA = Instant.parse("2026-11-10T15:00:00Z");
    private static final Pesos PESOS = Pesos.iniciales();

    private static Senales nada() {
        return new Senales(false, Respuesta.NINGUNA, false, false, null, false, AHORA.minus(Duration.ofDays(10)));
    }

    private static int puntos(Calificador.Puntaje p, String senal) {
        return p.desglose().stream().filter(a -> a.senal().equals(senal)).findFirst().orElseThrow().puntos();
    }

    @Test
    @DisplayName("sin ninguna señal el puntaje es 0 y el desglose lista todas con 0")
    void sinSenales() {
        var p = Calificador.calcular(nada(), PESOS, AHORA);
        assertThat(p.base()).isZero();
        assertThat(p.desglose()).hasSize(7).allSatisfy(a -> assertThat(a.puntos()).isZero());
    }

    @Test
    @DisplayName("los pesos iniciales son los de Ricardo, «intención primero», y suman 100")
    void pesosIniciales() {
        assertThat(PESOS.respuestaSi()).isEqualTo(30);
        assertThat(PESOS.etapaDia()).isEqualTo(20);
        assertThat(PESOS.escribioReciente()).isEqualTo(15);
        assertThat(PESOS.asistioAntes()).isEqualTo(15);
        assertThat(PESOS.pagoPendiente()).isEqualTo(10);
        assertThat(PESOS.pocosCupos()).isEqualTo(5);
        assertThat(PESOS.cuentaQueConvierte()).isEqualTo(5);
        var todo = new Senales(true, Respuesta.SI, true, true, 3, true, AHORA);
        assertThat(Calificador.calcular(todo, PESOS, AHORA).base()).isEqualTo(100);
    }

    @Test
    @DisplayName("cada señal aporta solo su peso")
    void cadaSenal() {
        assertThat(puntos(Calificador.calcular(new Senales(false, Respuesta.SI, false, false, null, false, AHORA.minus(Duration.ofDays(9))), PESOS, AHORA), "RESPUESTA_SI")).isEqualTo(30);
        assertThat(Calificador.calcular(new Senales(true, Respuesta.NINGUNA, false, false, null, false, AHORA.minus(Duration.ofDays(9))), PESOS, AHORA).base()).isEqualTo(20);
        assertThat(Calificador.calcular(new Senales(false, Respuesta.NINGUNA, false, true, null, false, AHORA.minus(Duration.ofDays(9))), PESOS, AHORA).base()).isEqualTo(15);
        assertThat(Calificador.calcular(new Senales(false, Respuesta.NINGUNA, true, false, null, false, AHORA.minus(Duration.ofDays(9))), PESOS, AHORA).base()).isEqualTo(10);
        assertThat(Calificador.calcular(new Senales(false, Respuesta.NINGUNA, false, false, null, true, AHORA.minus(Duration.ofDays(9))), PESOS, AHORA).base()).isEqualTo(5);
    }

    @Test
    @DisplayName("responder NO no suma")
    void respuestaNo() {
        assertThat(Calificador.calcular(new Senales(false, Respuesta.NO, false, false, null, false, AHORA.minus(Duration.ofDays(9))), PESOS, AHORA).base()).isZero();
    }

    @Test
    @DisplayName("«escribió hace poco» cuenta por debajo de 48 h y no pasadas")
    void reciente() {
        var justo = new Senales(false, Respuesta.NINGUNA, false, false, null, false, AHORA.minus(Duration.ofHours(48)));
        var pasado = new Senales(false, Respuesta.NINGUNA, false, false, null, false, AHORA.minus(Duration.ofHours(49)));
        assertThat(Calificador.calcular(justo, PESOS, AHORA).base()).isEqualTo(15);
        assertThat(Calificador.calcular(pasado, PESOS, AHORA).base()).isZero();
    }

    @Test
    @DisplayName("quedan pocos cupos: hasta el umbral; sin límite no suma")
    void pocosCupos() {
        var al10 = new Senales(false, Respuesta.NINGUNA, false, false, 10, false, AHORA.minus(Duration.ofDays(9)));
        var al11 = new Senales(false, Respuesta.NINGUNA, false, false, 11, false, AHORA.minus(Duration.ofDays(9)));
        var sinLimite = new Senales(false, Respuesta.NINGUNA, false, false, null, false, AHORA.minus(Duration.ofDays(9)));
        assertThat(Calificador.calcular(al10, PESOS, AHORA).base()).isEqualTo(5);
        assertThat(Calificador.calcular(al11, PESOS, AHORA).base()).isZero();
        assertThat(Calificador.calcular(sinLimite, PESOS, AHORA).base()).isZero();
    }

    @Test
    @DisplayName("combinación: SÍ + DIA + pago pendiente = 60")
    void combinacion() {
        var s = new Senales(true, Respuesta.SI, true, false, null, false, AHORA.minus(Duration.ofDays(9)));
        var p = Calificador.calcular(s, PESOS, AHORA);
        assertThat(p.base()).isEqualTo(60);
        assertThat(p.desglose().stream().mapToInt(Calificador.Aporte::puntos).sum()).isEqualTo(60);
    }

    @Test
    @DisplayName("es determinista: los mismos datos dan el mismo puntaje y el mismo desglose")
    void determinista() {
        var s = new Senales(true, Respuesta.SI, false, true, 4, false, AHORA.minus(Duration.ofHours(3)));
        assertThat(Calificador.calcular(s, PESOS, AHORA)).isEqualTo(Calificador.calcular(s, PESOS, AHORA));
    }

    @Test
    @DisplayName("pesos configurados que suman más de 100 se recortan a 100")
    void tope() {
        var pesos = new Pesos(60, 60, 0, 0, 0, 0, 0, Duration.ofHours(48), 10);
        var s = new Senales(true, Respuesta.SI, false, false, null, false, AHORA.minus(Duration.ofDays(9)));
        assertThat(Calificador.calcular(s, pesos, AHORA).base()).isEqualTo(100);
    }
}
