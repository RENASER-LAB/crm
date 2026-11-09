package com.renaser.crm.renaser_crm.attendee.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las piezas de {@link KpisService} que no necesitan base: los bordes que el IT no recorre. */
class KpisServiceTest {

    @Test
    @DisplayName("mediana: impar, par (hacia abajo) y vacía")
    void mediana() {
        assertThat(KpisService.mediana(List.of(300L, 30L, 90L))).isEqualTo(90L);
        assertThat(KpisService.mediana(List.of(10L, 40L, 20L, 31L))).isEqualTo(25L);
        assertThat(KpisService.mediana(List.of())).isNull();
    }

    @Test
    @DisplayName("id de respuesta: con o sin sufijo; lo mal formado se ignora")
    void idDeRespuesta() {
        UUID id = UUID.randomUUID();
        assertThat(KpisService.idDeRespuesta("bot:RESPUESTA:" + id)).isEqualTo(id);
        assertThat(KpisService.idDeRespuesta("bot:RESPUESTA:" + id + ":2")).isEqualTo(id);
        assertThat(KpisService.idDeRespuesta("bot:RESPUESTA:no-es-uuid")).isNull();
        assertThat(KpisService.idDeRespuesta("bot:MENU")).isNull();
        assertThat(KpisService.idDeRespuesta(null)).isNull();
    }

    @Test
    @DisplayName("primera respuesta: ignora lo que salió antes del primer mensaje y lo que no llegó")
    void primerasRespuestas() {
        UUID c = UUID.randomUUID();
        Instant t0 = Instant.parse("2026-09-02T15:00:00Z");
        List<Long> esperas = KpisService.primerasRespuestas(List.of(
                new KpisLector.MensajeDeHilo(c, "SALIENTE", "DELIVERED", t0.minusSeconds(60)),
                new KpisLector.MensajeDeHilo(c, "ENTRANTE", null, t0),
                new KpisLector.MensajeDeHilo(c, "SALIENTE", "RECHAZADO", t0.plusSeconds(5)),
                new KpisLector.MensajeDeHilo(c, "SALIENTE", "SENT", t0.plusSeconds(42)),
                new KpisLector.MensajeDeHilo(c, "SALIENTE", "READ", t0.plusSeconds(99))));
        assertThat(esperas).containsExactly(42L);
    }

    @Test
    @DisplayName("un toque habla del evento si lleva su id; sin filtro, cualquier evento o «Inscribirme»")
    void hablaDelEvento() {
        UUID e = UUID.randomUUID();
        assertThat(KpisService.hablaDelEvento("bot:EVENTO:" + e, e)).isTrue();
        assertThat(KpisService.hablaDelEvento("bot:EVENTO:" + UUID.randomUUID(), e)).isFalse();
        assertThat(KpisService.hablaDelEvento("bot:EVENTO:x", null)).isTrue();
        assertThat(KpisService.hablaDelEvento("bot:INSCRIBIRME", null)).isTrue();
        assertThat(KpisService.hablaDelEvento("bot:MENU", null)).isFalse();
    }
}
