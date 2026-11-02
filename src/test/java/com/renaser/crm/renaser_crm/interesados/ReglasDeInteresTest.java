package com.renaser.crm.renaser_crm.interesados;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.interesados.dominio.Consentimiento;
import com.renaser.crm.renaser_crm.interesados.dominio.EstadoInteresado;
import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import com.renaser.crm.renaser_crm.interesados.dominio.Interesado;
import com.renaser.crm.renaser_crm.interesados.dominio.ReglasDeInteres;
import com.renaser.crm.renaser_crm.interesados.dominio.ReglasDeInteres.Hechos;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Las reglas de agrupar y cerrar, sin Spring ni base. */
class ReglasDeInteresTest {

    private static final Instant T0 = Instant.parse("2026-11-10T15:00:00Z");
    private static final UUID RENASER = UUID.randomUUID();
    private static final UUID KELIN = UUID.randomUUID();

    private static Hechos hechos(UUID cuenta, boolean inscrito, boolean vigente, String campana) {
        var i = new Interesado(UUID.randomUUID(), "+51999000111", UUID.randomUUID(), "Ana", Etapa.DATOS, null, "k", null,
                new Consentimiento("2026-11-v1", "t", T0, "1.1.1.1"), new Interesado.Origen(null, null, null, null),
                EstadoInteresado.ESPERANDO, null, T0, null, T0);
        return new Hechos(i, "Evento", inscrito, false, vigente, campana, null, cuenta, null);
    }

    @Test
    void esperaAlPlazoDesdeLaUltimaActividad() {
        assertThat(ReglasDeInteres.terminoDeLlenar(T0, T0.plus(Duration.ofMinutes(29)), Duration.ofMinutes(30))).isFalse();
        assertThat(ReglasDeInteres.terminoDeLlenar(T0, T0.plus(Duration.ofMinutes(30)), Duration.ofMinutes(30))).isTrue();
    }

    @Test
    void juntaPorNumeroYDejaFueraLoQueNoHaceFalta() {
        var a = hechos(RENASER, false, true, "c1");
        var b = hechos(RENASER, false, true, "c2");
        var kelin = hechos(KELIN, false, true, "c3");
        var inscrito = hechos(RENASER, true, true, "c4");
        var pasado = hechos(RENASER, false, false, "c5");
        var sinCampana = hechos(RENASER, false, true, null);
        var d = ReglasDeInteres.decidir(List.of(a, b, kelin, inscrito, pasado, sinCampana), false, cuenta -> false);

        assertThat(d.ofertas()).hasSize(2);
        assertThat(d.ofertas().get(0).cuentaId()).isEqualTo(RENASER);
        assertThat(d.ofertas().get(0).eventos()).containsExactly(a, b);
        assertThat(d.ofertas().get(1).eventos()).containsExactly(kelin);
        assertThat(d.cierres()).extracting(ReglasDeInteres.Cierre::estado)
                .containsExactly(EstadoInteresado.INSCRITO, EstadoInteresado.VENCIDO, EstadoInteresado.VENCIDO);
    }

    @Test
    void elTopeDejaEsperandoSoloAlNumeroQueYaEscribio() {
        var d = ReglasDeInteres.decidir(List.of(hechos(RENASER, false, true, "c"), hechos(KELIN, false, true, "c")),
                false, cuenta -> RENASER.equals(cuenta));
        assertThat(d.ofertas()).extracting(ReglasDeInteres.Oferta::cuentaId).containsExactly(KELIN);
        assertThat(d.cierres()).isEmpty();
    }

    @Test
    void laBajaCierraTodoSinMensaje() {
        var d = ReglasDeInteres.decidir(List.of(hechos(RENASER, false, true, "c")), true, cuenta -> false);
        assertThat(d.ofertas()).isEmpty();
        assertThat(d.cierres()).extracting(ReglasDeInteres.Cierre::estado).containsExactly(EstadoInteresado.SUPRIMIDO);
    }
}
