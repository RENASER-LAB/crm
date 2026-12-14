package com.renaser.crm.renaser_crm.redes.analisis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.AlmacenDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LectorDeContenido;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LeerCuentas;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.Origen;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.RegistroDeLecturas;
import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso;
import com.renaser.crm.renaser_crm.redes.aplicacion.CacheRedes;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso;
import com.renaser.crm.renaser_crm.redes.infraestructura.LectorInstagramFalso.Fallo;

/**
 * FR-029 y FR-030 (spec 050): por qué no se pudo leer (`problema`) y qué pasa con la clave (`avisoClave`) salen en el estado de la
 * lectura, también cuando ya hay datos guardados, y se guardan al leer: pedir el tablero nunca le pregunta nada a Meta.
 */
@TestPropertySource(properties = "renaser.redes.meta.token=" + EstadoDeLecturaIT.CLAVE)
class EstadoDeLecturaIT extends PruebaDeIntegracion {

    static final String CLAVE = "CLAVE-DE-PRUEBA-123";
    private static final String BASE = "/api/admin/redes/analisis";

    @Autowired
    private LectorDeContenidoFalso falso;
    @MockitoSpyBean
    private LectorInstagramFalso instagram;
    @Autowired
    private CacheRedes cache;
    @Autowired
    private RegistroDeLecturas lecturas;
    @Autowired
    private AlmacenDeContenido almacen;

    @BeforeEach
    @AfterEach
    void empezarLimpio() {
        falso.restablecer();
        instagram.simular(Fallo.NINGUNO);
        cache.olvidar();
    }

    private void leer() throws Exception {
        mvc.perform(post(BASE + "/lecturas")).andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("sin problemas ni avisos: ni «problema» ni «avisoClave» en el JSON")
    void todoBien() throws Exception {
        leer();

        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.problema").doesNotExist())
                .andExpect(jsonPath("$.lectura.avisoClave").doesNotExist());
    }

    @Test
    @DisplayName("si la clave no vale, la lectura falla entera y la pantalla dice por qué, con los datos de antes todavía ahí")
    void claveInvalidaConDatosGuardados() throws Exception {
        leer();
        falso.simularClaveInvalida(true);
        leer();

        String cuerpo = mvc.perform(get(BASE)).andExpect(status().isOk())
                .andExpect(jsonPath("$.lectura.problema").value(containsString("clave de Meta")))
                .andExpect(jsonPath("$.cuentas", hasSize(5)))
                .andExpect(jsonPath("$.lectura.ultimaCompleta").exists())
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain(CLAVE);

        // La próxima lectura que sale bien borra el problema.
        falso.restablecer();
        leer();
        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.problema").doesNotExist());
    }

    @Test
    @DisplayName("si Meta no responde, el problema lo dice en una frase para personas, sin el texto de Meta")
    void metaCaida() throws Exception {
        LectorDeContenido caido = new LectorDeContenido() {
            @Override
            public List<CuentaDeContenido> cuentas() {
                throw new FalloMeta.NoDisponible("Meta says (#1) An unknown error " + CLAVE, 1, null);
            }

            @Override
            public List<PublicacionLeida> publicaciones(CuentaDeContenido cuenta, Instant desde) {
                throw new IllegalStateException();
            }
        };
        Clock reloj = Clock.systemUTC();
        new LeerCuentas(caido, lecturas, almacen, reloj, cache).leer(lecturas.iniciar(Origen.A_PEDIDO, reloj.instant()).orElseThrow(), false);

        String cuerpo = mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.problema").value(containsString("Meta no respondió")))
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("unknown error").doesNotContain(CLAVE);
    }

    @Test
    @DisplayName("si todas las cuentas fallan, es un fallo entero y también sale el problema; si alguna se lee, no")
    void todasFallan() throws Exception {
        for (String id : List.of(LectorDeContenidoFalso.IG_GRANDE, LectorDeContenidoFalso.IG_CON_7_FLYERS,
                LectorDeContenidoFalso.IG_EN_SILENCIO, LectorDeContenidoFalso.FB_UNO, LectorDeContenidoFalso.FB_DOS)) {
            falso.fallarEn(id);
        }
        leer();
        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.problema").value(containsString("Meta no respondió")));

        falso.restablecer();
        falso.fallarEn(LectorDeContenidoFalso.IG_GRANDE);
        leer();
        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.problema").doesNotExist())
                .andExpect(jsonPath("$.lectura.fallos", hasSize(1)));
    }

    @Test
    @DisplayName("una clave temporal avisa cuándo vence")
    void claveTemporal() throws Exception {
        instagram.simular(Fallo.CLAVE_TEMPORAL);
        leer();

        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.avisoClave").value(containsString("temporal")))
                .andExpect(jsonPath("$.lectura.avisoClave").value(containsString("vence")));
    }

    @Test
    @DisplayName("una clave a la que le falta un permiso necesario lo nombra")
    void faltaUnPermiso() throws Exception {
        instagram.simular(Fallo.FALTAN_PERMISOS_FACEBOOK);
        leer();

        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.avisoClave").value(containsString("read_insights")));
    }

    @Test
    @DisplayName("una clave que no vale también deja su aviso, y el aviso se queda hasta la próxima lectura")
    void claveNoVale() throws Exception {
        instagram.simular(Fallo.CLAVE_INVALIDA);
        leer();

        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.avisoClave").value(containsString("no es válida")));
    }

    @Test
    @DisplayName("FR-006: pedir el tablero o el detalle no le pregunta nada a Meta, ni la clave ni las cuentas")
    void elGetNoLlamaAMeta() throws Exception {
        instagram.simular(Fallo.CLAVE_TEMPORAL);
        leer();
        clearInvocations(instagram);
        int llamadas = falso.llamadas();
        cache.olvidar();

        mvc.perform(get(BASE)).andExpect(jsonPath("$.lectura.avisoClave").exists());
        mvc.perform(get(BASE + "/cuentas/INSTAGRAM/" + LectorDeContenidoFalso.IG_GRANDE)).andExpect(jsonPath("$.lectura.avisoClave").exists());

        verify(instagram, never()).estadoClave();
        assertThat(falso.llamadas()).isEqualTo(llamadas);
    }
}
