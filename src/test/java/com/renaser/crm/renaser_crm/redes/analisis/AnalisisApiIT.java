package com.renaser.crm.renaser_crm.redes.analisis;

import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.FB_UNO;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_CON_7_FLYERS;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_EN_SILENCIO;
import static com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso.IG_GRANDE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso;

/**
 * La API del análisis con el lector falso (spec 050, T4): el tablero, el detalle y «Actualizar ahora». Con una clave de Meta
 * configurada, para comprobar que no sale en ninguna respuesta (FR-005).
 */
@TestPropertySource(properties = "renaser.redes.meta.token=" + AnalisisApiIT.CLAVE)
class AnalisisApiIT extends PruebaDeIntegracion {

    static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String BASE = "/api/admin/redes/analisis";
    private static final String PARA_ENCONTRAR = "$.cuentas[?(@.cuentaId=='%s')]";

    @Autowired
    private LectorDeContenidoFalso falso;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso.restablecer();
    }

    private void leer() throws Exception {
        mvc.perform(post(BASE + "/lecturas")).andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("el estado dice que el módulo está encendido")
    void estado() throws Exception {
        mvc.perform(get(BASE + "/estado")).andExpect(status().isOk()).andExpect(jsonPath("$.habilitado").value(true));
    }

    @Test
    @DisplayName("primera vez, sin ninguna lectura: tablero vacío y sin fecha de «Actualizado»")
    void sinLecturas() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.dias").value(365))
                .andExpect(jsonPath("$.cuentas", hasSize(0)))
                .andExpect(jsonPath("$.lectura.enCurso").value(false))
                .andExpect(jsonPath("$.lectura.ultimaCompleta").doesNotExist());
    }

    @Test
    @DisplayName("AC-01: la fila de la cuenta con 40 publicaciones cuenta las 40; y AC-06: 44 días sin publicar")
    void tablero() throws Exception {
        leer();

        mvc.perform(get(BASE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cuentas", hasSize(5)))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_GRANDE) + ".publicaciones").value(contains(40)))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_GRANDE) + ".seguidores").value(contains(5200)))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_EN_SILENCIO) + ".diasSinPublicar").value(contains(44)))
                .andExpect(jsonPath("$.lectura.ultimaCompleta").exists())
                .andExpect(jsonPath("$.lectura.fallos", hasSize(0)));
        mvc.perform(get(BASE + "?dias=30")).andExpect(status().isOk()).andExpect(jsonPath("$.dias").value(30))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_GRANDE) + ".publicaciones").value(contains(4)));
    }

    @Test
    @DisplayName("Instagram y Facebook van en filas aparte y la mediana dice con cuántas publicaciones se calculó")
    void medidasDelTablero() throws Exception {
        leer();

        mvc.perform(get(BASE))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_GRANDE) + ".red").value(contains("INSTAGRAM")))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(FB_UNO) + ".red").value(contains("FACEBOOK")))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_GRANDE) + ".vistasVideo.muestra").value(contains(14)))
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_GRANDE) + ".interesFlyer.muestraChica").value(contains(false)));
    }

    @Test
    @DisplayName("AC-09: con una cuenta que falla, la pantalla sigue con la lectura anterior y avisa qué cuenta falló y por qué")
    void lecturaFallida() throws Exception {
        leer();
        falso.fallarEn(IG_EN_SILENCIO);
        leer();

        mvc.perform(get(BASE)).andExpect(status().isOk())
                .andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_EN_SILENCIO) + ".publicaciones").value(contains(12)))
                .andExpect(jsonPath("$.lectura.fallos", hasSize(1)))
                .andExpect(jsonPath("$.lectura.fallos[0].cuentaId").value(IG_EN_SILENCIO))
                .andExpect(jsonPath("$.lectura.fallos[0].red").value("INSTAGRAM"))
                .andExpect(jsonPath("$.lectura.fallos[0].motivo").isNotEmpty())
                .andExpect(jsonPath("$.lectura.fallos[0].ultimaBuena").exists())
                .andExpect(jsonPath("$.lectura.ultimaCompleta").exists());
    }

    @Test
    @DisplayName("dos «Actualizar ahora» seguidos: la segunda dice 409 lectura_en_curso")
    void lecturaEnCurso() throws Exception {
        jdbc.sql("insert into crm.analisis_lectura (id, inicio, estado, origen, en_curso) values (:id, :inicio, 'EN_CURSO', 'A_PEDIDO', true)")
                .param("id", UUID.randomUUID()).param("inicio", Timestamp.from(Instant.now())).update();

        mvc.perform(post(BASE + "/lecturas")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("lectura_en_curso"));
        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.enCurso").value(true));
    }

    @Test
    @DisplayName("el detalle: video contra flyer, mejores y peores por interés, ritmo y evolución")
    void detalle() throws Exception {
        leer();

        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + IG_GRANDE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cuenta.cuentaId").value(IG_GRANDE))
                .andExpect(jsonPath("$.vecesVideoSobreFlyer").isNumber())
                .andExpect(jsonPath("$.formatos", hasSize(2)))
                .andExpect(jsonPath("$.formatos[0].formato").value("VIDEO"))
                .andExpect(jsonPath("$.formatos[0].mejores", hasSize(3)))
                .andExpect(jsonPath("$.formatos[0].peores", hasSize(3)))
                .andExpect(jsonPath("$.formatos[0].todas", hasSize(14)))
                .andExpect(jsonPath("$.formatos[0].mejores[0].interes").isNumber())
                .andExpect(jsonPath("$.formatos[0].mejores[0].vecesLoNormal").isNumber())
                .andExpect(jsonPath("$.formatos[0].mejores[0].multiploVistas").isNumber())
                .andExpect(jsonPath("$.formatos[0].mejores[0].primeraLinea").isNotEmpty())
                .andExpect(jsonPath("$.ritmo.porSemana").isNumber())
                .andExpect(jsonPath("$.ritmo.porFormato", hasSize(2)))
                .andExpect(jsonPath("$.ritmo.porFormato[0].formato").value("VIDEO"))
                .andExpect(jsonPath("$.ritmo.porFormato[0].porMes").isNumber())
                .andExpect(jsonPath("$.ritmo.diaConMas").isNotEmpty())
                .andExpect(jsonPath("$.evolucion[0].mes").isNotEmpty());
    }

    @Test
    @DisplayName("AC-15: con 7 flyers no se puede pedir el análisis de flyers; con 8 o más, sí")
    void sePuedeExplicar() throws Exception {
        leer();

        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + IG_CON_7_FLYERS))
                .andExpect(jsonPath("$.formatos[1].formato").value("FLYER"))
                .andExpect(jsonPath("$.formatos[1].publicaciones").value(7))
                .andExpect(jsonPath("$.formatos[1].sePuedeExplicar").value(false))
                .andExpect(jsonPath("$.formatos[0].sePuedeExplicar").value(false));
        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + IG_GRANDE))
                .andExpect(jsonPath("$.formatos[1].sePuedeExplicar").value(true));
    }

    @Test
    @DisplayName("AC-03: una publicación sin alcance no trae alcance ni interés, y no entra en la mediana")
    void sinAlcance() throws Exception {
        leer();

        mvc.perform(get(BASE + "/cuentas/FACEBOOK/" + FB_UNO)).andExpect(status().isOk())
                .andExpect(jsonPath("$.formatos[0].todas[?(@.id=='" + LectorDeContenidoFalso.VIDEO_SIN_ALCANCE + "')].alcance").isEmpty())
                .andExpect(jsonPath("$.formatos[0].todas[?(@.id=='" + LectorDeContenidoFalso.VIDEO_SIN_ALCANCE + "')].interes").isEmpty())
                .andExpect(jsonPath("$.formatos[0].alcance.muestra").value(9))
                .andExpect(jsonPath("$.formatos[0].publicaciones").value(10));
    }

    @Test
    @DisplayName("una marca filtra las cuentas, y la cuenta sin marca sale sin ella")
    void porMarca() throws Exception {
        leer();
        UUID marca = jdbc.sql("select id from crm.marca where slug = 'escuela-renaser'").query(UUID.class).single();
        jdbc.sql("insert into crm.red_cuenta (id, red, id_externo, usuario, created_at, updated_at, marca_id)"
                + " values (:id, 'INSTAGRAM', :ext, 'analisis.grande', :t, :t, :marca)")
                .param("id", UUID.randomUUID()).param("ext", IG_GRANDE).param("t", Timestamp.from(Instant.now()))
                .param("marca", marca).update();

        mvc.perform(get(BASE + "?marcaId=" + marca)).andExpect(jsonPath("$.cuentas", hasSize(1)))
                .andExpect(jsonPath("$.cuentas[0].cuentaId").value(IG_GRANDE))
                .andExpect(jsonPath("$.cuentas[0].marca.nombre").value("Escuela Renaser"));
        mvc.perform(get(BASE)).andExpect(jsonPath(PARA_ENCONTRAR.formatted(IG_EN_SILENCIO) + ".marca").isEmpty());
    }

    @Test
    @DisplayName("una cuenta que no se ha leído es 404, y un periodo o una red inválidos, 400")
    void entradasInvalidas() throws Exception {
        leer();

        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/no-existe")).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "?dias=7")).andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/cuentas/TIKTOK/" + IG_GRANDE)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("ninguna respuesta lleva la clave de Meta ni el texto completo de una publicación")
    void sinClaves() throws Exception {
        leer();

        String tablero = mvc.perform(get(BASE)).andReturn().getResponse().getContentAsString();
        String detalle = mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + IG_GRANDE)).andReturn().getResponse().getContentAsString();
        assertThat(tablero).doesNotContain(CLAVE);
        assertThat(detalle).doesNotContain(CLAVE).doesNotContain("Segunda línea del texto de ejemplo");
        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + IG_GRANDE)).andExpect(content().string(not(containsString("access_token"))));
    }
}
