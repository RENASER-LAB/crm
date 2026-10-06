package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Los hallazgos de una versión (T010), sin base de datos (specs/003). */
class HallazgoFlyerTest {

    private static final Instant AHORA = Instant.parse("2026-10-02T15:00:00Z");
    private static final Instant DESPUES = AHORA.plusSeconds(60);

    private HallazgoFlyer hallazgo(Hallazgo.Tipo tipo) {
        return new HallazgoFlyer(UUID.randomUUID(), UUID.randomUUID(), tipo, Hallazgo.Severidad.BLOQUEANTE,
                Hallazgo.Origen.DETERMINISTA, "pie", "domingo 27", "sábado 26 de setiembre");
    }

    @Test
    @DisplayName("abierto y bloqueante bloquea; descartado con motivo y firma, ya no")
    void descartar() {
        HallazgoFlyer h = hallazgo(Hallazgo.Tipo.FECHA_FUERA_DEL_EVENTO);
        assertThat(h.bloquea()).isTrue();
        h.descartar("  Es la fecha de inscripción, no del evento ", "consola", DESPUES);
        assertThat(h.bloquea()).isFalse();
        assertThat(h.getEstado()).isEqualTo(HallazgoFlyer.Estado.DESCARTADO);
        assertThat(h.getMotivoDescarte()).isEqualTo("Es la fecha de inscripción, no del evento");
        assertThat(h.getDescartadoPor()).isEqualTo("consola");
        assertThat(h.getDescartadoEn()).isEqualTo(DESPUES);
    }

    @Test
    @DisplayName("el contacto en la imagen también se puede descartar (entrevista de T010)")
    void contactoDescartable() {
        HallazgoFlyer h = hallazgo(Hallazgo.Tipo.CONTACTO_EN_IMAGEN);
        h.descartar("Es el año del evento, no un teléfono", "consola", DESPUES);
        assertThat(h.bloquea()).isFalse();
    }

    @Test
    @DisplayName("el motivo mide de 5 a 500, hace falta quién y no se descarta dos veces")
    void reglas() {
        HallazgoFlyer h = hallazgo(Hallazgo.Tipo.HORA_DISTINTA);
        assertThatThrownBy(() -> h.descartar("ok", "consola", DESPUES)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> h.descartar("x".repeat(501), "consola", DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> h.descartar("Motivo válido", " ", DESPUES)).isInstanceOf(IllegalArgumentException.class);
        h.descartar("Motivo válido", "consola", DESPUES);
        assertThatThrownBy(() -> h.descartar("Otra vez", "consola", DESPUES))
                .isInstanceOf(OperacionNoPermitidaException.class);
    }

    @Test
    @DisplayName("un aviso abierto no bloquea")
    void aviso() {
        HallazgoFlyer h = new HallazgoFlyer(UUID.randomUUID(), UUID.randomUUID(), Hallazgo.Tipo.OTRO,
                Hallazgo.Severidad.AVISO, Hallazgo.Origen.DETERMINISTA, "bajada", "x", null);
        assertThat(h.bloquea()).isFalse();
    }
}
