package com.renaser.crm.renaser_crm.citas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import com.renaser.crm.renaser_crm.citas.dominio.Tramo;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 040, C-05: la grilla de horarios con reloj fijo (la clase no tiene reloj propio). */
class GrillaDeHorariosTest {

    static final ZoneId LIMA = ZoneId.of("America/Lima");
    /** Domingo 22 de noviembre de 2026, 09:00 en Lima. */
    static final Instant AHORA = Instant.parse("2026-11-22T14:00:00Z");
    static final Tramo MARTES = new Tramo(null, 2, LocalTime.of(9, 0), LocalTime.of(11, 0));

    private static Instant lima(String fechaHora) {
        return java.time.LocalDateTime.parse(fechaHora).atZone(LIMA).toInstant();
    }

    @Test
    @DisplayName("ofrece un horario cada «duración» minutos dentro del tramo y el último debe caber entero")
    void duracionYTramo() {
        var libres = GrillaDeHorarios.libres(LIMA, 30, 0, 3, List.of(MARTES), List.of(), List.of(), AHORA);
        assertThat(libres).containsExactly(lima("2026-11-24T09:00"), lima("2026-11-24T09:30"), lima("2026-11-24T10:00"), lima("2026-11-24T10:30"));
        var de45 = GrillaDeHorarios.libres(LIMA, 45, 0, 3, List.of(MARTES), List.of(), List.of(), AHORA);
        assertThat(de45).containsExactly(lima("2026-11-24T09:00"), lima("2026-11-24T09:45"));
    }

    @Test
    @DisplayName("los bloqueos y las citas quitan los horarios que tocan")
    void bloqueosYOcupados() {
        var bloqueo = new Intervalo(lima("2026-11-24T09:15"), lima("2026-11-24T09:45"));
        var cita = new Intervalo(lima("2026-11-24T10:30"), lima("2026-11-24T11:00"));
        var libres = GrillaDeHorarios.libres(LIMA, 30, 0, 3, List.of(MARTES), List.of(bloqueo), List.of(cita), AHORA);
        assertThat(libres).containsExactly(lima("2026-11-24T10:00"));
    }

    @Test
    @DisplayName("la anticipación mínima y los días hacia adelante recortan por los dos lados")
    void anticipacionYDias() {
        // Martes 09:00 está a 48 h de «ahora»: con 49 h de anticipación el primero es el de 10:00.
        assertThat(GrillaDeHorarios.libres(LIMA, 30, 49, 3, List.of(MARTES), List.of(), List.of(), AHORA).first()).isEqualTo(lima("2026-11-24T10:00"));
        // Con un solo día hacia adelante el martes ya no se ofrece, y con ocho se ofrece el siguiente martes también.
        assertThat(GrillaDeHorarios.libres(LIMA, 30, 0, 1, List.of(MARTES), List.of(), List.of(), AHORA)).isEmpty();
        assertThat(GrillaDeHorarios.libres(LIMA, 30, 0, 10, List.of(MARTES), List.of(), List.of(), AHORA)).hasSize(8);
    }

    @Test
    @DisplayName("sin tramos no hay horarios; el día cambia con la zona de la agenda, no la del servidor")
    void sinTramosYZona() {
        assertThat(GrillaDeHorarios.libres(LIMA, 30, 0, 14, List.of(), List.of(), List.of(), AHORA)).isEmpty();
        // 09:00 en Tokio del martes son las 00:00Z del martes: en UTC todavía es lunes por la noche en Lima.
        ZoneId tokio = ZoneId.of("Asia/Tokyo");
        var libres = GrillaDeHorarios.libres(tokio, 60, 0, 3, List.of(new Tramo(null, 2, LocalTime.of(9, 0), LocalTime.of(10, 0))), List.of(),
                List.of(), AHORA);
        assertThat(libres).containsExactly(Instant.parse("2026-11-24T00:00:00Z"));
    }

    @Test
    @DisplayName("un tramo que cruza varios días de semana se repite cada semana y los tramos solapados no duplican")
    void tramosSolapados() {
        var a = new Tramo(null, 2, LocalTime.of(9, 0), LocalTime.of(10, 0));
        var b = new Tramo(null, 2, LocalTime.of(9, 30), LocalTime.of(11, 0));
        assertThat(GrillaDeHorarios.libres(LIMA, 30, 0, 3, List.of(a, b), List.of(), List.of(), AHORA)).hasSize(4);
        assertThat(GrillaDeHorarios.enLaGrilla(LIMA, 30, 0, 3, List.of(a), List.of(), lima("2026-11-24T09:30"), AHORA)).isTrue();
        assertThat(GrillaDeHorarios.enLaGrilla(LIMA, 30, 0, 3, List.of(a), List.of(), lima("2026-11-24T09:10"), AHORA)).isFalse();
    }
}
