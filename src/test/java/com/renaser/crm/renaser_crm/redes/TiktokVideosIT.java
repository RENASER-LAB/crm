package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.TiktokConexionIT.BASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoVideoRepository;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideo;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokVideoRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;

/**
 * {@code GET /api/admin/redes/tiktok/videos} (specs/007, T044) con el falso y fotos sembradas: los vídeos por
 * vistas, las vistas ganadas, la marca del periodo, la copia sin portada y el título como texto plano.
 */
class TiktokVideosIT extends PruebaDeIntegracion {

    private static final String VIDEOS = BASE + "/videos";
    private static final ZoneId LIMA = ZoneId.of("America/Lima");

    @Autowired
    private ImplementacionTiktok implementacion;

    @Autowired
    private CacheTiktok cache;

    @Autowired
    private TiktokFotoCuentaRepository fotosCuenta;

    @Autowired
    private TiktokFotoVideoRepository fotosVideo;

    @Autowired
    private TiktokVideoRepository videos;

    private TiktokFalso falso;
    private LocalDate hoy;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso = (TiktokFalso) implementacion;
        falso.simular(Fallo.NINGUNO);
        cache.olvidar();
        hoy = LocalDate.now(reloj.withZone(LIMA));
    }

    private String cuerpo(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("en vivo: los 40 recientes de más a menos vistas, con portada y enlace; la marca del periodo por la fecha")
    void enVivo() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");

        mvc.perform(get(VIDEOS).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodo.dias").value(7))
                .andExpect(jsonPath("$.periodo.desde").value(hoy.minusDays(7).toString()))
                .andExpect(jsonPath("$.videos", hasSize(40)))
                .andExpect(jsonPath("$.videos[0].portada").isString())
                .andExpect(jsonPath("$.videos[0].enlace").isString())
                .andExpect(jsonPath("$.copia").value(false));

        String json = cuerpo(VIDEOS + "?dias=7");
        List<Number> vistas = JsonPath.read(json, "$.videos[*].vistas");
        assertThat(vistas.stream().map(Number::longValue).toList())
                .isSortedAccordingTo(Comparator.reverseOrder());
        // Las fotos de hoy son del mismo día que «ahora»: todavía no hay vistas ganadas.
        assertThat(JsonPath.<List<Object>>read(json, "$.videos[*].vistasGanadas")).isEmpty();
        List<String> publicados = JsonPath.read(json, "$.videos[*].publicadoEn");
        List<Boolean> enPeriodo = JsonPath.read(json, "$.videos[*].enPeriodo");
        for (int i = 0; i < publicados.size(); i++) {
            boolean dentro = !Instant.parse(publicados.get(i)).atZone(LIMA).toLocalDate().isBefore(hoy.minusDays(7));
            assertThat(enPeriodo.get(i)).as(publicados.get(i)).isEqualTo(dentro);
        }
        assertThat(enPeriodo).contains(true, false);
        assertThat(json).doesNotContain(TiktokFalso.OPEN_ID).doesNotContain("ACCESO-FALSO");
    }

    @Test
    @DisplayName("las vistas ganadas: las de ahora menos las de su primera foto del periodo")
    void vistasGanadas() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");   // la foto de hoy: los 40 vídeos ya existen
        TiktokFotoVideo deHoy = fotosVideo.findByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy).getFirst();
        fotosVideo.save(new TiktokFotoVideo(TiktokFalso.OPEN_ID, deHoy.getVideoId(), hoy.minusDays(10),
                deHoy.getVistas() - 900, null, null, null, Instant.now()));
        fotosVideo.save(new TiktokFotoVideo(TiktokFalso.OPEN_ID, deHoy.getVideoId(), hoy.minusDays(2),
                deHoy.getVistas() - 500, null, null, null, Instant.now()));
        String id = deHoy.getVideoId();

        String con7 = cuerpo(VIDEOS + "?dias=7");
        assertThat(JsonPath.<List<Number>>read(con7, "$.videos[?(@.id == '" + id + "')].vistasGanadas"))
                .singleElement().satisfies(n -> assertThat(n.longValue()).isEqualTo(500));

        String con14 = cuerpo(VIDEOS + "?dias=14");
        assertThat(JsonPath.<List<Number>>read(con14, "$.videos[?(@.id == '" + id + "')].vistasGanadas"))
                .singleElement().satisfies(n -> assertThat(n.longValue()).isEqualTo(900));
        assertThat(JsonPath.<List<Object>>read(con14, "$.videos[*].vistasGanadas")).hasSize(1);
    }

    @Test
    @DisplayName("TikTok caído: los vídeos de la última foto, sin portada, con el título tal cual (<b>&</b>) y sin inventar cifras")
    void copia() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        jdbc.sql("delete from crm.redes_tiktok_foto_video").update();
        jdbc.sql("delete from crm.redes_tiktok_foto_cuenta").update();
        LocalDate ayer = hoy.minusDays(1);
        Instant tomada = ayer.atTime(6, 0).atZone(LIMA).toInstant();
        fotosCuenta.save(new TiktokFotoCuenta(TiktokFalso.OPEN_ID, ayer, 12_000L, 180L, 250_000L, 45L,
                TiktokFalso.USUARIO, "Renaser Demo", tomada));
        videos.save(new TiktokVideo(TiktokFalso.OPEN_ID, "v-html", ayer.atTime(9, 0).atZone(LIMA).toInstant(),
                TiktokFalso.TITULO_CON_HTML, 30, "https://tiktok.example/@renaser_demo/video/v-html", tomada));
        videos.save(new TiktokVideo(TiktokFalso.OPEN_ID, "v-sin-cifras", ayer.minusDays(3).atStartOfDay(LIMA).toInstant(),
                null, null, null, tomada));
        fotosVideo.save(new TiktokFotoVideo(TiktokFalso.OPEN_ID, "v-html", ayer, 900L, 80L, 9L, 3L, tomada));
        fotosVideo.save(new TiktokFotoVideo(TiktokFalso.OPEN_ID, "v-sin-cifras", ayer, null, null, null, null, tomada));
        cache.olvidar();
        falso.simular(Fallo.CAIDO);

        mvc.perform(get(VIDEOS).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").isString())
                .andExpect(jsonPath("$.generadoEn").value(tomada.toString()))
                .andExpect(jsonPath("$.videos", hasSize(2)))
                .andExpect(jsonPath("$.videos[0].id").value("v-html"))
                .andExpect(jsonPath("$.videos[0].titulo").value("<b>&</b>"))
                .andExpect(jsonPath("$.videos[0].vistas").value(900))
                .andExpect(jsonPath("$.videos[0].compartidos").value(3))
                .andExpect(jsonPath("$.videos[0].portada").doesNotExist())
                .andExpect(jsonPath("$.videos[0].enPeriodo").value(true))
                .andExpect(jsonPath("$.videos[1].id").value("v-sin-cifras"))
                .andExpect(jsonPath("$.videos[1].vistas").doesNotExist())
                .andExpect(jsonPath("$.videos[1].titulo").doesNotExist())
                .andExpect(jsonPath("$.videos[1].vistasGanadas").doesNotExist())
                .andExpect(jsonPath("$.videos[1].enPeriodo").value(true));
    }

    @Test
    @DisplayName("sin conexión ni fotos: 409; dias fuera de 7, 14 o 30: 400")
    void errores() throws Exception {
        mvc.perform(get(VIDEOS))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("SIN_CONEXION"));

        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        mvc.perform(get(VIDEOS).param("dias", "15")).andExpect(status().isBadRequest());
    }
}
