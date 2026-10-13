package com.renaser.crm.renaser_crm.redes;

import static com.renaser.crm.renaser_crm.redes.TiktokConexionIT.BASE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheTiktok;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuenta;
import com.renaser.crm.renaser_crm.redes.dominio.TiktokFotoCuentaRepository;
import com.renaser.crm.renaser_crm.redes.infraestructura.ImplementacionTiktok;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.TiktokFalso.Fallo;

/**
 * {@code GET /api/admin/redes/tiktok/resumen} (specs/007, T039) con el falso y fotos sembradas: en vivo, con la
 * copia de la última foto, sin conexión ni fotos (409), con TikTok caído sin foto (502) y la caché de 10 minutos.
 * Sin la app (503) va en {@code TiktokSinAppIT}, con otro modo.
 */
class TiktokResumenIT extends PruebaDeIntegracion {

    private static final String RESUMEN = BASE + "/resumen";

    @Autowired
    private ImplementacionTiktok implementacion;

    @Autowired
    private CacheTiktok cache;

    @Autowired
    private TiktokFotoCuentaRepository fotos;

    private TiktokFalso falso;
    private LocalDate hoy;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso = (TiktokFalso) implementacion;
        falso.simular(Fallo.NINGUNO);
        cache.olvidar();
        hoy = LocalDate.now(reloj.withZone(ZoneId.of("America/Lima")));
    }

    private void foto(LocalDate dia, Long seguidores) {
        fotos.save(new TiktokFotoCuenta(TiktokFalso.OPEN_ID, dia, seguidores, 100L, 200_000L, 40L, TiktokFalso.USUARIO,
                "Renaser Demo", dia.atTime(6, 0).atZone(ZoneId.of("America/Lima")).toInstant()));
    }

    @Test
    @DisplayName("sin conexión y sin ninguna foto: 409 SIN_CONEXION en application/problem+json")
    void sinConexion() throws Exception {
        mvc.perform(get(RESUMEN))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.codigo").value("SIN_CONEXION"));
    }

    @Test
    @DisplayName("en vivo: las cifras de ahora, el cambio contra la primera foto del periodo, la serie con huecos y «No disponible»")
    void enVivo() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");  // toma la foto de hoy
        foto(hoy.minusDays(3), 11_900L);
        foto(hoy.minusDays(5), null);   // TikTok no dio los seguidores ese día: ni punto ni 0
        foto(hoy.minusDays(10), 11_800L);
        long ahora = fotos.findByOpenIdAndDia(TiktokFalso.OPEN_ID, hoy).orElseThrow().getSeguidores();

        mvc.perform(get(RESUMEN).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodo.dias").value(7))
                .andExpect(jsonPath("$.periodo.desde").value(hoy.minusDays(7).toString()))
                .andExpect(jsonPath("$.periodo.hasta").value(hoy.toString()))
                .andExpect(jsonPath("$.cuenta.usuario").value(TiktokFalso.USUARIO))
                .andExpect(jsonPath("$.cuenta.foto").isString())
                .andExpect(jsonPath("$.ahora.seguidores").value(ahora))
                .andExpect(jsonPath("$.ahora.videos").value(45))
                .andExpect(jsonPath("$.cambio.desdeFecha").value(hoy.minusDays(5).toString()))
                .andExpect(jsonPath("$.cambio.cifras.seguidores").doesNotExist())
                .andExpect(jsonPath("$.cambio.cifras.videos").value(5))
                .andExpect(jsonPath("$.serieSeguidores", hasSize(2)))
                .andExpect(jsonPath("$.serieSeguidores[0].fecha").value(hoy.minusDays(3).toString()))
                .andExpect(jsonPath("$.serieSeguidores[0].valor").value(11_900))
                .andExpect(jsonPath("$.serieSeguidores[1].fecha").value(hoy.toString()))
                .andExpect(jsonPath("$.datosDesde").value(hoy.minusDays(10).toString()))
                .andExpect(jsonPath("$.noDisponibles", contains("ALCANCE", "TIEMPO_DE_VISIONADO", "FUENTES_DE_TRAFICO",
                        "AUDIENCIA")))
                .andExpect(jsonPath("$.copia").value(false))
                .andExpect(jsonPath("$.copiaMotivo").doesNotExist())
                .andExpect(jsonPath("$.generadoEn").isString());

        mvc.perform(get(RESUMEN).param("dias", "30"))
                .andExpect(jsonPath("$.periodo.dias").value(30))
                .andExpect(jsonPath("$.cambio.desdeFecha").value(hoy.minusDays(10).toString()))
                .andExpect(jsonPath("$.cambio.cifras.seguidores").value(ahora - 11_800))
                .andExpect(jsonPath("$.serieSeguidores", hasSize(3)));

        String cuerpo = mvc.perform(get(RESUMEN)).andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain(TiktokFalso.OPEN_ID).doesNotContain("ACCESO-FALSO");
    }

    @Test
    @DisplayName("con solo la foto de hoy: sin cambio, y datosDesde dice desde cuándo hay evolución")
    void unaSolaFoto() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");

        mvc.perform(get(RESUMEN).param("dias", "14"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cambio").doesNotExist())
                .andExpect(jsonPath("$.datosDesde").value(hoy.toString()))
                .andExpect(jsonPath("$.serieSeguidores", hasSize(1)));
    }

    @Test
    @DisplayName("TikTok caído: la última foto, marcada copia, con su hora y el motivo; sin foto de perfil")
    void copia() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        jdbc.sql("delete from crm.redes_tiktok_foto_video").update();
        jdbc.sql("delete from crm.redes_tiktok_foto_cuenta").update();
        foto(hoy.minusDays(4), 11_500L);
        foto(hoy.minusDays(1), 11_700L);
        cache.olvidar();
        falso.simular(Fallo.CAIDO);

        mvc.perform(get(RESUMEN).param("dias", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").isString())
                .andExpect(jsonPath("$.generadoEn").value(hoy.minusDays(1).atTime(6, 0)
                        .atZone(ZoneId.of("America/Lima")).toInstant().toString()))
                .andExpect(jsonPath("$.ahora.seguidores").value(11_700))
                .andExpect(jsonPath("$.cuenta.usuario").value(TiktokFalso.USUARIO))
                .andExpect(jsonPath("$.cuenta.foto").doesNotExist())
                .andExpect(jsonPath("$.cambio.desdeFecha").value(hoy.minusDays(4).toString()))
                .andExpect(jsonPath("$.cambio.cifras.seguidores").value(200));
    }

    @Test
    @DisplayName("TikTok caído y sin ninguna foto: 502 TIKTOK_NO_DISPONIBLE; limitando: 502 LIMITE_DE_LLAMADAS")
    void caidoSinFoto() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        jdbc.sql("delete from crm.redes_tiktok_foto_video").update();
        jdbc.sql("delete from crm.redes_tiktok_foto_cuenta").update();
        cache.olvidar();

        falso.simular(Fallo.CAIDO);
        mvc.perform(get(RESUMEN)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.codigo").value("TIKTOK_NO_DISPONIBLE"));

        falso.simular(Fallo.LIMITE);
        mvc.perform(get(RESUMEN)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.codigo").value("LIMITE_DE_LLAMADAS"));
    }

    @Test
    @DisplayName("para reconectar: con foto, la copia; sin foto, 409 RECONECTAR")
    void reconectar() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        jdbc.sql("update crm.redes_tiktok_conexion set estado = 'RECONECTAR', motivo = 'Se retiró en TikTok.'").update();

        mvc.perform(get(RESUMEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.copiaMotivo").value("Se retiró en TikTok."));

        jdbc.sql("delete from crm.redes_tiktok_foto_video").update();
        jdbc.sql("delete from crm.redes_tiktok_foto_cuenta").update();
        mvc.perform(get(RESUMEN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("RECONECTAR"));
    }

    @Test
    @DisplayName("desconectada: las fotos se quedan y se enseñan como copia")
    void desconectadaConFotos() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        mvc.perform(delete(BASE + "/conexion").param("staffUsuario", "Ana")).andExpect(status().isNoContent());

        mvc.perform(get(RESUMEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copia").value(true))
                .andExpect(jsonPath("$.cuenta.usuario").value(TiktokFalso.USUARIO));
    }

    @Test
    @DisplayName("10 minutos en caché: con TikTok caído sigue el vivo; con actualizar=true, se pregunta y sale la copia")
    void cacheYActualizar() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");
        mvc.perform(get(RESUMEN)).andExpect(jsonPath("$.copia").value(false));

        falso.simular(Fallo.CAIDO);
        mvc.perform(get(RESUMEN)).andExpect(jsonPath("$.copia").value(false));
        mvc.perform(get(RESUMEN).param("actualizar", "true")).andExpect(jsonPath("$.copia").value(true));
    }

    @Test
    @DisplayName("dias fuera de 7, 14 o 30: 400")
    void diasInvalido() throws Exception {
        TiktokConexionIT.conectarPorLaApi(mvc, "Ana");

        mvc.perform(get(RESUMEN).param("dias", "8")).andExpect(status().isBadRequest());
        mvc.perform(get(RESUMEN).param("dias", "siete")).andExpect(status().isBadRequest());
    }
}
