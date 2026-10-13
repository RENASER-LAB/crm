package com.renaser.crm.renaser_crm.redes.infraestructura;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.ALBUM;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.COMPARTIDA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.ENLACE;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.EVENTO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.FOTO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.OTRA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_UNO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.REEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.SIN_CIFRAS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.TEXTO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO_POCAS_PERSONAS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO_SIN_ANALYZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.AvisoFicha;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Desglose;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.FichaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Motivo;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Parte;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.Red;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.ReproduccionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.FichaPublicacion.TipoMedio;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.DatosPagina;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Dia;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PaginaFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.PublicacionFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Rango;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook.Serie;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.Fallo;

/** El lector falso de Facebook de dev y de las pruebas (specs/008, T028; las fichas, T035; el resumen, T041). */
class LectorFacebookFalsoTest {

    private static final Instant AHORA = Instant.parse("2026-10-13T15:00:00Z");
    private final LectorFacebookFalso lector = new LectorFacebookFalso(Clock.fixed(AHORA, ZoneOffset.UTC));

    private PublicacionFacebook de(List<PublicacionFacebook> lista, String id) {
        return lista.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("dos páginas ficticias, con los ids de las de Instagram, foto SVG en data: y la dos sin ANALYZE")
    void paginas() {
        List<PaginaFacebook> paginas = lector.paginas();

        assertThat(paginas).extracting(PaginaFacebook::paginaId).containsExactly(PAGINA_UNO, PAGINA_DOS);
        assertThat(paginas).extracting(PaginaFacebook::nombre)
                .containsExactly("Página de prueba uno", "Página de prueba dos");
        assertThat(paginas).extracting(PaginaFacebook::puedeVerEstadisticas).containsExactly(true, false);
        assertThat(paginas).allSatisfy(p -> assertThat(p.foto()).startsWith("data:image/svg+xml,"));
        assertThat(PAGINA_UNO).isEqualTo(LectorInstagramFalso.PAGINA_UNO);
    }

    @Test
    @DisplayName("la página uno tiene una publicación de cada tipo, con ids {paginaId}_{n}")
    void tiposDeLaPaginaUno() {
        List<PublicacionFacebook> lista = lector.publicaciones(PAGINA_UNO, true);

        assertThat(lista).hasSize(12).allSatisfy(p -> assertThat(p.id()).matches(PAGINA_UNO + "_\\d+"));
        assertThat(lista).extracting(PublicacionFacebook::tipo).contains(TipoFacebook.values());
        assertThat(lista.stream().filter(p -> p.tipo() == TipoFacebook.FOTO).count()).as("foto, álbum, portada…")
                .isGreaterThanOrEqualTo(3);
        assertThat(lista).allSatisfy(p -> {
            assertThat(p.publicadaEn()).isBefore(AHORA);
            assertThat(p.enlace()).startsWith("https://www.facebook.com/");
            assertThat(p.compartidos()).as("compartidos ausentes son 0, nunca nulos").isNotNull();
        });
        assertThat(de(lista, FOTO).publicadaEn()).as("una de menos de 48 horas")
                .isAfter(AHORA.minus(Duration.ofHours(48)));
        assertThat(de(lista, TEXTO).texto()).as("el texto va tal cual; la consola lo pinta como texto")
                .contains("<b>");
    }

    @Test
    @DisplayName("las cifras de Meta Insights: con valor en la uno; nulas (nunca 0) en la compartida y en la que Meta no dio")
    void cifras() {
        List<PublicacionFacebook> lista = lector.publicaciones(PAGINA_UNO, true);

        PublicacionFacebook foto = de(lista, FOTO);
        assertThat(foto.espectadores()).isEqualTo(640L);
        assertThat(foto.visualizaciones()).isGreaterThan(foto.espectadores());
        assertThat(foto.clics()).isNotNull();
        assertThat(de(lista, VIDEO_POCAS_PERSONAS).espectadores()).isLessThan(100L);

        PublicacionFacebook compartida = de(lista, COMPARTIDA);
        assertThat(compartida.compartida()).isTrue();
        assertThat(compartida.visualizaciones()).isNull();
        assertThat(compartida.espectadores()).isNull();
        assertThat(compartida.clics()).isNull();
        assertThat(compartida.reacciones()).as("las del objeto, sí").isPositive();

        assertThat(de(lista, SIN_CIFRAS).espectadores()).isNull();
        assertThat(lista).filteredOn(p -> !p.id().equals(COMPARTIDA)).noneMatch(PublicacionFacebook::compartida);
    }

    @Test
    @DisplayName("sin ANALYZE (la dos, o sin estadísticas pedidas) no hay cifras de Meta Insights; las del objeto, sí")
    void sinEstadisticas() {
        assertThat(lector.publicaciones(PAGINA_DOS, true)).hasSize(3).allSatisfy(p -> {
            assertThat(p.id()).startsWith(PAGINA_DOS + "_");
            assertThat(p.visualizaciones()).isNull();
            assertThat(p.espectadores()).isNull();
            assertThat(p.clics()).isNull();
            assertThat(p.reacciones()).isNotNull();
            assertThat(p.comentarios()).isNotNull();
        });
        assertThat(lector.publicaciones(PAGINA_UNO, false)).allSatisfy(p -> assertThat(p.espectadores()).isNull());
    }

    @Test
    @DisplayName("simular: faltan permisos, Meta caída, clave inválida; una página que no lee la clave no es de nadie")
    void fallos() {
        assertThatThrownBy(() -> lector.publicaciones("123", true)).isInstanceOf(FalloMeta.NoDisponible.class);

        lector.simular(Fallo.FALTAN_PERMISOS);
        assertThatThrownBy(lector::paginas).isInstanceOf(FalloMeta.NoDisponible.class)
                .satisfies(e -> assertThat(((FalloMeta.NoDisponible) e).codigoMeta()).isEqualTo(200));
        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> lector.publicaciones(PAGINA_UNO, true)).isInstanceOf(FalloMeta.NoDisponible.class)
                .hasMessage("Meta no respondió (simulado).");
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThatThrownBy(lector::paginas).isInstanceOf(FalloMeta.ClaveInvalida.class);

        lector.simular(null);
        assertThat(lector.paginas()).hasSize(2);
    }

    // ------------------------------------------------------------------ las fichas (T035)

    private static long suma(Desglose d) {
        return d.partes().stream().mapToLong(p -> p.valor().longValue()).sum();
    }

    private static List<Long> valores(Desglose d) {
        return d.partes().stream().map(p -> p.valor().longValue()).toList();
    }

    @Test
    @DisplayName("ficha: cada publicación de las dos páginas tiene la suya (salvo la borrada), con el id, el tipo y la fecha de su fila")
    void unaFichaPorPublicacion() {
        for (String pagina : List.of(PAGINA_UNO, PAGINA_DOS)) {
            for (PublicacionFacebook fila : lector.publicaciones(pagina, true)) {
                if (fila.id().equals(BORRADA)) continue;
                FichaFacebook ficha = lector.ficha(pagina, fila.id(), pagina.equals(PAGINA_UNO));
                assertThat(ficha.id()).isEqualTo(fila.id());
                assertThat(ficha.paginaId()).isEqualTo(pagina);
                assertThat(ficha.paginaNombre()).as("lo pone el servicio").isNull();
                assertThat(ficha.red()).isEqualTo(Red.FACEBOOK);
                assertThat(ficha.tipo()).isEqualTo(fila.tipo());
                assertThat(ficha.publicadaEn()).isEqualTo(fila.publicadaEn());
                assertThat(ficha.enlace()).isEqualTo(fila.enlace());
                assertThat(ficha.texto()).startsWith(fila.texto()).contains("\n");
                assertThat(ficha.compartida()).isEqualTo(fila.compartida());
                assertThat(ficha.generadoEn()).isEqualTo(AHORA);
                assertThat(ficha.copia()).isFalse();
                assertThat(ficha.interacciones().guardados().motivo()).isEqualTo(Motivo.RED);
                assertThat(ficha.interacciones().seguidores().motivo()).isEqualTo(Motivo.RED);
                assertThat(ficha.resumen().clicsEnlace().valor()).as("nunca un valor mientras V3 siga abierta").isNull();
                assertThat(ficha.reproduccion() != null)
                        .isEqualTo(fila.tipo() == TipoFacebook.VIDEO || fila.tipo() == TipoFacebook.REEL);
            }
        }
    }

    @Test
    @DisplayName("ficha de la foto: las cifras de su fila, interacciones = suma, clics en el enlace SIN_CONFIRMAR y RED en guardados y seguidores")
    void fichaFoto() {
        PublicacionFacebook fila = de(lector.publicaciones(PAGINA_UNO, true), FOTO);
        FichaFacebook ficha = lector.ficha(PAGINA_UNO, FOTO, true);

        assertThat(ficha.tipo()).isEqualTo(TipoFacebook.FOTO);
        assertThat(ficha.resumen().visualizaciones().valor()).isEqualTo(fila.visualizaciones());
        assertThat(ficha.resumen().espectadores().valor()).isEqualTo(640L);
        assertThat(ficha.resumen().clicsTotal().valor()).isEqualTo(fila.clics());
        assertThat(ficha.resumen().interacciones().valor())
                .isEqualTo(fila.reacciones() + fila.comentarios() + fila.compartidos());
        assertThat(ficha.resumen().clicsEnlace().motivo()).isEqualTo(Motivo.SIN_CONFIRMAR);
        assertThat(ficha.resumen().clicsEnlace().detalle()).isNotBlank();

        assertThat(suma(ficha.interacciones().reacciones())).isEqualTo(fila.reacciones());
        assertThat(ficha.interacciones().reacciones().partes()).extracting(Parte::clave).first().isEqualTo("like");
        assertThat(valores(ficha.interacciones().reacciones())).isSortedAccordingTo((a, b) -> Long.compare(b, a));
        assertThat(ficha.interacciones().comentarios().valor()).isEqualTo(fila.comentarios());
        assertThat(ficha.interacciones().compartidos().valor()).isEqualTo(3L);

        assertThat(ficha.publico().seguidoresFrenteAOtros().partes()).extracting(Parte::clave)
                .containsExactlyInAnyOrder("seguidores", "otros");
        assertThat(suma(ficha.publico().seguidoresFrenteAOtros())).isEqualTo(fila.visualizaciones());
        assertThat(ficha.publico().organicoFrenteAAnuncios().partes()).extracting(Parte::clave)
                .containsExactly("organico", "anuncios");
        assertThat(suma(ficha.publico().organicoFrenteAAnuncios())).isEqualTo(fila.visualizaciones());

        assertThat(ficha.reproduccion()).as("una foto no tiene reproducción").isNull();
        assertThat(ficha.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.IMAGEN);
            assertThat(m.url()).startsWith("data:image/svg+xml,");
        });
        assertThat(ficha.avisos()).isEmpty();
        assertThat(ficha.tieneFalloMeta()).isFalse();

        assertThat(lector.ficha(PAGINA_UNO, EVENTO, true).publico().organicoFrenteAAnuncios().partes())
                .as("sin promoción, «anuncios» es 0 (decisión del 13/10, como V8)")
                .containsExactly(new Parte("organico", 1552L), new Parte("anuncios", 0L));
    }

    @Test
    @DisplayName("ficha: el álbum con tres imágenes, el texto sin ninguna, y el enlace, el evento y la otra con la suya")
    void fichaMedios() {
        assertThat(lector.ficha(PAGINA_UNO, ALBUM, true).medios()).hasSize(3)
                .allSatisfy(m -> assertThat(m.tipo()).isEqualTo(TipoMedio.IMAGEN));
        FichaFacebook texto = lector.ficha(PAGINA_UNO, TEXTO, true);
        assertThat(texto.medios()).isEmpty();
        assertThat(texto.texto()).contains("<b>");
        assertThat(texto.avisos()).doesNotContain(AvisoFicha.IMAGEN_NO_DISPONIBLE);
        assertThat(lector.ficha(PAGINA_UNO, ENLACE, true).tipo()).isEqualTo(TipoFacebook.ENLACE);
        assertThat(lector.ficha(PAGINA_UNO, EVENTO, true).tipo()).isEqualTo(TipoFacebook.EVENTO);
        assertThat(lector.ficha(PAGINA_UNO, OTRA, true).tipo()).isEqualTo(TipoFacebook.OTRO);
        assertThat(List.of(ENLACE, EVENTO, OTRA)).allSatisfy(id -> assertThat(lector.ficha(PAGINA_UNO, id, true)
                .medios()).singleElement().satisfies(m -> assertThat(m.url()).isNotNull()));
    }

    @Test
    @DisplayName("ficha de un video: reproducción en ms y el tiempo visto por edad y sexo y por país; con menos de 100, MINIMO_PERSONAS")
    void fichaVideos() {
        FichaFacebook video = lector.ficha(PAGINA_UNO, VIDEO, true);
        ReproduccionFacebook r = video.reproduccion();
        assertThat(r.tiempoMedio().valor()).isEqualTo(14_200L);
        assertThat(r.reproducciones3s().valor()).isNotNull();
        assertThat(r.tiempoTotal().valor()).isEqualTo(14_200L * r.reproducciones3s().valor().longValue());
        assertThat(r.tiempoPorEdadYSexo().partes()).extracting(Parte::clave).first().isEqualTo("F.25-34");
        assertThat(r.tiempoPorEdadYSexo().partes()).extracting(Parte::clave).contains("U.55-64");
        assertThat(suma(r.tiempoPorEdadYSexo())).isEqualTo(r.tiempoTotal().valor());
        assertThat(r.tiempoPorPais().partes()).extracting(Parte::clave).first().isEqualTo("PE");
        assertThat(video.medios()).singleElement().satisfies(m -> {
            assertThat(m.tipo()).isEqualTo(TipoMedio.VIDEO);
            assertThat(m.miniatura()).startsWith("data:image/svg+xml,");
        });

        ReproduccionFacebook pocas = lector.ficha(PAGINA_UNO, VIDEO_POCAS_PERSONAS, true).reproduccion();
        assertThat(pocas.tiempoMedio().valor()).as("la reproducción sí la da").isNotNull();
        assertThat(pocas.tiempoPorEdadYSexo().motivo()).isEqualTo(Motivo.MINIMO_PERSONAS);
        assertThat(pocas.tiempoPorEdadYSexo().partes()).isEmpty();
        assertThat(pocas.tiempoPorPais().motivo()).isEqualTo(Motivo.MINIMO_PERSONAS);
    }

    @Test
    @DisplayName("ficha de la compartida (FR-023): todas sus cifras con COMPARTIDA, nunca un 0; guardados y seguidores RED; el aviso")
    void fichaCompartida() {
        FichaFacebook ficha = lector.ficha(PAGINA_UNO, COMPARTIDA, true);

        assertThat(ficha.compartida()).isTrue();
        assertThat(ficha.avisos()).containsExactly(AvisoFicha.COMPARTIDA);
        assertThat(List.of(ficha.resumen().visualizaciones(), ficha.resumen().espectadores(),
                ficha.resumen().interacciones(), ficha.resumen().clicsEnlace(), ficha.resumen().clicsTotal(),
                ficha.interacciones().comentarios(), ficha.interacciones().compartidos()))
                .allSatisfy(c -> {
                    assertThat(c.valor()).isNull();
                    assertThat(c.motivo()).isEqualTo(Motivo.COMPARTIDA);
                });
        assertThat(List.of(ficha.publico().seguidoresFrenteAOtros(), ficha.publico().organicoFrenteAAnuncios(),
                ficha.interacciones().reacciones())).allSatisfy(d -> {
                    assertThat(d.partes()).isEmpty();
                    assertThat(d.motivo()).isEqualTo(Motivo.COMPARTIDA);
                });
        assertThat(ficha.interacciones().guardados().motivo()).isEqualTo(Motivo.RED);
        assertThat(ficha.medios()).as("la vista previa sí").hasSize(1);
    }

    @Test
    @DisplayName("ficha del reel: lo de video_insights con PERMISO (no se pide pages_manage_engagement) y su aviso; lo demás, con valor")
    void fichaReel() {
        FichaFacebook ficha = lector.ficha(PAGINA_UNO, REEL, true);

        assertThat(ficha.tipo()).isEqualTo(TipoFacebook.REEL);
        assertThat(ficha.avisos()).containsExactly(AvisoFicha.REEL_SIN_PERMISO_DE_GESTION);
        assertThat(ficha.resumen().espectadores().valor()).isEqualTo(1650L);
        ReproduccionFacebook r = ficha.reproduccion();
        assertThat(List.of(r.tiempoMedio(), r.reproducciones3s(), r.tiempoTotal()))
                .allSatisfy(c -> assertThat(c.motivo()).isEqualTo(Motivo.PERMISO));
        assertThat(r.tiempoPorEdadYSexo().motivo()).isEqualTo(Motivo.PERMISO);
        assertThat(r.tiempoMedio().detalle()).contains("pages_manage_engagement");
    }

    @Test
    @DisplayName("ficha sin ANALYZE (la página dos, o sin estadísticas pedidas): PERMISO en lo de Meta Insights, las del objeto y la vista previa sí")
    void fichaSinAnalyze() {
        FichaFacebook video = lector.ficha(PAGINA_DOS, VIDEO_SIN_ANALYZE, false);
        assertThat(video.avisos()).containsExactly(AvisoFicha.SIN_PERMISO_ESTADISTICAS);
        assertThat(List.of(video.resumen().visualizaciones(), video.resumen().espectadores(),
                video.resumen().clicsTotal(), video.resumen().clicsEnlace(), video.reproduccion().tiempoMedio()))
                .allSatisfy(c -> assertThat(c.motivo()).isEqualTo(Motivo.PERMISO));
        assertThat(video.reproduccion().tiempoPorPais().motivo()).isEqualTo(Motivo.PERMISO);
        assertThat(video.interacciones().reacciones().motivo()).isEqualTo(Motivo.PERMISO);
        assertThat(video.publico().seguidoresFrenteAOtros().motivo()).isEqualTo(Motivo.PERMISO);
        PublicacionFacebook fila = de(lector.publicaciones(PAGINA_DOS, false), VIDEO_SIN_ANALYZE);
        assertThat(video.interacciones().comentarios().valor()).isEqualTo(fila.comentarios());
        assertThat(video.resumen().interacciones().valor())
                .isEqualTo(fila.reacciones() + fila.comentarios() + fila.compartidos());
        assertThat(video.medios()).hasSize(1);

        assertThat(lector.ficha(PAGINA_UNO, FOTO, false).resumen().espectadores().motivo())
                .as("la página uno pedida sin estadísticas, igual").isEqualTo(Motivo.PERMISO);
    }

    @Test
    @DisplayName("ficha de la que Meta no dio cifras: FALLO_META en lo de Meta Insights (no pisa una copia), y las del objeto sí")
    void fichaSinCifras() {
        FichaFacebook ficha = lector.ficha(PAGINA_UNO, SIN_CIFRAS, true);

        assertThat(ficha.resumen().espectadores().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.resumen().espectadores().detalle()).isNotBlank();
        assertThat(ficha.interacciones().reacciones().motivo()).isEqualTo(Motivo.FALLO_META);
        assertThat(ficha.resumen().interacciones().valor()).isNotNull();
        assertThat(ficha.resumen().clicsEnlace().motivo()).isEqualTo(Motivo.SIN_CONFIRMAR);
        assertThat(ficha.tieneFalloMeta()).isTrue();
    }

    @Test
    @DisplayName("ficha: la borrada (sale en la lista), un número fuera de la lista y el id de otra página son PublicacionNoExiste; los fallos simulados")
    void fichaBorradaYFallos() {
        assertThat(lector.publicaciones(PAGINA_UNO, true)).extracting(PublicacionFacebook::id).contains(BORRADA);
        assertThatThrownBy(() -> lector.ficha(PAGINA_UNO, BORRADA, true)).isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(PAGINA_UNO, PAGINA_UNO + "_13", true))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(PAGINA_UNO, PAGINA_DOS + "_1", true))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(PAGINA_DOS, PAGINA_DOS + "_4", false))
                .isInstanceOf(PublicacionNoExiste.class);
        assertThatThrownBy(() -> lector.ficha(PAGINA_UNO, "uno-1", true)).isInstanceOf(PublicacionNoExiste.class);

        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> lector.ficha(PAGINA_UNO, FOTO, true)).isInstanceOf(FalloMeta.NoDisponible.class);
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThatThrownBy(() -> lector.ficha(PAGINA_UNO, FOTO, true)).isInstanceOf(FalloMeta.ClaveInvalida.class);
    }

    // ------------------------------------------------------------------ el resumen de la página (T041)

    /** El rango del servicio: los últimos {@code dias} hasta ahora y el anterior de la misma duración. */
    private static Rango rango(int dias) {
        Instant desde = AHORA.minus(Duration.ofDays(dias));
        return new Rango(desde.minus(Duration.ofDays(dias)), desde, AHORA);
    }

    private static long suma(Serie<Long> serie, Instant desde, Instant hasta) {
        return serie.dias().stream().filter(d -> d.fin().isAfter(desde) && !d.fin().isAfter(hasta))
                .mapToLong(Dia::valor).sum();
    }

    @Test
    @DisplayName("resumen de la página uno: 60 días con 30 (el periodo y el anterior), por su fin; visualizaciones que suben y visitas que bajan")
    void resumenTreintaDias() {
        Rango r = rango(30);
        DatosPagina datos = lector.datosPagina(PAGINA_UNO, r, false, true);

        assertThat(datos.conEstadisticas()).isTrue();
        assertThat(datos.seguidores()).isEqualTo(LectorFacebookFalso.SEGUIDORES_UNO);
        for (Serie<Long> serie : List.of(datos.visualizaciones(), datos.interacciones(), datos.visitas(),
                datos.reproducciones3s(), datos.tiempoVideo(), datos.clicsAcciones(), datos.seguidoresGanados(),
                datos.seguidoresPerdidos())) {
            assertThat(serie.motivo()).isNull();
            assertThat(serie.dias()).hasSize(60);
            assertThat(serie.dias().getFirst().fin()).isAfter(r.desdeAnterior());
            assertThat(serie.dias().getLast().fin()).isEqualTo(AHORA);
            assertThat(serie.dias()).allMatch(d -> d.valor() >= 0);
        }
        assertThat(datos.espectadoresSemana()).as("solo con 7 días").isNull();
        assertThat(datos.reacciones().dias()).hasSize(60);

        assertThat(suma(datos.visualizaciones(), r.desde(), r.hasta()))
                .as("el periodo gana al anterior").isGreaterThan(suma(datos.visualizaciones(), r.desdeAnterior(), r.desde()));
        assertThat(suma(datos.visitas(), r.desde(), r.hasta()))
                .as("y las visitas bajan un poco").isLessThan(suma(datos.visitas(), r.desdeAnterior(), r.desde()));
        assertThat(suma(datos.seguidoresGanados(), r.desde(), r.hasta()))
                .isGreaterThan(suma(datos.seguidoresPerdidos(), r.desde(), r.hasta()));
        assertThat(datos.tiempoVideo().dias().getLast().valor()).as("en milisegundos")
                .isEqualTo(datos.reproducciones3s().dias().getLast().valor() * 9_500);
    }

    @Test
    @DisplayName("resumen: 7, 14 y 30 días dicen lo mismo de los días que comparten; los espectadores de la semana, solo si se piden y menos que la suma")
    void resumenPeriodosYEspectadores() {
        DatosPagina siete = lector.datosPagina(PAGINA_UNO, rango(7), true, true);
        DatosPagina catorce = lector.datosPagina(PAGINA_UNO, rango(14), false, true);
        DatosPagina treinta = lector.datosPagina(PAGINA_UNO, rango(30), false, true);

        assertThat(siete.visualizaciones().dias()).hasSize(14);
        assertThat(catorce.visualizaciones().dias()).hasSize(28);
        assertThat(siete.visualizaciones().dias()).isEqualTo(treinta.visualizaciones().dias().subList(46, 60));
        assertThat(catorce.seguidoresGanados().dias()).isEqualTo(treinta.seguidoresGanados().dias().subList(32, 60));
        assertThat(suma(siete.visualizaciones(), rango(7).desde(), AHORA))
                .as("cifras distintas por periodo").isLessThan(suma(treinta.visualizaciones(), rango(30).desde(), AHORA));

        Serie<Long> semana = siete.espectadoresSemana();
        assertThat(semana.motivo()).isNull();
        assertThat(semana.dias()).hasSize(14);
        assertThat(semana.dias()).extracting(Dia::fin).isEqualTo(siete.visualizaciones().dias().stream().map(Dia::fin).toList());
        assertThat(semana.dias().getLast().valor()).as("personas distintas: menos que las visualizaciones de la semana")
                .isPositive().isLessThan(suma(siete.visualizaciones(), rango(7).desde(), AHORA));
    }

    @Test
    @DisplayName("resumen: reacciones por día con días {}, el público del periodo, y once países (varios por debajo de 100) o vacíos con SIN_DATO")
    void resumenReaccionesPublicoYPaises() {
        Rango r = rango(7);
        DatosPagina datos = lector.datosPagina(PAGINA_UNO, r, true, true);

        assertThat(datos.reacciones().motivo()).isNull();
        assertThat(datos.reacciones().dias()).anyMatch(d -> d.valor().isEmpty());
        assertThat(datos.reacciones().dias()).anyMatch(d -> d.valor().containsKey("like") && d.valor().containsKey("love"));
        assertThat(datos.reacciones().dias()).allMatch(d -> d.valor().values().stream().allMatch(v -> v > 0));

        long vistas = suma(datos.visualizaciones(), r.desde(), r.hasta());
        assertThat(datos.publico().seguidoresFrenteAOtros().partes()).extracting(Parte::clave)
                .containsExactlyInAnyOrder("seguidores", "otros");
        assertThat(datos.publico().seguidoresFrenteAOtros().partes().stream().mapToLong(p -> p.valor().longValue())
                .sum()).isEqualTo(vistas);
        assertThat(datos.publico().organicoFrenteAAnuncios().partes()).extracting(Parte::clave)
                .containsExactly("organico", "anuncios");

        Desglose paises = datos.seguidoresPorPais();
        assertThat(paises.motivo()).isNull();
        assertThat(paises.partes()).hasSize(11);
        assertThat(paises.partes().getFirst()).isEqualTo(new Parte("PE", 1_302L));
        assertThat(paises.partes()).filteredOn(p -> p.valor().longValue() < 100).hasSizeGreaterThan(3);
        assertThat(paises.partes().stream().mapToLong(p -> p.valor().longValue()).sum())
                .isEqualTo(LectorFacebookFalso.SEGUIDORES_UNO);

        lector.simular(Fallo.PAISES_VACIOS);
        DatosPagina sinPaises = lector.datosPagina(PAGINA_UNO, r, true, true);
        assertThat(sinPaises.seguidoresPorPais().motivo()).isEqualTo(Motivo.SIN_DATO);
        assertThat(sinPaises.seguidoresPorPais().partes()).isEmpty();
        assertThat(sinPaises.visualizaciones()).as("lo demás sigue igual").isEqualTo(datos.visualizaciones());
    }

    @Test
    @DisplayName("resumen: la página dos (sin ANALYZE) solo da sus seguidores; con estadísticas, Meta la niega; los fallos simulados")
    void resumenSinAnalyzeYFallos() {
        DatosPagina dos = lector.datosPagina(PAGINA_DOS, rango(30), false, false);
        assertThat(dos.conEstadisticas()).isFalse();
        assertThat(dos.seguidores()).isEqualTo(LectorFacebookFalso.SEGUIDORES_DOS);
        assertThat(dos.visualizaciones()).isNull();
        assertThat(dos.seguidoresPorPais()).isNull();
        assertThat(lector.datosPagina(PAGINA_UNO, rango(14), true, false).conEstadisticas()).isFalse();
        assertThatThrownBy(() -> lector.datosPagina(PAGINA_DOS, rango(7), true, true))
                .isInstanceOf(FalloMeta.NoDisponible.class);

        lector.simular(Fallo.META_CAIDA);
        assertThatThrownBy(() -> lector.datosPagina(PAGINA_UNO, rango(7), true, true))
                .isInstanceOf(FalloMeta.NoDisponible.class);
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThatThrownBy(() -> lector.datosPagina(PAGINA_UNO, rango(7), true, false))
                .isInstanceOf(FalloMeta.ClaveInvalida.class);
    }
}
