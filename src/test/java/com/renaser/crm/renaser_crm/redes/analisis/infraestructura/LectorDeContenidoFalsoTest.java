package com.renaser.crm.renaser_crm.redes.analisis.infraestructura;

import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.FB_UNO;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_CON_7_FLYERS;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_EN_SILENCIO;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_GRANDE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.CuentaDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido.PublicacionLeida;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.TipoDePublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;

/** Los datos de ensayo de la spec 050: cubren cada caso de los criterios y no cambian de una lectura a otra. */
class LectorDeContenidoFalsoTest {

    private static final Instant AHORA = Instant.parse("2026-12-14T17:00:00Z");
    private static final Instant HACE_12_MESES = AHORA.minus(365, ChronoUnit.DAYS);

    private final LectorDeContenidoFalso lector = new LectorDeContenidoFalso(Clock.fixed(AHORA, ZoneOffset.UTC));

    private CuentaDeContenido cuenta(String id) {
        return lector.cuentas().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    private List<PublicacionLeida> publicaciones(String id) {
        return lector.publicaciones(cuenta(id), HACE_12_MESES);
    }

    private long contar(List<PublicacionLeida> lista, TipoDePublicacion tipo) {
        return lista.stream().filter(p -> p.tipo() == tipo).count();
    }

    @Test
    @DisplayName("al menos 3 cuentas de Instagram y 2 páginas de Facebook")
    void cuentas() {
        assertThat(lector.cuentas()).filteredOn(c -> c.red() == Red.INSTAGRAM).hasSizeGreaterThanOrEqualTo(3);
        assertThat(lector.cuentas()).filteredOn(c -> c.red() == Red.FACEBOOK).hasSize(2);
    }

    @Test
    @DisplayName("una cuenta con 40 publicaciones en 12 meses, con 8 o más reels, imágenes y carruseles")
    void cuentaGrande() {
        List<PublicacionLeida> lista = publicaciones(IG_GRANDE);

        assertThat(lista).hasSize(40);
        assertThat(contar(lista, TipoDePublicacion.REEL)).isGreaterThanOrEqualTo(8);
        assertThat(contar(lista, TipoDePublicacion.IMAGEN)).isGreaterThanOrEqualTo(8);
        assertThat(contar(lista, TipoDePublicacion.CARRUSEL)).isGreaterThanOrEqualTo(8);
        assertThat(lista).extracting(PublicacionLeida::id).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("una cuenta con 7 flyers, y otra sin publicar hace 44 días")
    void sieteFlyersYSilencio() {
        assertThat(publicaciones(IG_CON_7_FLYERS)).filteredOn(p -> p.tipo().formato() == Formato.FLYER).hasSize(7);
        PublicacionLeida ultima = publicaciones(IG_EN_SILENCIO).stream().max(java.util.Comparator.comparing(PublicacionLeida::publicadaEn)).orElseThrow();
        assertThat(ChronoUnit.DAYS.between(ultima.publicadaEn(), AHORA)).isEqualTo(44);
    }

    @Test
    @DisplayName("una página con una publicación sin alcance: nulo, no cero")
    void publicacionSinAlcance() {
        PublicacionLeida sin = publicaciones(FB_UNO).stream().filter(p -> p.id().equals(LectorDeContenidoFalso.VIDEO_SIN_ALCANCE))
                .findFirst().orElseThrow();

        assertThat(sin.cifras().alcance()).isNull();
        assertThat(publicaciones(FB_UNO)).filteredOn(p -> p.cifras().alcance() != null).isNotEmpty();
    }

    @Test
    @DisplayName("son deterministas y relativos al reloj, y respetan la fecha desde la que se pide")
    void deterministasYRelativos() {
        assertThat(publicaciones(IG_GRANDE)).isEqualTo(publicaciones(IG_GRANDE));
        assertThat(lector.publicaciones(cuenta(IG_GRANDE), AHORA.minus(30, ChronoUnit.DAYS)))
                .allSatisfy(p -> assertThat(p.publicadaEn()).isAfterOrEqualTo(AHORA.minus(30, ChronoUnit.DAYS)));
        LectorDeContenidoFalso mas = new LectorDeContenidoFalso(Clock.fixed(AHORA.plus(1, ChronoUnit.DAYS), ZoneOffset.UTC));
        assertThat(mas.publicaciones(mas.cuentas().getFirst(), HACE_12_MESES.plus(1, ChronoUnit.DAYS)).getFirst().publicadaEn())
                .isEqualTo(publicaciones(IG_GRANDE).getFirst().publicadaEn().plus(1, ChronoUnit.DAYS));
    }

    @Test
    @DisplayName("las pruebas pueden hacer fallar una cuenta: por método, por límite de uso o por propiedad")
    void fallos() {
        lector.fallarEn(IG_GRANDE);
        assertThatThrownBy(() -> publicaciones(IG_GRANDE)).isInstanceOf(FalloMeta.NoDisponible.class);
        assertThat(publicaciones(FB_UNO)).isNotEmpty();

        lector.restablecer();
        lector.limitarEn(FB_UNO);
        assertThatThrownBy(() -> publicaciones(FB_UNO)).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(((FalloMeta.NoDisponible) e).esLimiteDeUso()).isTrue());

        lector.restablecer();
        lector.simularClaveInvalida(true);
        assertThatThrownBy(lector::cuentas).isInstanceOf(FalloMeta.ClaveInvalida.class);

        LectorDeContenidoFalso porPropiedad = new LectorDeContenidoFalso(Clock.fixed(AHORA, ZoneOffset.UTC), Set.of(IG_EN_SILENCIO));
        assertThatThrownBy(() -> porPropiedad.publicaciones(porPropiedad.cuentas().get(2), HACE_12_MESES))
                .isInstanceOf(FalloMeta.NoDisponible.class);
    }
}
