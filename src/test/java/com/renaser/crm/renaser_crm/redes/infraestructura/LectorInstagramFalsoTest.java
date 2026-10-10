package com.renaser.crm.renaser_crm.redes.infraestructura;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_UNO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.PAGINA_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Publicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.TipoPublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Totales;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;

/** El lector falso de dev y de las pruebas (specs/006, T007). */
class LectorInstagramFalsoTest {

    private static final Instant AHORA = Instant.parse("2026-10-10T15:00:00Z");
    private final LectorInstagramFalso lector = new LectorInstagramFalso(Clock.fixed(AHORA, ZoneOffset.UTC));

    private static Instant haceDias(long dias) {
        return AHORA.minus(Duration.ofDays(dias));
    }

    @Test
    @DisplayName("dos cuentas ficticias, con su página y sus seguidores")
    void cuentas() {
        assertThat(lector.cuentas()).extracting(c -> c.usuario() + ":" + c.seguidores())
                .containsExactly("cuenta.prueba.uno:2360", "cuenta.prueba.dos:74");
        assertThat(lector.cuentas().getFirst().paginaId()).isEqualTo(PAGINA_UNO);
        assertThat(lector.estadoClave()).extracting(e -> e.clave()).isEqualTo(Clave.VALIDA);
    }

    @Test
    @DisplayName("los totales crecen con el periodo, el anterior da un 15 % menos y los que no hay son nulos")
    void totales() {
        Totales treinta = lector.totales(IG_UNO, haceDias(30), AHORA);
        Totales siete = lector.totales(IG_UNO, haceDias(7), AHORA);
        Totales anterior = lector.totales(IG_UNO, haceDias(60), haceDias(30));

        assertThat(treinta.alcance()).isEqualTo(410L * 30);
        assertThat(siete.alcance()).isEqualTo(410L * 7);
        assertThat(anterior.alcance()).isEqualTo(Math.round(410L * 30 * 0.85));
        assertThat(lector.totales(IG_DOS, haceDias(30), AHORA).reposts()).isNull();
        assertThat(lector.totales(IG_DOS, haceDias(30), AHORA).respuestas()).isNull();
    }

    @Test
    @DisplayName("la serie tiene un punto por día y los formatos van de mayor a menor")
    void serieYFormatos() {
        assertThat(lector.serieAlcance(IG_UNO, haceDias(14), AHORA)).hasSize(14);
        assertThat(lector.alcancePorFormato(IG_UNO, haceDias(30), AHORA))
                .extracting(f -> f.tipo()).containsExactly("REEL", "POST", "CAROUSEL_CONTAINER", "STORY");
        assertThat(lector.alcancePorFormato(IG_DOS, haceDias(30), AHORA))
                .extracting(f -> f.tipo()).containsExactly("POST", "STORY");
    }

    @Test
    @DisplayName("el crecimiento solo existe en la cuenta de más de 100 seguidores")
    void crecimiento() {
        var crecimiento = lector.crecimientoSeguidores(IG_UNO, haceDias(7), AHORA).orElseThrow();
        assertThat(crecimiento.nuevosPorDia()).hasSize(7);
        assertThat(crecimiento.neto()).isEqualTo(crecimiento.nuevos() - crecimiento.seFueron());
        assertThat(lector.crecimientoSeguidores(IG_DOS, haceDias(7), AHORA)).isEmpty();
    }

    @Test
    @DisplayName("12 publicaciones con reels; la última, antigua, sin métricas salvo me gusta y comentarios")
    void publicaciones() {
        var lista = lector.publicaciones(IG_UNO);
        assertThat(lista).hasSize(12);
        assertThat(lista).filteredOn(p -> p.segundosMedios() != null).isNotEmpty()
                .allMatch(p -> p.tipo() == TipoPublicacion.REEL);
        Publicacion antigua = lista.getLast();
        assertThat(antigua.alcance()).isNull();
        assertThat(antigua.meGusta()).isEqualTo(15L);
        assertThat(lector.publicaciones(IG_DOS)).hasSize(3);
    }

    @Test
    @DisplayName("una cuenta que la clave no lee es un fallo de Meta, no un cero")
    void cuentaAjena() {
        assertThatThrownBy(() -> lector.perfil("123")).isInstanceOf(FalloMeta.NoDisponible.class);
    }

    @Test
    @DisplayName("simula los fallos de Meta: clave inválida, temporal, Meta caída y bandeja sin respuesta")
    void fallos() {
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThat(lector.estadoClave().clave()).isEqualTo(Clave.INVALIDA);
        assertThatThrownBy(lector::cuentas).isInstanceOf(FalloMeta.ClaveInvalida.class)
                .extracting(e -> ((FalloMeta) e).codigo()).isEqualTo("CLAVE_INVALIDA");

        lector.simular(Fallo.CLAVE_TEMPORAL);
        assertThat(lector.estadoClave().clave()).isEqualTo(Clave.TEMPORAL);
        assertThat(lector.estadoClave().venceEn()).isEqualTo(AHORA.plus(Duration.ofHours(36)));

        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> lector.perfil(IG_UNO)).isInstanceOf(FalloMeta.NoDisponible.class);

        lector.simular(Fallo.SIN_DM);
        assertThat(lector.conversaciones(PAGINA_UNO, haceDias(30)).cantidad()).isNull();
        assertThat(lector.conversaciones(PAGINA_UNO, haceDias(30)).motivo()).contains("no respondió");
        assertThat(lector.cuentas()).hasSize(2);

        lector.simular(Fallo.NINGUNO);
        assertThat(lector.conversaciones(PAGINA_UNO, haceDias(30)).cantidad()).isEqualTo(23L);
    }
}
