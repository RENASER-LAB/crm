package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** T040: {@code "eventos":"*"} se resuelve contra {@code crm.evento} con caché de 30 s; la lista explícita no cambia. */
class IntegracionCredencialesTest {
    static final String TOKEN = "credencial-ficticia-de-prueba";
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-000000000301");
    static final UUID EVENTO = UUID.fromString("0199aabc-0000-7000-8000-000000000302");

    /** Reloj que la prueba adelanta a mano. */
    static final class Reloj extends Clock {
        Instant ahora = Instant.parse("2026-10-14T15:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    final Reloj reloj = new Reloj();
    final JsonContrato contrato = new JsonContrato();
    JdbcClient jdbc;

    @BeforeEach
    void base() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:credenciales-" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = JdbcClient.create(ds);
        jdbc.sql("create schema crm").update();
        jdbc.sql("create table crm.evento (id uuid primary key)").update();
    }

    void evento(UUID id) {
        jdbc.sql("insert into crm.evento (id) values (?)").param(id).update();
    }

    IntegracionCredenciales credenciales(String eventos) {
        String config = """
                [{"token_sha256":"%s","ambito":"renaser","cuentas":["%s"],"eventos":%s,"scopes":["crm:operations"]}]
                """.formatted(JsonContrato.sha256(TOKEN), CUENTA, eventos);
        return new IntegracionCredenciales(contrato, jdbc, reloj, true, config);
    }

    @Test
    void listaExplicitaComoSiempre() {
        var p = credenciales("[\"" + EVENTO + "\"]").autenticar("Bearer " + TOKEN, "crm:operations");
        assertThat(p.todosLosEventos()).isFalse();
        assertThat(p.eventos()).containsExactly(EVENTO);
        assertThat(p.eventos().contains(null)).isFalse();
        p.evento(EVENTO);
        UUID otro = UUID.randomUUID();
        evento(otro);
        assertThat(p.alcanza(EVENTO)).isTrue();
        assertThat(p.alcanza(otro)).isFalse();
        assertThat(p.alcanza(null)).isFalse();
        assertThatThrownBy(() -> p.evento(otro)).isInstanceOf(ErrorIntegracion.class).hasMessage("evento_no_autorizado");
        assertThatThrownBy(() -> p.evento(null)).isInstanceOf(ErrorIntegracion.class);
    }

    @Test
    void asteriscoSonTodosLosEventosDelCrmConCacheDeTreintaSegundos() {
        evento(EVENTO);
        var p = credenciales("\"*\"").autenticar("Bearer " + TOKEN, "crm:operations");
        assertThat(p.todosLosEventos()).isTrue();
        assertThat(p.eventos()).containsExactly(EVENTO);
        assertThat(p.eventos().contains(null)).isFalse();
        UUID nuevo = UUID.randomUUID();
        evento(nuevo);
        // Dentro de los 30 s la lista completa es la de la caché…
        reloj.ahora = reloj.ahora.plus(Duration.ofSeconds(29));
        assertThat(p.eventos()).containsExactly(EVENTO);
        // …pasados, se relee.
        reloj.ahora = reloj.ahora.plus(Duration.ofSeconds(2));
        assertThat(p.eventos()).containsExactlyInAnyOrder(EVENTO, nuevo);
    }

    @Test
    void asteriscoReconoceAlInstanteUnEventoRecienCreado() {
        var p = credenciales("\"*\"").autenticar("Bearer " + TOKEN, "crm:operations");
        assertThat(p.eventos()).isEmpty();
        UUID nuevo = UUID.randomUUID();
        evento(nuevo);
        // alcanza() mira la base si no está en la caché; eventos() todavía no lo trae.
        assertThat(p.alcanza(nuevo)).isTrue();
        p.evento(nuevo);
        // Y renueva la caché: la lista completa ya lo trae, sin esperar los 30 s.
        assertThat(p.eventos()).containsExactly(nuevo);
        assertThatThrownBy(() -> p.evento(UUID.randomUUID())).isInstanceOf(ErrorIntegracion.class)
                .hasMessage("evento_no_autorizado");
        assertThatThrownBy(() -> p.evento(null)).isInstanceOf(ErrorIntegracion.class);
        assertThat(p.alcanza(UUID.randomUUID())).isFalse();
        assertThat(p.alcanza(null)).isFalse();
    }

    @Test
    void soloAsteriscoOListaDeUuidNoVacia() {
        for (String malo : new String[] {"\"todos\"", "[]", "[\"*\"]", "\"\"", "null", "{}"}) {
            assertThatThrownBy(() -> credenciales(malo)).as(malo).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
