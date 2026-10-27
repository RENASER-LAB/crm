package com.renaser.crm.renaser_crm.attendee;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.shared.ports.PagosConfirmados;

/** Sin pago no hay entrada (specs/018, R0): la regla sola, sin base ni Spring. */
class PoliticaEntradaTest {

    private final AsistenteRepository asistentes = mock(AsistenteRepository.class);
    private final PagosConfirmados pagos = mock(PagosConfirmados.class);
    private final PoliticaEntrada politica = new PoliticaEntrada(asistentes, pagos, asistenteId -> false);

    @Test
    void unaInscripcionGratuitaSiempreTieneEntradaSinPreguntarPorPagos() {
        Asistente ana = guardada(false);

        assertThat(politica.puedeTenerEntrada(ana.getId())).isTrue();
        verifyNoInteractions(pagos);
    }

    @Test
    void unaInscripcionDePagoSinPagoNoTieneEntrada() {
        Asistente ana = guardada(true);
        given(pagos.tienePagoConfirmado(ana.getId())).willReturn(false);

        assertThat(politica.puedeTenerEntrada(ana.getId())).isFalse();
        assertThatThrownBy(() -> politica.exigirEntradaPermitida(ana.getId()))
                .isInstanceOf(EntradaSinPagoException.class);
    }

    @Test
    void unaInscripcionDePagoConPagoConfirmadoTieneEntrada() {
        Asistente ana = guardada(true);
        given(pagos.tienePagoConfirmado(ana.getId())).willReturn(true);

        assertThat(politica.puedeTenerEntrada(ana.getId())).isTrue();
    }

    @Test
    void alguienQueNoExisteNoTieneEntrada() {
        UUID nadie = UUID.randomUUID();
        given(asistentes.findById(nadie)).willReturn(Optional.empty());

        assertThat(politica.puedeTenerEntrada(nadie)).isFalse();
    }

    @Test
    void exigirPagoNoSeDeshaceAlVolverAMarcar() {
        Asistente ana = Asistente.registrar(UUID.randomUUID(), "Ana", "+51999888777", null, Instant.EPOCH);

        ana.exigirPago(Instant.EPOCH);
        ana.exigirPago(Instant.EPOCH.plusSeconds(60));

        assertThat(ana.isRequierePago()).isTrue();
        assertThat(ana.getActualizadoEn()).isEqualTo(Instant.EPOCH);
    }

    private Asistente guardada(boolean dePago) {
        Asistente ana = Asistente.registrar(UUID.randomUUID(), "Ana", "+51999888777", null, Instant.EPOCH);
        if (dePago) {
            ana.exigirPago(Instant.EPOCH);
        }
        given(asistentes.findById(ana.getId())).willReturn(Optional.of(ana));
        return ana;
    }
}
