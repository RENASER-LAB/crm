package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Lo que la ficha deduce por su cuenta: estado de un ticket, destino de una transición. */
class FichaTextosTest {

    private static final Instant AHORA = Instant.parse("2026-09-24T15:00:00Z");

    @Test
    void estadoDelTicket() {
        assertThat(ContactosService.estadoTicket(ticket(null, AHORA.plusSeconds(60), AHORA), AHORA)).isEqualTo("USADO");
        assertThat(ContactosService.estadoTicket(ticket(AHORA, AHORA.plusSeconds(60), null), AHORA)).isEqualTo("INVALIDADO");
        assertThat(ContactosService.estadoTicket(ticket(null, AHORA.minusSeconds(1), null), AHORA)).isEqualTo("VENCIDO");
        assertThat(ContactosService.estadoTicket(ticket(null, AHORA.plusSeconds(60), null), AHORA)).isEqualTo("VIGENTE");
    }

    @Test
    void destinoDeUnaTransicionAuditada() {
        assertThat(ContactosService.destino("{\"de\":\"REGISTRADO\",\"a\":\"CONFIRMADO\",\"motivo\":\"boton\"}"))
                .isEqualTo("CONFIRMADO");
        assertThat(ContactosService.destino("destino=BAJA")).isNull();
        assertThat(ContactosService.destino(null)).isNull();
        assertThat(ContactosService.estadoLegible("NO_SHOW")).isEqualTo("No vino");
        assertThat(ContactosService.estadoLegible(null)).isEqualTo("Cambió de estado");
    }

    @Test
    void elIdDelContactoEsEstableYNoEsElTelefono() {
        UUID a = IndiceContactos.idDe("+51987654321");
        assertThat(a).isEqualTo(IndiceContactos.idDe("+51987654321"));
        assertThat(a).isNotEqualTo(IndiceContactos.idDe("+51987654322"));
        assertThat(a.toString()).doesNotContain("987654321");
    }

    private static ContactoLector.TicketFila ticket(Instant invalidado, Instant expira, Instant escaneado) {
        return new ContactoLector.TicketFila(UUID.randomUUID(), UUID.randomUUID(), null, AHORA.minusSeconds(3600),
                expira, invalidado, escaneado);
    }
}
