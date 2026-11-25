package com.renaser.crm.renaser_crm.citas;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.AvisoDeCita.Estado;
import com.renaser.crm.renaser_crm.citas.dominio.ModoDeCobro;
import com.renaser.crm.renaser_crm.citas.dominio.PlanDeAvisos;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 040, C-07: qué avisos nacen al agendar y cuáles no aplican. */
class PlanDeAvisosTest {

    static final Instant AHORA = Instant.parse("2026-11-22T14:00:00Z");

    private static Agenda agenda(String preparacion, Integer minAntes) {
        return new Agenda(UUID.randomUUID(), UUID.randomUUID(), null, "A", "R", 30, null, null, "America/Lima", 0, 14, 1440, 60, preparacion,
                minAntes, List.of(), Map.of(), Map.of(), ModoDeCobro.SIN_COBRO, null, null, null, true, null, AHORA, AHORA);
    }

    private static PlanDeAvisos.Previsto de(List<PlanDeAvisos.Previsto> plan, TipoDeAviso tipo) {
        return plan.stream().filter(p -> p.tipo() == tipo).findFirst().orElse(null);
    }

    @Test
    @DisplayName("una cita lejana: confirmación ahora, recordatorios a −24 h y −1 h, y sin preparación si la agenda no tiene texto")
    void citaLejana() {
        Instant inicio = AHORA.plus(Duration.ofDays(3));
        var plan = PlanDeAvisos.de(agenda(null, null), inicio, AHORA);
        assertThat(plan).extracting(PlanDeAvisos.Previsto::tipo).containsExactly(TipoDeAviso.CONFIRMACION, TipoDeAviso.RECORDATORIO_LARGO,
                TipoDeAviso.RECORDATORIO_CORTO);
        assertThat(de(plan, TipoDeAviso.CONFIRMACION).enviarEn()).isEqualTo(AHORA);
        assertThat(de(plan, TipoDeAviso.RECORDATORIO_LARGO).enviarEn()).isEqualTo(inicio.minus(Duration.ofHours(24)));
        assertThat(de(plan, TipoDeAviso.RECORDATORIO_CORTO).enviarEn()).isEqualTo(inicio.minus(Duration.ofHours(1)));
        assertThat(plan).allMatch(p -> p.estado() == Estado.PENDIENTE);
    }

    @Test
    @DisplayName("una cita en menos de 1 hora: ningún recordatorio aplica; en menos de 24 h solo el largo no aplica")
    void citaCercana() {
        var enMediaHora = PlanDeAvisos.de(agenda(null, null), AHORA.plus(Duration.ofMinutes(30)), AHORA);
        assertThat(de(enMediaHora, TipoDeAviso.RECORDATORIO_LARGO).estado()).isEqualTo(Estado.CANCELADO);
        assertThat(de(enMediaHora, TipoDeAviso.RECORDATORIO_CORTO).estado()).isEqualTo(Estado.CANCELADO);
        assertThat(de(enMediaHora, TipoDeAviso.RECORDATORIO_CORTO).motivo()).isEqualTo(PlanDeAvisos.NO_APLICA);
        assertThat(de(enMediaHora, TipoDeAviso.CONFIRMACION).estado()).isEqualTo(Estado.PENDIENTE);
        var enUnDia = PlanDeAvisos.de(agenda(null, null), AHORA.plus(Duration.ofHours(10)), AHORA);
        assertThat(de(enUnDia, TipoDeAviso.RECORDATORIO_LARGO).estado()).isEqualTo(Estado.CANCELADO);
        assertThat(de(enUnDia, TipoDeAviso.RECORDATORIO_CORTO).estado()).isEqualTo(Estado.PENDIENTE);
    }

    @Test
    @DisplayName("la preparación sale justo después de confirmar, o N minutos antes; si ese momento ya pasó, no aplica")
    void preparacion() {
        Instant inicio = AHORA.plus(Duration.ofDays(2));
        assertThat(de(PlanDeAvisos.de(agenda("Trae tu DNI", null), inicio, AHORA), TipoDeAviso.PREPARACION).enviarEn()).isEqualTo(AHORA);
        assertThat(de(PlanDeAvisos.de(agenda("Trae tu DNI", 120), inicio, AHORA), TipoDeAviso.PREPARACION).enviarEn())
                .isEqualTo(inicio.minus(Duration.ofMinutes(120)));
        var tarde = PlanDeAvisos.de(agenda("Trae tu DNI", 120), AHORA.plus(Duration.ofMinutes(30)), AHORA);
        assertThat(de(tarde, TipoDeAviso.PREPARACION).estado()).isEqualTo(Estado.CANCELADO);
        assertThat(de(PlanDeAvisos.de(agenda("   ", null), inicio, AHORA), TipoDeAviso.PREPARACION)).isNull();
    }
}
