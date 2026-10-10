package com.renaser.crm.renaser_crm.redes.aplicacion;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/** El resumen de una cuenta con el lector falso (specs/006, T009). */
class ResumenesDeCuentaTest {

    private static final Instant AHORA = Instant.parse("2026-10-10T15:00:00.750Z");
    private final Clock reloj = Clock.fixed(AHORA, ZoneOffset.UTC);
    private final LectorInstagramFalso lector = new LectorInstagramFalso(reloj);
    private final ResumenesDeCuenta resumenes = new ResumenesDeCuenta(lector, reloj);

    @ParameterizedTest(name = "{0} días")
    @ValueSource(ints = {7, 14, 30})
    @DisplayName("el periodo son los últimos N días hasta ahora, y el anterior los N de antes")
    void periodos(int dias) {
        var r = resumenes.resumen(IG_UNO, dias);

        Instant hasta = Instant.parse("2026-10-10T15:00:00Z");
        assertThat(r.periodo().dias()).isEqualTo(dias);
        assertThat(r.periodo().hasta()).isEqualTo(hasta);
        assertThat(r.periodo().desde()).isEqualTo(hasta.minus(Duration.ofDays(dias)));
        assertThat(r.totales().alcance()).isEqualTo(410L * dias);
        assertThat(r.anterior().alcance()).as("el anterior da un 15 % menos en el falso")
                .isEqualTo(Math.round(410L * dias * 0.85));
        assertThat(r.serieAlcance()).hasSize(dias);
        assertThat(r.copia()).isFalse();
        assertThat(r.copiaMotivo()).isNull();
    }

    @Test
    @DisplayName("junta la cuenta (de la lista y del perfil), formatos, publicaciones y conversaciones")
    void junta() {
        var r = resumenes.resumen(IG_UNO, 30);

        assertThat(r.cuenta().usuario()).isEqualTo("cuenta.prueba.uno");
        assertThat(r.cuenta().paginaId()).isEqualTo(LectorInstagramFalso.PAGINA_UNO);
        assertThat(r.cuenta().seguidores()).isEqualTo(2360L);
        assertThat(r.cuenta().publicaciones()).isEqualTo(148L);
        assertThat(r.alcancePorFormato()).isNotEmpty();
        assertThat(r.publicaciones()).hasSize(12);
        assertThat(r.conversaciones().cantidad()).isEqualTo(23L);
        assertThat(r.crecimientoSeguidores()).isNotNull();
    }

    @Test
    @DisplayName("con menos de 100 seguidores no hay crecimiento, y lo que Meta no da sigue nulo, no en cero")
    void sinCrecimientoNiInventos() {
        var r = resumenes.resumen(IG_DOS, 30);

        assertThat(r.crecimientoSeguidores()).isNull();
        assertThat(r.totales().reposts()).isNull();
        assertThat(r.totales().respuestas()).isNull();
    }

    @Test
    @DisplayName("si la bandeja de mensajes no responde, el resumen sale igual con el motivo")
    void sinConversaciones() {
        lector.simular(Fallo.SIN_DM);

        var r = resumenes.resumen(IG_UNO, 30);

        assertThat(r.conversaciones().cantidad()).isNull();
        assertThat(r.conversaciones().motivo()).contains("no respondió");
        assertThat(r.totales().alcance()).isNotNull();
    }

    @Test
    @DisplayName("si el periodo anterior falla, queda nulo y el resumen sigue (sin variación)")
    void anteriorFalla() {
        LectorInstagram conAnteriorCaido = new LectorInstagramFalso(reloj) {
            @Override
            public Totales totales(String igId, Instant desde, Instant hasta) {
                if (hasta.isBefore(reloj.instant().minusSeconds(3600))) {
                    throw new FalloMeta.NoDisponible("Meta no dio el periodo anterior.");
                }
                return super.totales(igId, desde, hasta);
            }
        };

        var r = new ResumenesDeCuenta(conAnteriorCaido, reloj).resumen(IG_UNO, 7);

        assertThat(r.anterior()).isNull();
        assertThat(r.totales()).isNotNull();
    }

    @Test
    @DisplayName("una cuenta que la clave no lee es 404; un igId o un periodo raros, 400")
    void validaciones() {
        assertThatThrownBy(() -> resumenes.resumen("123", 30)).isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> resumenes.resumen("abc", 30)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> resumenes.resumen(IG_UNO, 90)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("si Meta falla en lo esencial, el fallo sube con su código")
    void metaCaida() {
        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> resumenes.resumen(IG_UNO, 30)).isInstanceOf(FalloMeta.NoDisponible.class);

        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThatThrownBy(() -> resumenes.resumen(IG_UNO, 30)).isInstanceOf(FalloMeta.ClaveInvalida.class);
    }
}
