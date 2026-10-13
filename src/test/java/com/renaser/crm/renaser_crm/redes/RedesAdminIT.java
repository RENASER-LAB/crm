package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.COMPARTIDA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.EVENTO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.FOTO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.PAGINA_UNO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO_POCAS_PERSONAS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso.VIDEO_SIN_ANALYZE;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_BORRADA;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_CARRUSEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_POST;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.FICHA_REEL;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_DOS;
import static com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.IG_UNO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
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
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorFacebookFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;

/**
 * La API de Redes sociales con el lector falso (specs/006, T011): las tres rutas de lectura, la caché, la
 * copia guardada y los fallos de Meta. Con una clave configurada, para comprobar que no sale (SC-002).
 * Desde la 008 (T020), también la ficha de una publicación de Instagram; desde T027, los permisos en el
 * estado; desde T031, las páginas de Facebook y sus publicaciones, también con los permisos que faltan; y desde
 * T037, la ficha de una publicación de Facebook; y desde T044, el Resumen de una página.
 */
@TestPropertySource(properties = "renaser.redes.meta.token=" + RedesAdminIT.CLAVE)
class RedesAdminIT extends PruebaDeIntegracion {

    static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String BASE = "/api/admin/redes";

    @Autowired
    private LectorInstagramFalso lector;

    @Autowired
    private LectorFacebookFalso facebook;

    @Autowired
    private CacheRedes cache;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        lector.simular(Fallo.NINGUNO);
        facebook.simular(LectorFacebookFalso.Fallo.NINGUNO);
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
    @DisplayName("specs/008, T027: el estado trae los permisos de la clave y los de Facebook que faltan, por su nombre")
    void estadoConPermisos() throws Exception {
        mvc.perform(get(BASE + "/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.permisos", hasSize(12)))
                .andExpect(jsonPath("$.permisos", hasItem("read_insights")))
                .andExpect(jsonPath("$.faltanFacebook", hasSize(0)));

        lector.simular(Fallo.FALTAN_PERMISOS_FACEBOOK);
        mvc.perform(get(BASE + "/estado").param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clave").value("VALIDA"))
                .andExpect(jsonPath("$.permisos", not(hasItem("read_insights"))))
                .andExpect(jsonPath("$.faltanFacebook", contains("read_insights", "pages_read_user_content")));
        assertThat(cuerpo(BASE + "/estado")).doesNotContain(CLAVE);

        // Una clave que no vale no tiene permisos que valgan: no viajan, y no se dice que falten.
        lector.simular(Fallo.CLAVE_INVALIDA);
        mvc.perform(get(BASE + "/estado").param("actualizar", "true"))
                .andExpect(jsonPath("$.clave").value("INVALIDA"))
                .andExpect(jsonPath("$.permisos").doesNotExist())
                .andExpect(jsonPath("$.faltanFacebook", hasSize(0)));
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

    // ------------------------------------------------------------------ las páginas de Facebook (specs/008, T031)

    private static String publicacionesDe(String paginaId) {
        return BASE + "/paginas/" + paginaId + "/publicaciones";
    }

    @Test
    @DisplayName("las páginas: la forma del contrato, con la foto, ANALYZE y faltanFacebook vacía; la copia en detalle")
    void paginas() throws Exception {
        mvc.perform(get(BASE + "/paginas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paginas", hasSize(2)))
                .andExpect(jsonPath("$.paginas[0].paginaId").value(PAGINA_UNO))
                .andExpect(jsonPath("$.paginas[0].nombre").value("Página de prueba uno"))
                .andExpect(jsonPath("$.paginas[0].foto", matchesPattern("data:image/svg\\+xml,.*")))
                .andExpect(jsonPath("$.paginas[0].puedeVerEstadisticas").value(true))
                .andExpect(jsonPath("$.paginas[1].puedeVerEstadisticas").value(false))
                .andExpect(jsonPath("$.faltanFacebook", hasSize(0)))
                .andExpect(jsonPath("$.generadoEn").isString())
                .andExpect(jsonPath("$.copia").value(false))
                .andExpect(jsonPath("$.copiaMotivo").doesNotExist());
        assertThat(jdbc.sql("select count(*) from crm.redes_copia_detalle where clave = 'paginas'")
                .query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("select count(*) from crm.redes_copia where clave = 'paginas'")
                .query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("las publicaciones de una página: 12, de cada tipo; lo que Meta no dio no viaja (nunca un 0), compartidos 0 sí")
    void publicacionesDeUnaPagina() throws Exception {
        String cuerpo = mvc.perform(get(publicacionesDe(PAGINA_UNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paginaId").value(PAGINA_UNO))
                .andExpect(jsonPath("$.publicaciones", hasSize(12)))
                .andExpect(jsonPath("$.publicaciones[0].id").value(FOTO))
                .andExpect(jsonPath("$.publicaciones[0].tipo").value("FOTO"))
                .andExpect(jsonPath("$.publicaciones[0].publicadaEn", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")))
                .andExpect(jsonPath("$.publicaciones[0].enlace").isString())
                .andExpect(jsonPath("$.publicaciones[0].texto").isString())
                .andExpect(jsonPath("$.publicaciones[0].compartida").value(false))
                .andExpect(jsonPath("$.publicaciones[0].espectadores").value(640))
                .andExpect(jsonPath("$.publicaciones[0].visualizaciones").isNumber())
                .andExpect(jsonPath("$.publicaciones[0].clics").isNumber())
                .andExpect(jsonPath("$.publicaciones[0].reacciones").isNumber())
                .andExpect(jsonPath("$.publicaciones[0].comentarios").isNumber())
                .andExpect(jsonPath("$.publicaciones[*].tipo",
                        hasItems("FOTO", "VIDEO", "REEL", "ENLACE", "EVENTO", "TEXTO", "OTRO")))
                .andExpect(jsonPath("$.publicaciones[7].id").value(COMPARTIDA))
                .andExpect(jsonPath("$.publicaciones[7].compartida").value(true))
                .andExpect(jsonPath("$.publicaciones[7].espectadores").doesNotExist())
                .andExpect(jsonPath("$.publicaciones[7].visualizaciones").doesNotExist())
                .andExpect(jsonPath("$.publicaciones[7].compartidos").value(0))
                .andExpect(jsonPath("$.copia").value(false))
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain(CLAVE);

        mvc.perform(get(publicacionesDe(PAGINA_DOS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicaciones", hasSize(3)))
                .andExpect(jsonPath("$.publicaciones[0].espectadores").doesNotExist())
                .andExpect(jsonPath("$.publicaciones[0].clics").doesNotExist())
                .andExpect(jsonPath("$.publicaciones[0].reacciones").isNumber());
    }

    @Test
    @DisplayName("publicaciones de una página: 400 si el paginaId no son dígitos; 404 si la clave no lee esa página")
    void publicacionesValidaciones() throws Exception {
        mvc.perform(get(publicacionesDe("abc"))).andExpect(status().isBadRequest());
        mvc.perform(get(publicacionesDe(PAGINA_UNO + "_1"))).andExpect(status().isBadRequest());
        mvc.perform(get(publicacionesDe("123")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").doesNotExist());
    }

    @Test
    @DisplayName("publicaciones: 10 minutos en memoria, la copia en publicaciones:fb:<paginaId>, y con «actualizar» y Meta caída, la copia")
    void publicacionesCacheYCopia() throws Exception {
        String url = publicacionesDe(PAGINA_UNO);
        mvc.perform(get(url)).andExpect(jsonPath("$.copia").value(false));
        assertThat(jdbc.sql("select count(*) from crm.redes_copia_detalle where clave = :c")
                .param("c", "publicaciones:fb:" + PAGINA_UNO).query(Long.class).single()).isEqualTo(1L);

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.copia").value(false));

        mvc.perform(get(url).param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").value("Meta no respondió (simulado)."))
                .andExpect(jsonPath("$.publicaciones", hasSize(12)))
                .andExpect(jsonPath("$.publicaciones[0].espectadores").value(640));

        mvc.perform(get(BASE + "/paginas").param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.paginas", hasSize(2)));
    }

    @Test
    @DisplayName("páginas sin copia: 502 si Meta no respondió y 503 si la clave no vale, como ProblemDetail con su código")
    void paginasFallosSinCopia() throws Exception {
        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        mvc.perform(get(BASE + "/paginas"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("META_NO_DISPONIBLE"));

        facebook.simular(LectorFacebookFalso.Fallo.CLAVE_INVALIDA);
        mvc.perform(get(BASE + "/paginas"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("CLAVE_INVALIDA"));
        assertThat(cuerpo(BASE + "/paginas")).doesNotContain(CLAVE);

        facebook.simular(LectorFacebookFalso.Fallo.NINGUNO);
        mvc.perform(get(BASE + "/paginas")).andExpect(status().isOk());
        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        mvc.perform(get(publicacionesDe(PAGINA_DOS)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.codigo").value("META_NO_DISPONIBLE"));
    }

    @Test
    @DisplayName("SC-005: con permisos de Facebook que faltan, /paginas vacía con sus nombres, y las rutas de Instagram igual")
    void faltanPermisosDeFacebook() throws Exception {
        lector.simular(Fallo.FALTAN_PERMISOS_FACEBOOK);
        // Si el servicio preguntara a Meta por las páginas, el falso fallaría (502): no debe preguntar.
        facebook.simular(LectorFacebookFalso.Fallo.FALTAN_PERMISOS);

        mvc.perform(get(BASE + "/paginas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paginas", hasSize(0)))
                .andExpect(jsonPath("$.faltanFacebook", contains("read_insights", "pages_read_user_content")))
                .andExpect(jsonPath("$.copia").value(false));
        mvc.perform(get(publicacionesDe(PAGINA_UNO))).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/estado"))
                .andExpect(jsonPath("$.clave").value("VALIDA"))
                .andExpect(jsonPath("$.faltanFacebook", contains("read_insights", "pages_read_user_content")));

        mvc.perform(get(BASE + "/cuentas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cuentas", hasSize(2)));
        mvc.perform(get(BASE + "/cuentas/" + IG_UNO + "/resumen").param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totales.alcance").isNumber());
        mvc.perform(get(ficha(IG_UNO, FICHA_REEL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("REEL"));
        // Ni la ficha de una página: no hay páginas que abrir.
        mvc.perform(get(fichaFacebook(PAGINA_UNO, FOTO))).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ la ficha de Facebook (specs/008, T037)

    private static String fichaFacebook(String paginaId, String postId) {
        return BASE + "/paginas/" + paginaId + "/publicaciones/" + postId;
    }

    @Test
    @DisplayName("ficha de Facebook de una foto: la forma del contrato; clics en el enlace SIN_CONFIRMAR; guardados y seguidores RED; sin reproducción")
    void fichaFacebookFoto() throws Exception {
        String cuerpo = mvc.perform(get(fichaFacebook(PAGINA_UNO, FOTO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.red").value("FACEBOOK"))
                .andExpect(jsonPath("$.id").value(FOTO))
                .andExpect(jsonPath("$.paginaId").value(PAGINA_UNO))
                .andExpect(jsonPath("$.paginaNombre").value("Página de prueba uno"))
                .andExpect(jsonPath("$.tipo").value("FOTO"))
                .andExpect(jsonPath("$.publicadaEn", matchesPattern("\\d{4}-\\d{2}-\\d{2}T.*Z")))
                .andExpect(jsonPath("$.generadoEn").isString())
                .andExpect(jsonPath("$.copia").value(false))
                .andExpect(jsonPath("$.copiaMotivo").doesNotExist())
                .andExpect(jsonPath("$.compartida").value(false))
                .andExpect(jsonPath("$.enlace").isString())
                .andExpect(jsonPath("$.texto").isString())
                .andExpect(jsonPath("$.medios[0].tipo").value("IMAGEN"))
                .andExpect(jsonPath("$.resumen.espectadores.valor").value(640))
                .andExpect(jsonPath("$.resumen.espectadores.motivo").doesNotExist())
                .andExpect(jsonPath("$.resumen.visualizaciones.valor").isNumber())
                .andExpect(jsonPath("$.resumen.interacciones.valor").isNumber())
                .andExpect(jsonPath("$.resumen.clicsTotal.valor").isNumber())
                .andExpect(jsonPath("$.resumen.clicsEnlace.motivo").value("SIN_CONFIRMAR"))
                .andExpect(jsonPath("$.resumen.clicsEnlace.valor").doesNotExist())
                .andExpect(jsonPath("$.publico.seguidoresFrenteAOtros.partes[*].clave",
                        hasItems("seguidores", "otros")))
                .andExpect(jsonPath("$.publico.organicoFrenteAAnuncios.partes[*].clave",
                        hasItems("organico", "anuncios")))
                .andExpect(jsonPath("$.interacciones.reacciones.partes[0].clave").value("like"))
                .andExpect(jsonPath("$.interacciones.compartidos.valor").value(3))
                .andExpect(jsonPath("$.interacciones.guardados.motivo").value("RED"))
                .andExpect(jsonPath("$.interacciones.seguidores.motivo").value("RED"))
                .andExpect(jsonPath("$.reproduccion").doesNotExist())
                .andExpect(jsonPath("$.avisos", hasSize(0)))
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain(CLAVE);
    }

    @Test
    @DisplayName("ficha de Facebook de un video (tiempo visto por edad y sexo y por país) y del de menos de 100 personas (MINIMO_PERSONAS)")
    void fichaFacebookVideos() throws Exception {
        mvc.perform(get(fichaFacebook(PAGINA_UNO, VIDEO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("VIDEO"))
                .andExpect(jsonPath("$.medios[0].tipo").value("VIDEO"))
                .andExpect(jsonPath("$.reproduccion.tiempoMedio.valor").value(14200))
                .andExpect(jsonPath("$.reproduccion.reproducciones3s.valor").isNumber())
                .andExpect(jsonPath("$.reproduccion.tiempoTotal.valor").isNumber())
                .andExpect(jsonPath("$.reproduccion.tiempoPorEdadYSexo.partes[0].clave").value("F.25-34"))
                .andExpect(jsonPath("$.reproduccion.tiempoPorPais.partes[0].clave").value("PE"))
                .andExpect(jsonPath("$.reproduccion.tiempoPorPais.motivo").doesNotExist());

        mvc.perform(get(fichaFacebook(PAGINA_UNO, VIDEO_POCAS_PERSONAS)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reproduccion.tiempoMedio.valor").isNumber())
                .andExpect(jsonPath("$.reproduccion.tiempoPorEdadYSexo.motivo").value("MINIMO_PERSONAS"))
                .andExpect(jsonPath("$.reproduccion.tiempoPorEdadYSexo.partes", hasSize(0)))
                .andExpect(jsonPath("$.reproduccion.tiempoPorPais.motivo").value("MINIMO_PERSONAS"));
    }

    @Test
    @DisplayName("ficha de Facebook: la compartida con COMPARTIDA y sin ceros (FR-023); la de la página sin ANALYZE con PERMISO y la vista previa")
    void fichaFacebookCompartidaYSinAnalyze() throws Exception {
        mvc.perform(get(fichaFacebook(PAGINA_UNO, COMPARTIDA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.compartida").value(true))
                .andExpect(jsonPath("$.avisos", contains("COMPARTIDA")))
                .andExpect(jsonPath("$.resumen.visualizaciones.motivo").value("COMPARTIDA"))
                .andExpect(jsonPath("$.resumen.visualizaciones.valor").doesNotExist())
                .andExpect(jsonPath("$.resumen.interacciones.motivo").value("COMPARTIDA"))
                .andExpect(jsonPath("$.interacciones.comentarios.motivo").value("COMPARTIDA"))
                .andExpect(jsonPath("$.interacciones.reacciones.motivo").value("COMPARTIDA"))
                .andExpect(jsonPath("$.interacciones.guardados.motivo").value("RED"))
                .andExpect(jsonPath("$.medios", hasSize(1)));

        mvc.perform(get(fichaFacebook(PAGINA_DOS, VIDEO_SIN_ANALYZE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paginaNombre").value("Página de prueba dos"))
                .andExpect(jsonPath("$.avisos", contains("SIN_PERMISO_ESTADISTICAS")))
                .andExpect(jsonPath("$.resumen.espectadores.motivo").value("PERMISO"))
                .andExpect(jsonPath("$.resumen.espectadores.detalle").isString())
                .andExpect(jsonPath("$.reproduccion.tiempoMedio.motivo").value("PERMISO"))
                .andExpect(jsonPath("$.resumen.interacciones.valor").isNumber())
                .andExpect(jsonPath("$.medios", hasSize(1)));
    }

    @Test
    @DisplayName("ficha de Facebook: 400 con ids inválidos; 404 con página ajena, publicación de otra página o borrada (PUBLICACION_NO_EXISTE)")
    void fichaFacebookValidaciones() throws Exception {
        mvc.perform(get(fichaFacebook("abc", FOTO))).andExpect(status().isBadRequest());
        mvc.perform(get(fichaFacebook(PAGINA_UNO, "a.b"))).andExpect(status().isBadRequest());
        mvc.perform(get(fichaFacebook(PAGINA_UNO, "a".repeat(81)))).andExpect(status().isBadRequest());

        mvc.perform(get(fichaFacebook("123", "123_1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").doesNotExist());
        mvc.perform(get(fichaFacebook(PAGINA_UNO, PAGINA_DOS + "_1")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").doesNotExist());

        mvc.perform(get(fichaFacebook(PAGINA_UNO, BORRADA)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("PUBLICACION_NO_EXISTE"))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("ficha de Facebook: 10 minutos en memoria, la copia en ficha:fb:<postId>, y con «actualizar» y Meta caída, la copia")
    void fichaFacebookCacheYCopia() throws Exception {
        String url = fichaFacebook(PAGINA_UNO, VIDEO);
        mvc.perform(get(url)).andExpect(jsonPath("$.copia").value(false));
        assertThat(jdbc.sql("select count(*) from crm.redes_copia_detalle where clave = :c")
                .param("c", "ficha:fb:" + VIDEO).query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("select datos from crm.redes_copia_detalle where clave = :c")
                .param("c", "ficha:fb:" + VIDEO).query(String.class).single()).doesNotContain(CLAVE);

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(jsonPath("$.copia").value(false));

        mvc.perform(get(url).param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").value("Meta no respondió (simulado)."))
                .andExpect(jsonPath("$.paginaNombre").value("Página de prueba uno"))
                .andExpect(jsonPath("$.reproduccion.tiempoMedio.valor").value(14200));
    }

    @Test
    @DisplayName("ficha de Facebook sin copia: 502 si Meta no respondió y 503 si la clave no vale; ninguna respuesta lleva la clave")
    void fichaFacebookFallosYClave() throws Exception {
        mvc.perform(get(BASE + "/paginas")).andExpect(status().isOk());
        assertThat(cuerpo(fichaFacebook(PAGINA_UNO, BORRADA))).doesNotContain(CLAVE);

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        mvc.perform(get(fichaFacebook(PAGINA_UNO, EVENTO)))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("META_NO_DISPONIBLE"));

        facebook.simular(LectorFacebookFalso.Fallo.CLAVE_INVALIDA);
        mvc.perform(get(fichaFacebook(PAGINA_UNO, EVENTO)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("CLAVE_INVALIDA"));
        assertThat(cuerpo(fichaFacebook(PAGINA_UNO, EVENTO))).doesNotContain(CLAVE);
    }

    // ------------------------------------------------------------------ el resumen de una página (specs/008, T044)

    private static String resumenDe(String paginaId) {
        return BASE + "/paginas/" + paginaId + "/resumen";
    }

    @Test
    @DisplayName("resumen de una página con 7 días: la forma del contrato, con los espectadores de la semana, las series, las reacciones y 10 países")
    void resumenPaginaSieteDias() throws Exception {
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(false))
                .andExpect(jsonPath("$.generadoEn").isString())
                .andExpect(jsonPath("$.pagina.paginaId").value(PAGINA_UNO))
                .andExpect(jsonPath("$.pagina.nombre").value("Página de prueba uno"))
                .andExpect(jsonPath("$.pagina.seguidores").value(1860))
                .andExpect(jsonPath("$.periodo.dias").value(7))
                .andExpect(jsonPath("$.periodo.desde").isString())
                .andExpect(jsonPath("$.periodo.hasta").isString())
                .andExpect(jsonPath("$.indicadores.visualizaciones.actual.valor").isNumber())
                .andExpect(jsonPath("$.indicadores.visualizaciones.anterior.valor").isNumber())
                .andExpect(jsonPath("$.indicadores.espectadores.actual.valor").isNumber())
                .andExpect(jsonPath("$.indicadores.espectadores.actual.motivo").doesNotExist())
                .andExpect(jsonPath("$.indicadores.tiempoVideo.actual.valor").isNumber())
                .andExpect(jsonPath("$.indicadores.seguidoresNeto.actual.valor").isNumber())
                .andExpect(jsonPath("$.serieVisualizaciones", hasSize(7)))
                .andExpect(jsonPath("$.serieVisualizaciones[0].fecha", matchesPattern("\\d{4}-\\d{2}-\\d{2}")))
                .andExpect(jsonPath("$.serieVisualizaciones[0].valor").isNumber())
                .andExpect(jsonPath("$.serieSeguidores", hasSize(7)))
                .andExpect(jsonPath("$.serieSeguidores[0].ganados").isNumber())
                .andExpect(jsonPath("$.reacciones.partes[0].clave").value("like"))
                .andExpect(jsonPath("$.publico.seguidoresFrenteAOtros.partes[*].clave", hasItems("seguidores", "otros")))
                .andExpect(jsonPath("$.publico.organicoFrenteAAnuncios.partes[*].clave", hasItems("organico", "anuncios")))
                .andExpect(jsonPath("$.seguidoresPorPais.partes", hasSize(10)))
                .andExpect(jsonPath("$.seguidoresPorPais.partes[0].clave").value("PE"))
                .andExpect(jsonPath("$.avisos", hasSize(0)));
        assertThat(cuerpo(resumenDe(PAGINA_UNO) + "?dias=7")).doesNotContain(CLAVE);
    }

    @Test
    @DisplayName("resumen de una página con 30 días (por defecto) y con 14: espectadores «No disponible para este periodo» (PERIODO), nunca una suma")
    void resumenPaginaTreintaDias() throws Exception {
        mvc.perform(get(resumenDe(PAGINA_UNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodo.dias").value(30))
                .andExpect(jsonPath("$.indicadores.espectadores.actual.valor").doesNotExist())
                .andExpect(jsonPath("$.indicadores.espectadores.actual.motivo").value("PERIODO"))
                .andExpect(jsonPath("$.indicadores.espectadores.actual.detalle").isString())
                .andExpect(jsonPath("$.indicadores.espectadores.anterior.motivo").value("PERIODO"))
                .andExpect(jsonPath("$.indicadores.visualizaciones.actual.valor").isNumber())
                .andExpect(jsonPath("$.serieVisualizaciones", hasSize(30)));
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indicadores.espectadores.actual.motivo").value("PERIODO"))
                .andExpect(jsonPath("$.serieVisualizaciones", hasSize(14)));
    }

    @Test
    @DisplayName("resumen de la página sin ANALYZE: 200 con SIN_PERMISO_ESTADISTICAS, PERMISO y sin cifras, con sus seguidores; y países vacíos SIN_DATO")
    void resumenPaginaSinAnalyzeYSinPaises() throws Exception {
        mvc.perform(get(resumenDe(PAGINA_DOS)).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avisos", contains("SIN_PERMISO_ESTADISTICAS")))
                .andExpect(jsonPath("$.pagina.nombre").value("Página de prueba dos"))
                .andExpect(jsonPath("$.pagina.seguidores").value(58))
                .andExpect(jsonPath("$.indicadores.visualizaciones.actual.motivo").value("PERMISO"))
                .andExpect(jsonPath("$.indicadores.visualizaciones.actual.valor").doesNotExist())
                .andExpect(jsonPath("$.indicadores.espectadores.anterior.motivo").value("PERMISO"))
                .andExpect(jsonPath("$.serieVisualizaciones", hasSize(0)))
                .andExpect(jsonPath("$.serieSeguidores", hasSize(0)))
                .andExpect(jsonPath("$.reacciones.motivo").value("PERMISO"))
                .andExpect(jsonPath("$.seguidoresPorPais.motivo").value("PERMISO"));

        facebook.simular(LectorFacebookFalso.Fallo.PAISES_VACIOS);
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seguidoresPorPais.motivo").value("SIN_DATO"))
                .andExpect(jsonPath("$.seguidoresPorPais.partes", hasSize(0)))
                .andExpect(jsonPath("$.indicadores.visualizaciones.actual.valor").isNumber());
    }

    @Test
    @DisplayName("resumen de una página: 400 si el paginaId no son dígitos o dias no es 7, 14 o 30; 404 si la clave no lee esa página")
    void resumenPaginaValidaciones() throws Exception {
        mvc.perform(get(resumenDe("abc"))).andExpect(status().isBadRequest());
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "90")).andExpect(status().isBadRequest());
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "siete")).andExpect(status().isBadRequest());
        mvc.perform(get(resumenDe("123")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").doesNotExist());
    }

    @Test
    @DisplayName("resumen de una página: 10 minutos en memoria, la copia en resumen:fb:<paginaId>:<días>, y con «actualizar» y Meta caída, la copia")
    void resumenPaginaCacheYCopia() throws Exception {
        String url = resumenDe(PAGINA_UNO);
        String primero = cuerpo(url + "?dias=7");
        assertThat(jdbc.sql("select count(*) from crm.redes_copia_detalle where clave = :c")
                .param("c", "resumen:fb:" + PAGINA_UNO + ":7").query(Long.class).single()).isEqualTo(1L);
        assertThat(jdbc.sql("select datos from crm.redes_copia_detalle where clave = :c")
                .param("c", "resumen:fb:" + PAGINA_UNO + ":7").query(String.class).single()).doesNotContain(CLAVE);
        assertThat(jdbc.sql("select count(*) from crm.redes_copia where clave like 'resumen:fb:%'").query(Long.class)
                .single()).isZero();

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        assertThat(cuerpo(url + "?dias=7")).as("de memoria, sin preguntar a Meta").isEqualTo(primero);

        mvc.perform(get(url).param("dias", "7").param("actualizar", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").value("Meta no respondió (simulado)."))
                .andExpect(jsonPath("$.pagina.seguidores").value(1860))
                .andExpect(jsonPath("$.indicadores.espectadores.actual.valor").isNumber())
                .andExpect(jsonPath("$.serieVisualizaciones", hasSize(7)));
    }

    @Test
    @DisplayName("resumen de una página sin copia: 502 si Meta no respondió y 503 si la clave no vale; ninguna respuesta lleva la clave")
    void resumenPaginaFallosYClave() throws Exception {
        mvc.perform(get(BASE + "/paginas")).andExpect(status().isOk());

        facebook.simular(LectorFacebookFalso.Fallo.META_CAIDA);
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "14"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("META_NO_DISPONIBLE"));

        facebook.simular(LectorFacebookFalso.Fallo.CLAVE_INVALIDA);
        mvc.perform(get(resumenDe(PAGINA_UNO)).param("dias", "14"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("CLAVE_INVALIDA"));
        assertThat(cuerpo(resumenDe(PAGINA_UNO) + "?dias=14")).doesNotContain(CLAVE);
        assertThat(cuerpo(resumenDe(PAGINA_DOS) + "?dias=30")).doesNotContain(CLAVE);
    }
}
