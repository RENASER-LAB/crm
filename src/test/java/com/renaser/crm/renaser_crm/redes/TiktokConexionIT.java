package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;

/**
 * Las rutas de la conexión con TikTok (specs/007, T027; contracts/redes-tiktok-api.yaml) con el falso:
 * {@code GET …/estado}, {@code POST …/conexion} y {@code DELETE …/conexion}, y los fallos de TikTok como
 * {@code application/problem+json} de punta a punta (T021). Ninguna respuesta lleva un permiso ni la cuenta.
 */
class TiktokConexionIT extends PruebaDeIntegracion {

    static final String BASE = "/api/admin/redes/tiktok";

    @Autowired
    private ImplementacionTiktok implementacion;

    @Autowired
    private CacheTiktok cache;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        ((TiktokFalso) implementacion).simular(Fallo.NINGUNO);
        cache.olvidar();
    }

    /** Lo que hace la consola: pedir la URL y navegar a ella; el falso vuelve en el acto. */
    static void conectarPorLaApi(MockMvc mvc, String staff) throws Exception {
        String cuerpo = mvc.perform(post(BASE + "/conexion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"staffUsuario\":\"" + staff + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(cuerpo, "$.urlAutorizacion");
        mvc.perform(get(URI.create(url)))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/redes?red=tiktok&tiktok=conectada"));
    }

    private String cuerpo(String url) throws Exception {
        return mvc.perform(get(url)).andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("sin conectar: modo fake, app LISTA y SIN_CONECTAR, sin cuenta ni permisos")
    void estadoSinConectar() throws Exception {
        mvc.perform(get(BASE + "/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modo").value("fake"))
                .andExpect(jsonPath("$.app").value("LISTA"))
                .andExpect(jsonPath("$.conexion").value("SIN_CONECTAR"))
                .andExpect(jsonPath("$.cuenta").doesNotExist())
                .andExpect(jsonPath("$.permisos").doesNotExist())
                .andExpect(jsonPath("$.ultimaFoto").doesNotExist());
    }

    @Test
    @DisplayName("POST /conexion da la URL (en el falso, la propia vuelta con su state); al volver, ACTIVA con la cuenta")
    void conectarYEstado() throws Exception {
        mvc.perform(post(BASE + "/conexion").contentType(MediaType.APPLICATION_JSON).content("{\"staffUsuario\":\"Ana\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.urlAutorizacion", startsWith("/api/redes/tiktok/callback?")))
                .andExpect(jsonPath("$.urlAutorizacion", containsString("state=")));

        conectarPorLaApi(mvc, "Ana");
        LocalDate hoy = LocalDate.now(reloj.withZone(ZoneId.of("America/Lima")));

        mvc.perform(get(BASE + "/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conexion").value("ACTIVA"))
                .andExpect(jsonPath("$.app").value("LISTA"))
                .andExpect(jsonPath("$.cuenta.usuario").value(TiktokFalso.USUARIO))
                .andExpect(jsonPath("$.cuenta.nombre").value("Renaser Demo"))
                .andExpect(jsonPath("$.cuenta.seguidores").isNumber())
                .andExpect(jsonPath("$.conectadaPor").value("Ana"))
                .andExpect(jsonPath("$.conectadaEn").isString())
                .andExpect(jsonPath("$.permisos", contains("user.info.basic", "user.info.profile", "user.info.stats",
                        "video.list")))
                .andExpect(jsonPath("$.faltanPermisos", hasSize(0)))
                .andExpect(jsonPath("$.ultimaFoto").value(hoy.toString()))
                .andExpect(jsonPath("$.motivo").doesNotExist())
                .andExpect(jsonPath("$.renovacionVenceEn").doesNotExist());

        assertThat(cuerpo(BASE + "/estado")).doesNotContain("ACCESO-FALSO").doesNotContain("RENOVACION-FALSA")
                .doesNotContain(TiktokFalso.OPEN_ID).doesNotContain("v1:").doesNotContain(TiktokFalso.CODIGO);
    }

    @Test
    @DisplayName("el aviso de que la conexión vence, solo si al permiso de renovación le quedan menos de 30 días")
    void avisoDeRenovacion() throws Exception {
        conectarPorLaApi(mvc, "Ana");
        jdbc.sql("update crm.redes_tiktok_conexion set renovacion_vence_en = :vence")
                .param("vence", Timestamp.from(reloj.instant().plus(Duration.ofDays(10)))).update();

        mvc.perform(get(BASE + "/estado"))
                .andExpect(jsonPath("$.renovacionVenceEn").isString());
    }

    @Test
    @DisplayName("para reconectar: RECONECTAR con el motivo, y la cuenta de antes a la vista")
    void estadoReconectar() throws Exception {
        conectarPorLaApi(mvc, "Ana");
        jdbc.sql("update crm.redes_tiktok_conexion set estado = 'RECONECTAR', motivo = 'Se retiró el permiso en TikTok.'")
                .update();

        mvc.perform(get(BASE + "/estado"))
                .andExpect(jsonPath("$.conexion").value("RECONECTAR"))
                .andExpect(jsonPath("$.motivo").value("Se retiró el permiso en TikTok."))
                .andExpect(jsonPath("$.cuenta.usuario").value(TiktokFalso.USUARIO));
    }

    @Test
    @DisplayName("POST /conexion sin staffUsuario, vacío, de más de 120 caracteres o con un JSON roto: 400")
    void conectarSinQuien() throws Exception {
        for (String cuerpo : new String[] {"{}", "{\"staffUsuario\":\"  \"}",
                "{\"staffUsuario\":\"" + "a".repeat(121) + "\"}", "{roto"}) {
            mvc.perform(post(BASE + "/conexion").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("TikTok caído al empezar: 502 con codigo TIKTOK_NO_DISPONIBLE, en application/problem+json")
    void conectarConTiktokCaido() throws Exception {
        ((TiktokFalso) implementacion).simular(Fallo.CAIDO);

        mvc.perform(post(BASE + "/conexion").contentType(MediaType.APPLICATION_JSON).content("{\"staffUsuario\":\"Ana\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("TIKTOK_NO_DISPONIBLE"))
                .andExpect(jsonPath("$.detail").isString());
    }

    @Test
    @DisplayName("DELETE /conexion: 204, vuelve a SIN_CONECTAR; idempotente; sin staffUsuario, 400")
    void desconectar() throws Exception {
        conectarPorLaApi(mvc, "Ana");

        mvc.perform(delete(BASE + "/conexion").param("staffUsuario", "Ana")).andExpect(status().isNoContent());
        mvc.perform(get(BASE + "/estado")).andExpect(jsonPath("$.conexion").value("SIN_CONECTAR"));
        mvc.perform(delete(BASE + "/conexion").param("staffUsuario", "Ana")).andExpect(status().isNoContent());

        mvc.perform(delete(BASE + "/conexion")).andExpect(status().isBadRequest());
        mvc.perform(delete(BASE + "/conexion").param("staffUsuario", " ")).andExpect(status().isBadRequest());
        mvc.perform(delete(BASE + "/conexion").param("staffUsuario", "a".repeat(121))).andExpect(status().isBadRequest());

        Integer fotos = jdbc.sql("select count(*) from crm.redes_tiktok_foto_cuenta").query(Integer.class).single();
        assertThat(fotos).as("las fotos se quedan al desconectar").isEqualTo(1);
    }
}
