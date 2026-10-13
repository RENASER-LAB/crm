package com.renaser.crm.renaser_crm.redes.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Cifra;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.InteraccionesFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.InteraccionesInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Medio;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.PerfilInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Publico;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Red;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ResumenInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.TipoPublicacion;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Los tipos de la ficha (specs/008, T013): la invariante de {@link Cifra} (un valor o un motivo, FR-005)
 * y que una ficha va y vuelve por Jackson igual, que es lo que guarda la copia (research R8).
 */
class FichaPublicacionTest {

    /** Como el de la aplicación: {@code default-property-inclusion: non_null}. */
    private static final ObjectMapper JSON = JsonMapper.builder()
            .changeDefaultPropertyInclusion(i -> i.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();

    private static final Instant LEIDA = Instant.parse("2026-10-12T15:00:00Z");

    static FichaInstagram reel() {
        return new FichaInstagram(LEIDA, false, null, Red.INSTAGRAM, "M1", "17841400000000001", "renaser.prueba",
                TipoPublicacion.REEL, Instant.parse("2026-10-01T12:30:00Z"), "https://www.instagram.com/reel/M1/",
                "Primera línea\n<b>segunda</b>", List.of(new Medio(TipoMedio.VIDEO, "https://cdn/v.mp4", "https://cdn/m.jpg")),
                new ResumenInstagram(Cifra.organicoYPromocion(1800, 2400), Cifra.de(1500), Cifra.de(90),
                        Cifra.noDisponible(Motivo.TIPO), Cifra.noDisponible(Motivo.TIPO),
                        Cifra.noDisponible(Motivo.SIN_DATO, "Meta solo lo da si se publicó también en Facebook")),
                new InteraccionesInstagram(Cifra.de(61), Cifra.de(4), Cifra.de(12), Cifra.de(9), Cifra.de(0)),
                new PerfilInstagram(Cifra.noDisponible(Motivo.TIPO), Desglose.noDisponible(Motivo.TIPO, null)),
                new ReproduccionInstagram(Cifra.de(7350), Cifra.de(13_230_000L), Cifra.de(83.3)),
                List.of(AvisoFicha.ME_GUSTA_OCULTOS));
    }

    static FichaFacebook video() {
        return new FichaFacebook(LEIDA, false, null, Red.FACEBOOK, "111_222", "111", "Página de prueba uno",
                TipoFacebook.VIDEO, Instant.parse("2026-10-05T20:00:00Z"), "https://www.facebook.com/111/posts/222",
                "Un video", List.of(new Medio(TipoMedio.VIDEO, null, "https://cdn/f.jpg")), false,
                new ResumenFacebook(Cifra.de(5400), Cifra.de(3100), Cifra.de(140),
                        Cifra.noDisponible(Motivo.SIN_CONFIRMAR, "Falta ver el tipo en una publicación con enlace"),
                        Cifra.de(77)),
                new Publico(Desglose.de(Map.of("seguidores", 1200, "otros", 4200)),
                        Desglose.de(Map.of("organico", 5400))),
                new InteraccionesFacebook(Desglose.de(Map.of("like", 100, "love", 20)), Cifra.de(18), Cifra.de(2),
                        Cifra.noDisponible(Motivo.RED), Cifra.noDisponible(Motivo.RED)),
                new ReproduccionFacebook(Cifra.de(9100), Cifra.de(800), Cifra.de(7_280_000L),
                        Desglose.noDisponible(Motivo.MINIMO_PERSONAS, null),
                        Desglose.de(List.of(new Parte("PE", 6_000_000L), new Parte("CL", 1_280_000L)))),
                List.of());
    }

    @Nested
    @DisplayName("Cifra: un valor o un motivo")
    class Invariante {

        @Test
        @DisplayName("un valor, o un motivo con su detalle")
        void valida() {
            assertThat(Cifra.de(12).valor()).isEqualTo(12L);
            assertThat(Cifra.noDisponible(Motivo.FALLO_META, "Meta no respondió").detalle()).isEqualTo("Meta no respondió");
            assertThat(Cifra.deOSino(null, Motivo.TIPO, null).motivo()).isEqualTo(Motivo.TIPO);
            assertThat(Cifra.deOSino(5L, Motivo.TIPO, null).valor()).isEqualTo(5L);
        }

        @Test
        @DisplayName("nunca los dos ni ninguno; sin valor no hay promoción, y sin motivo no hay detalle")
        void invalida() {
            assertThatThrownBy(() -> new Cifra(1, null, Motivo.TIPO, null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Cifra(null, null, null, null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Cifra(null, 5, Motivo.TIPO, null)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new Cifra(1, null, null, "detalle")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> Cifra.de(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Cifra.noDisponible(null)).isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> Cifra.de(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        @DisplayName("los enteros son Long y los porcentajes Double, vengan como vengan")
        void numeros() {
            assertThat(Cifra.de(1200)).isEqualTo(Cifra.de(1200L));
            assertThat(Cifra.de(new java.math.BigDecimal("1200.00")).valor()).isEqualTo(1200L);
            assertThat(Cifra.de(83.3).valor()).isEqualTo(83.3);
            assertThat(Cifra.de(83.0f).valor()).isEqualTo(83.0);
        }

        @Test
        @DisplayName("con promoción solo si el total es distinto del orgánico (FR-015)")
        void promocion() {
            assertThat(Cifra.organicoYPromocion(1800, 2400).conPromocion()).isEqualTo(2400L);
            assertThat(Cifra.organicoYPromocion(1800, 1800L).conPromocion()).isNull();
            assertThat(Cifra.organicoYPromocion(1800, null).conPromocion()).isNull();
        }
    }

    @Test
    @DisplayName("un desglose va de mayor a menor; con motivo no lleva partes")
    void desglose() {
        Map<String, Integer> reacciones = new LinkedHashMap<>();
        reacciones.put("wow", 3);
        reacciones.put("like", 120);
        reacciones.put("love", 3);
        assertThat(Desglose.de(reacciones).partes()).extracting(Parte::clave).containsExactly("like", "wow", "love");
        assertThat(Desglose.de(List.of()).partes()).isEmpty();
        assertThat(Desglose.de(List.of()).motivo()).as("vacío sin motivo: Meta dijo que no hubo nada").isNull();
        assertThatThrownBy(() -> new Desglose(List.of(new Parte("PE", 1)), Motivo.MINIMO_PERSONAS, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("la red la fija el tipo de ficha, y lo obligatorio no puede faltar")
    void red() {
        FichaInstagram ficha = reel();
        assertThat(new FichaInstagram(LEIDA, false, null, Red.FACEBOOK, "M1", null, null, TipoPublicacion.POST, null,
                null, null, null, ficha.resumen(), ficha.interacciones(), ficha.perfil(), null, null).red())
                .isEqualTo(Red.INSTAGRAM);
        assertThat(video().red()).isEqualTo(Red.FACEBOOK);
        assertThatThrownBy(() -> new FichaInstagram(LEIDA, false, null, null, "M1", null, null, TipoPublicacion.POST,
                null, null, null, null, null, ficha.interacciones(), ficha.perfil(), null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("una ficha de Instagram va y vuelve por Jackson igual, y sin campos de más")
    void jacksonInstagram() {
        FichaInstagram ficha = reel();
        String texto = JSON.writeValueAsString(ficha);

        assertThat(JSON.readValue(texto, FichaInstagram.class)).isEqualTo(ficha);
        assertThat(texto).contains("\"red\":\"INSTAGRAM\"").contains("\"valor\":83.3").contains("\"conPromocion\":2400")
                .contains("\"motivo\":\"SIN_DATO\"").doesNotContain("tieneFalloMeta").doesNotContain("null");
    }

    @Test
    @DisplayName("una ficha de Facebook, y su copia, van y vuelven por Jackson igual")
    void jacksonFacebook() {
        FichaFacebook copia = video().comoCopia("Meta no respondió");
        String texto = JSON.writeValueAsString(copia);

        FichaFacebook leida = JSON.readValue(texto, FichaFacebook.class);
        assertThat(leida).isEqualTo(copia);
        assertThat(leida.copia()).isTrue();
        assertThat(leida.copiaMotivo()).isEqualTo("Meta no respondió");
        assertThat(leida.reproduccion().tiempoPorPais().partes()).extracting(Parte::valor).containsExactly(6_000_000L, 1_280_000L);
        assertThat(texto).contains("\"tipo\":\"VIDEO\"").contains("\"motivo\":\"SIN_CONFIRMAR\"");
    }

    @Test
    @DisplayName("tieneFalloMeta: solo si alguna cifra o desglose quedó con FALLO_META")
    void falloMeta() {
        assertThat(reel().tieneFalloMeta()).isFalse();
        assertThat(video().tieneFalloMeta()).isFalse();

        FichaInstagram r = reel();
        FichaInstagram conFallo = new FichaInstagram(r.generadoEn(), false, null, r.red(), r.id(), r.igId(), r.usuario(),
                r.tipo(), r.publicadaEn(), r.enlace(), r.texto(), r.medios(), r.resumen(), r.interacciones(), r.perfil(),
                new ReproduccionInstagram(Cifra.noDisponible(Motivo.FALLO_META, "caída"), Cifra.de(1), Cifra.de(2)),
                r.avisos());
        assertThat(conFallo.tieneFalloMeta()).isTrue();

        FichaFacebook v = video();
        FichaFacebook publicoCaido = new FichaFacebook(v.generadoEn(), false, null, v.red(), v.id(), v.paginaId(),
                v.paginaNombre(), v.tipo(), v.publicadaEn(), v.enlace(), v.texto(), v.medios(), v.compartida(),
                v.resumen(), new Publico(Desglose.noDisponible(Motivo.FALLO_META, "caída"), null), v.interacciones(),
                null, v.avisos());
        assertThat(publicoCaido.tieneFalloMeta()).isTrue();
    }

    @Test
    @DisplayName("comoCopia solo cambia la marca de copia")
    void comoCopia() {
        FichaInstagram ficha = reel();
        FichaInstagram copia = ficha.comoCopia("límite de uso");

        assertThat(copia.copia()).isTrue();
        assertThat(copia.copiaMotivo()).isEqualTo("límite de uso");
        assertThat(copia.generadoEn()).isEqualTo(ficha.generadoEn());
        assertThat(copia.resumen()).isEqualTo(ficha.resumen());
    }
}
