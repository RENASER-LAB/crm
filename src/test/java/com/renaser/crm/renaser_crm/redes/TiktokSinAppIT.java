package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.TiktokConexionIT.BASE;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;

/**
 * TikTok sin la app (specs/007, T027, T039 y T044; FR-013): con {@code modo=apagado}, como en producción hasta
 * que el dueño ponga las variables, y lo mismo que con {@code modo=tiktok} mientras falte la app o el traductor
 * real (T017). El estado responde 200 con {@code app: FALTA}; conectar, Resumen y Contenido, 503 {@code SIN_APP};
 * y la vuelta no conecta nada.
 */
@TestPropertySource(properties = "renaser.redes.tiktok.modo=apagado")
class TiktokSinAppIT extends PruebaDeIntegracion {

    @Test
    @DisplayName("el estado: modo apagado, app FALTA, SIN_CONECTAR")
    void estado() throws Exception {
        mvc.perform(get(BASE + "/estado"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modo").value("apagado"))
                .andExpect(jsonPath("$.app").value("FALTA"))
                .andExpect(jsonPath("$.conexion").value("SIN_CONECTAR"));
    }

    @Test
    @DisplayName("conectar, Resumen y Contenido: 503 SIN_APP en application/problem+json")
    void sinApp() throws Exception {
        mvc.perform(post(BASE + "/conexion").contentType(MediaType.APPLICATION_JSON).content("{\"staffUsuario\":\"Ana\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("SIN_APP"));
        mvc.perform(get(BASE + "/resumen"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("SIN_APP"));
        mvc.perform(get(BASE + "/videos"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.codigo").value("SIN_APP"));
    }

    @Test
    @DisplayName("la vuelta no conecta nada y desconectar sin conexión es 204")
    void vueltaYDesconectar() throws Exception {
        mvc.perform(get("/api/redes/tiktok/callback").param("code", "CODIGO-DE-PRUEBA").param("state", "inventado"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/redes?red=tiktok&tiktok=enlace-caducado"));
        mvc.perform(delete(BASE + "/conexion").param("staffUsuario", "Ana")).andExpect(status().isNoContent());
    }
}
