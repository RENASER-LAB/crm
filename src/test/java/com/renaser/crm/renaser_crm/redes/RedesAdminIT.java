package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_CARRUSEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_POST;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_REEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedes;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;

/**
 * La API de Redes sociales con el lector falso (specs/006, T011): las tres rutas de lectura, la caché, la
 * copia guardada y los fallos de Meta. Con una clave configurada, para comprobar que no sale (SC-002).
 * Desde la 008 (T020), también la ficha de una publicación de Instagram.
 */
@TestPropertySource(properties = "renaser.redes.meta.token=" + RedesAdminIT.CLAVE)
class RedesAdminIT extends PruebaDeIntegracion {

    static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String BASE = "/api/admin/redes";

    @Autowired
    private LectorInstagramFalso lector;

    @Autowired
    private CacheRedes cache;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        lector.simular(Fallo.NINGUNO);
        cache.olvidar();
    }

    private String cuerpo(String url) throws Exception {
        return mvc.perform(get(url)).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("el estado dice el modo y si la clave vale")
    void estado() throws Exception {
        mvc.perform(get(BASE + "/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modo").value("fake"))
                .andExpect(jsonPath("$.clave").value("VALIDA"))
                .andExpect(jsonPath("$.venceEn").doesNotExist());

        lector.simular(Fallo.CLAVE_TEMPORAL);
        mvc.perform(get(BASE + "/estado").param("actualizar", "true"))
                .andExpect(jsonPath("$.clave").value("TEMPORAL"))
                .andExpect(jsonPath("$.venceEn").isString());
    }

    @Test
    @DisplayName("las cuentas, con la de por defecto (la primera si no está renaser.consulting)")
    void cuentas() throws Exception {
        mvc.perform(get(BASE + "/cuentas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cuentas", hasSize(2)))
                .andExpect(jsonPath("$.cuentas[0].usuario").value("cuenta.prueba.uno"))
                .andExpect(jsonPath("$.cuentas[0].seguidores").value(2360))
                .andExpect(jsonPath("$.porDefecto").value(IG_UNO))
                .andExpect(jsonPath("$.copia").value(false));
    }

    @Test
    @DisplayName("el resumen tiene la forma del contrato: periodo, cuenta, totales, serie, publicaciones y conversaciones")
    void resumen() throws Exception {
        mvc.perform(get(BASE + "/cuentas/" + IG_UNO + "/resumen").param("dias", "30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodo.dias").value(30))
                .andExpect(jsonPath("$.periodo.desde").isString())
                .andExpect(jsonPath("$.cuenta.usuario").value("cuenta.prueba.uno"))
                .andExpect(jsonPath("$.cuenta.publicaciones").value(148))
                .andExpect(jsonPath("$.totales.alcance").value(12300))
                .andExpect(jsonPath("$.anterior.alcance").isNumber())
                .andExpect(jsonPath("$.crecimientoSeguidores.neto").isNumber())
                .andExpect(jsonPath("$.serieAlcance", hasSize(30)))
                .andExpect(jsonPath("$.serieAlcance[0].fecha", matchesPattern("\\d{4}-\\d{2}-\\d{2}")))
                .andExpect(jsonPath("$.alcancePorFormato[0].tipo").value("REEL"))
                .andExpect(jsonPath("$.publicaciones", hasSize(12)))
                .andExpect(jsonPath("$.publicaciones[0].tipo").value("REEL"))
                .andExpect(jsonPath("$.publicaciones[0].publicadaEn", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")))
                .andExpect(jsonPath("$.publicaciones[11].alcance").doesNotExist())
                .andExpect(jsonPath("$.conversaciones.cantidad").value(23))
                .andExpect(jsonPath("$.copia").value(false));
    }

    @Test
    @DisplayName("con menos de 100 seguidores no hay crecimiento, y lo que Meta no da no viene (nunca un 0)")
    void cuentaPequena() throws Exception {
        mvc.perform(get(BASE + "/cuentas/" + IG_DOS + "/resumen").param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.crecimientoSeguidores").doesNotExist())
                .andExpect(jsonPath("$.totales.reposts").doesNotExist())
                .andExpect(jsonPath("$.totales.alcance").isNumber());
    }

    @Test
    @DisplayName("400 si el igId no son dígitos o el periodo no es 7, 14 o 30; 404 si la clave no lee esa cuenta")
    void validaciones() throws Exception {
        mvc.perform(get(BASE + "/cuentas/abc/resumen")).andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/cuentas/" + IG_UNO + "/resumen").param("dias", "90"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/cuentas/123/resumen")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("en 10 minutos responde de memoria aunque Meta se caiga; «actualizar» enseña la copia guardada")
    void cacheYCopia() throws Exception {
        String url = BASE + "/cuentas/" + IG_UNO + "/resumen";
        mvc.perform(get(url)).andExpect(jsonPath("$.copia").value(false));
        assertThat(jdbc.sql("select count(*) from crm.redes_copia where clave = :c")
                .param("c", "resumen:" + IG_UNO + ":30").query(Long.class).single()).isEqualTo(1L);

        lector.simular(Fallo.META_CAIDA);
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.copia").value(false));

        mvc.perform(get(url).param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").value("Meta no respondió (simulado)."))
                .andExpect(jsonPath("$.totales.alcance").value(12300));
    }

    @Test
    @DisplayName("sin copia: 502 si Meta no respondió, 503 si la clave no vale, como ProblemDetail con su código")
    void fallosSinCopia() throws Exception {
        lector.simular(Fallo.META_CAIDA);
        mvc.perform(get(BASE + "/cuentas/" + IG_DOS + "/resumen"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("META_NO_DISPONIBLE"))
                .andExpect(jsonPath("$.detail").value("Meta no respondió (simulado)."));

        lector.simular(Fallo.CLAVE_INVALIDA);
        mvc.perform(get(BASE + "/cuentas"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("CLAVE_INVALIDA"));
    }

    @Test
    @DisplayName("SC-002: ninguna respuesta de la API lleva la clave de Meta")
    void nuncaLaClave() throws Exception {
        assertThat(cuerpo(BASE + "/estado")).doesNotContain(CLAVE);
        assertThat(cuerpo(BASE + "/cuentas")).doesNotContain(CLAVE);
        assertThat(cuerpo(BASE + "/cuentas/" + IG_UNO + "/resumen")).doesNotContain(CLAVE);
        lector.simular(Fallo.CLAVE_INVALIDA);
        assertThat(cuerpo(BASE + "/cuentas/" + IG_DOS + "/resumen?actualizar=true")).doesNotContain(CLAVE);
    }

    // ------------------------------------------------------------------ la ficha de Instagram (specs/008, T020)

    private String ficha(String igId, String mediaId) {
        return BASE + "/cuentas/" + igId + "/publicaciones/" + mediaId;
    }

    @Test
    @DisplayName("la ficha de un reel: la forma del contrato, lo que no vale para el tipo con TIPO y sin valor")
    void fichaReel() throws Exception {
        mvc.perform(get(ficha(IG_UNO, FICHA_REEL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.red").value("INSTAGRAM"))
                .andExpect(jsonPath("$.id").value(FICHA_REEL))
                .andExpect(jsonPath("$.igId").value(IG_UNO))
                .andExpect(jsonPath("$.usuario").value("cuenta.prueba.uno"))
                .andExpect(jsonPath("$.tipo").value("REEL"))
                .andExpect(jsonPath("$.publicadaEn", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")))
                .andExpect(jsonPath("$.generadoEn").isString())
                .andExpect(jsonPath("$.copia").value(false))
                .andExpect(jsonPath("$.copiaMotivo").doesNotExist())
                .andExpect(jsonPath("$.enlace").isString())
                .andExpect(jsonPath("$.texto").isString())
                .andExpect(jsonPath("$.medios[0].tipo").value("VIDEO"))
                .andExpect(jsonPath("$.resumen.visualizaciones.valor").value(5400))
                .andExpect(jsonPath("$.resumen.visualizaciones.motivo").doesNotExist())
                .andExpect(jsonPath("$.resumen.vistasEnFacebook.valor").value(360))
                .andExpect(jsonPath("$.resumen.toquesEnlaceBio.motivo").value("TIPO"))
                .andExpect(jsonPath("$.resumen.toquesEnlaceBio.valor").doesNotExist())
                .andExpect(jsonPath("$.resumen.seguidores.motivo").value("TIPO"))
                .andExpect(jsonPath("$.interacciones.reposts.valor").value(6))
                .andExpect(jsonPath("$.perfil.visitas.motivo").value("TIPO"))
                .andExpect(jsonPath("$.perfil.acciones.motivo").value("TIPO"))
                .andExpect(jsonPath("$.reproduccion.tiempoMedio.valor").value(6400))
                .andExpect(jsonPath("$.reproduccion.saltadoEn3s.valor").value(30.0))
                .andExpect(jsonPath("$.reproduccion.vistasEnFacebook").doesNotExist())
                .andExpect(jsonPath("$.avisos", hasSize(0)));
    }

    @Test
    @DisplayName("el post sin reproducción, con promoción y acciones; el carrusel con tres imágenes y SIN_DATO en Facebook")
    void fichaPostYCarrusel() throws Exception {
        mvc.perform(get(ficha(IG_UNO, FICHA_POST)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("POST"))
                .andExpect(jsonPath("$.reproduccion").doesNotExist())
                .andExpect(jsonPath("$.resumen.visualizaciones.conPromocion").isNumber())
                .andExpect(jsonPath("$.resumen.toquesEnlaceBio.valor").isNumber())
                .andExpect(jsonPath("$.perfil.acciones.partes[0].clave").value("bio_link_clicked"))
                .andExpect(jsonPath("$.perfil.acciones.motivo").doesNotExist());

        mvc.perform(get(ficha(IG_UNO, FICHA_CARRUSEL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("CARRUSEL"))
                .andExpect(jsonPath("$.medios", hasSize(3)))
                .andExpect(jsonPath("$.medios[2].url", matchesPattern("data:image/svg\\+xml,.*")))
                .andExpect(jsonPath("$.resumen.vistasEnFacebook.motivo").value("SIN_DATO"))
                .andExpect(jsonPath("$.resumen.vistasEnFacebook.detalle").isString())
                .andExpect(jsonPath("$.resumen.vistasEnFacebook.valor").doesNotExist());
    }

    @Test
    @DisplayName("ficha: 400 con ids inválidos; 404 con cuenta ajena, publicación de otra cuenta o borrada (PUBLICACION_NO_EXISTE)")
    void fichaValidaciones() throws Exception {
        mvc.perform(get(ficha("abc", FICHA_POST))).andExpect(status().isBadRequest());
        mvc.perform(get(ficha(IG_UNO, "uno.3"))).andExpect(status().isBadRequest());
        mvc.perform(get(ficha(IG_UNO, "a".repeat(81)))).andExpect(status().isBadRequest());

        mvc.perform(get(ficha("123", FICHA_POST))).andExpect(status().isNotFound());
        mvc.perform(get(ficha(IG_UNO, "dos-1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").doesNotExist());
        mvc.perform(get(ficha(IG_DOS, FICHA_POST))).andExpect(status().isNotFound());

        mvc.perform(get(ficha(IG_UNO, FICHA_BORRADA)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("PUBLICACION_NO_EXISTE"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("La publicación ya no existe en la red o la clave ya no puede leerla."));
    }

    @Test
    @DisplayName("ficha: 10 minutos en memoria, la copia en redes_copia_detalle, y con «actualizar» y Meta caída, la copia")
    void fichaCacheYCopia() throws Exception {
        String url = ficha(IG_UNO, FICHA_REEL);
        mvc.perform(get(url)).andExpect(jsonPath("$.copia").value(false));
        assertThat(jdbc.sql("select count(*) from crm.redes_copia_detalle where clave = :c")
                .param("c", "ficha:ig:" + FICHA_REEL).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("select count(*) from crm.redes_copia where clave like 'ficha:%'")
                .query(Long.class).single()).isZero();

        lector.simular(Fallo.META_CAIDA);
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.copia").value(false));

        mvc.perform(get(url).param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").value("Meta no respondió (simulado)."))
                .andExpect(jsonPath("$.usuario").value("cuenta.prueba.uno"))
                .andExpect(jsonPath("$.reproduccion.tiempoMedio.valor").value(6400));

        // Una ficha guardada tampoco se enseña pedida desde otra cuenta.
        mvc.perform(get(ficha(IG_DOS, FICHA_REEL))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ficha sin copia: 502 si Meta no respondió y 503 si la clave no vale; ninguna respuesta lleva la clave")
    void fichaFallosYClave() throws Exception {
        mvc.perform(get(BASE + "/cuentas")).andExpect(status().isOk());
        assertThat(cuerpo(ficha(IG_UNO, FICHA_POST))).doesNotContain(CLAVE);
        assertThat(cuerpo(ficha(IG_UNO, FICHA_BORRADA))).doesNotContain(CLAVE);

        lector.simular(Fallo.META_CAIDA);
        mvc.perform(get(ficha(IG_UNO, FICHA_CARRUSEL)))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("META_NO_DISPONIBLE"));
        assertThat(cuerpo(ficha(IG_UNO, FICHA_CARRUSEL))).doesNotContain(CLAVE);

        lector.simular(Fallo.CLAVE_INVALIDA);
        mvc.perform(get(ficha(IG_UNO, FICHA_CARRUSEL)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("CLAVE_INVALIDA"));
        assertThat(cuerpo(ficha(IG_UNO, FICHA_CARRUSEL))).doesNotContain(CLAVE);
    }
}
