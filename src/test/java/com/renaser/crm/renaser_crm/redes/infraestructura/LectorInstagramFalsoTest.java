package com.renaser.crm.renaser_crm.redes.infraestructura;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_ANTIGUA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_CARRUSEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_ME_GUSTA_OCULTOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_POST;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_REEL;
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
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaInstagram;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Clave;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Publicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.TipoPublicacion;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.Totales;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/** El lector falso de dev y de las pruebas (specs/006, T007; desde la 008, T017, también las fichas). */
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

    // ------------------------------------------------------------------ las fichas (specs/008, T017)

    private Publicacion fila(String id) {
        return lector.publicaciones(IG_UNO).stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("el post: las cifras de su fila, perfil con acciones por tipo, sin reproducción y con promoción")
    void fichaPost() {
        FichaInstagram ficha = lector.ficha(IG_UNO, FICHA_POST);
        Publicacion fila = fila(FICHA_POST);

        assertThat(ficha.tipo()).isEqualTo(TipoPublicacion.POST);
        assertThat(ficha.igId()).isEqualTo(IG_UNO);
        assertThat(ficha.texto()).startsWith(fila.texto() + "\n").contains("<b>");
        assertThat(ficha.publicadaEn()).isEqualTo(fila.publicadaEn());
        assertThat(ficha.enlace()).isEqualTo(fila.enlace());
        assertThat(ficha.resumen().alcance().valor()).isEqualTo(fila.alcance());
        assertThat(ficha.resumen().visualizaciones().valor()).isEqualTo(fila.visualizaciones());
        assertThat(ficha.resumen().visualizaciones().conPromocion()).isEqualTo(fila.visualizaciones() + 900);
        assertThat(ficha.interacciones().meGusta().conPromocion()).isNotNull();
        assertThat(ficha.interacciones().guardados().valor()).isEqualTo(fila.guardados());
        assertThat(ficha.resumen().vistasEnFacebook().valor()).isNotNull();
        assertThat(ficha.perfil().visitas().valor()).isNotNull();
        assertThat(ficha.perfil().acciones().partes()).extracting(Parte::clave).first().isEqualTo("bio_link_clicked");
        assertThat(ficha.resumen().toquesEnlaceBio().valor())
                .isEqualTo(ficha.perfil().acciones().partes().getFirst().valor());
        assertThat(ficha.reproduccion()).isNull();
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.IMAGEN);
            assertThat(m.url()).startsWith("data:image/svg+xml,");
        });
        assertThat(ficha.avisos()).isEmpty();
        assertThat(ficha.tieneFalloMeta()).isFalse();
    }

    @Test
    @DisplayName("el carrusel: tres imágenes en orden, y sin vistas en Facebook si no se publicó allí (SIN_DATO)")
    void fichaCarrusel() {
        FichaInstagram ficha = lector.ficha(IG_UNO, FICHA_CARRUSEL);

        assertThat(ficha.tipo()).isEqualTo(TipoPublicacion.CARRUSEL);
        assertThat(ficha.medios()).hasSize(3).allMatch(m -> m.tipo() == TipoMedio.IMAGEN && m.url() != null);
        assertThat(ficha.medios().get(1).url()).contains("2%20de%203");
        assertThat(ficha.resumen().vistasEnFacebook().motivo()).isEqualTo(Motivo.SIN_DATO);
        assertThat(ficha.resumen().visualizaciones().conPromocion()).isNull();
        assertThat(ficha.reproduccion()).isNull();
    }

    @Test
    @DisplayName("el reel: reproducción en milisegundos y porcentaje; seguidores, toques y perfil «para este tipo»")
    void fichaReel() {
        FichaInstagram ficha = lector.ficha(IG_UNO, FICHA_REEL);

        assertThat(ficha.tipo()).isEqualTo(TipoPublicacion.REEL);
        assertThat(ficha.reproduccion().tiempoMedio().valor()).isEqualTo(6400L);
        assertThat(fila(FICHA_REEL).segundosMedios()).isEqualTo(6.4);
        assertThat(ficha.reproduccion().saltadoEn3s().valor()).isEqualTo(30.0);
        assertThat(ficha.reproduccion().tiempoTotal().valor()).isNotNull();
        assertThat(ficha.resumen().vistasEnFacebook().valor()).isNotNull();
        assertThat(ficha.resumen().toquesEnlaceBio().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.resumen().seguidores().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.perfil().visitas().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.perfil().acciones().motivo()).isEqualTo(Motivo.TIPO);
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.VIDEO);
            assertThat(m.miniatura()).isNotNull();
        });
    }

    @Test
    @DisplayName("con los me gusta ocultos, el aviso; la antigua, solo me gusta y comentarios, y lo demás ANTIGUEDAD")
    void fichaMeGustaOcultosYAntigua() {
        FichaInstagram ocultos = lector.ficha(IG_UNO, FICHA_ME_GUSTA_OCULTOS);
        assertThat(ocultos.avisos()).containsExactly(AvisoFicha.ME_GUSTA_OCULTOS);
        assertThat(ocultos.interacciones().meGusta().valor()).isNotNull();

        FichaInstagram antigua = lector.ficha(IG_UNO, FICHA_ANTIGUA);
        assertThat(antigua.avisos()).containsExactly(AvisoFicha.ANTIGUA_SIN_ESTADISTICAS);
        assertThat(antigua.interacciones().meGusta().valor()).isEqualTo(15L);
        assertThat(antigua.interacciones().comentarios().valor()).isEqualTo(2L);
        assertThat(antigua.resumen().alcance().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(antigua.resumen().vistasEnFacebook().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(antigua.reproduccion().tiempoMedio().motivo()).isEqualTo(Motivo.ANTIGUEDAD);
        assertThat(antigua.perfil().visitas().motivo()).as("es un reel").isEqualTo(Motivo.TIPO);
    }

    @Test
    @DisplayName("todas las de la lista abren, salvo la borrada; un id que no está, o de la otra cuenta, no")
    void fichasDeLaLista() {
        assertThat(lector.publicaciones(IG_UNO)).map(Publicacion::id).filteredOn(id -> !id.equals(FICHA_BORRADA))
                .allSatisfy(id -> assertThat(lector.ficha(IG_UNO, id).id()).isEqualTo(id));
        assertThat(lector.publicaciones(IG_DOS)).map(Publicacion::id)
                .allSatisfy(id -> assertThat(lector.ficha(IG_DOS, id).tipo()).isEqualTo(TipoPublicacion.POST));

        assertThatThrownBy(() -> lector.ficha(IG_UNO, FICHA_BORRADA)).isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(IG_UNO, "uno-13")).isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(IG_UNO, "otra")).isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(IG_UNO, "dos-1")).isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    @DisplayName("la ficha simula Meta caída y la clave inválida")
    void fichaConFallos() {
        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> lector.ficha(IG_UNO, FICHA_POST)).isInstanceOf(FalloMeta.NoDisponible.class);
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThatThrownBy(() -> lector.ficha(IG_UNO, FICHA_POST)).isInstanceOf(FalloMeta.ClaveInvalida.class);
    }

    @Test
    @DisplayName("specs/008, T027: los permisos de la clave nueva; «faltan permisos de Facebook» deja la clave válida e Instagram igual")
    void permisos() {
        assertThat(lector.estadoClave().permisos()).isEqualTo(LectorInstagramFalso.PERMISOS_CLAVE_NUEVA)
                .contains("read_insights", "pages_read_user_content");

        lector.simular(Fallo.FALTAN_PERMISOS_FACEBOOK);
        assertThat(lector.estadoClave().clave()).isEqualTo(Clave.VALIDA);
        assertThat(lector.estadoClave().permisos()).isEqualTo(LectorInstagramFalso.PERMISOS_CLAVE_DE_PRODUCCION)
                .doesNotContain("read_insights", "pages_read_user_content");
        assertThat(lector.cuentas()).hasSize(2);
        assertThat(lector.publicaciones(IG_UNO)).hasSize(12);

        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThat(lector.estadoClave().permisos()).isNull();
    }
}
