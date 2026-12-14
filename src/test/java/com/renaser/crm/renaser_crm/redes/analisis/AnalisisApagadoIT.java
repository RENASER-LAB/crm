package com.renaser.crm.renaser_crm.redes.analisis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LanzarLectura;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LecturaDiaria;
import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.LectorDeContenidoFalso;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/** AC-10 y FR-003: con el interruptor apagado no hay tarea programada ni lectura, y Meta no recibe ninguna consulta nueva. */
@TestPropertySource(properties = "renaser.redes.analisis.habilitado=false")
class AnalisisApagadoIT extends PruebaDeIntegracion {

    @Autowired
    private LanzarLectura lanzar;
    @Autowired
    private LecturaDiaria diaria;
    @Autowired
    private LectorDeContenidoFalso falso;
    @Autowired
    private ApplicationContext contexto;

    @Test
    @DisplayName("apagado: ni «Actualizar ahora» ni la pasada programada leen de Meta, y no existe la tarea programada")
    void apagado() {
        assertThatThrownBy(lanzar::lanzar).isInstanceOf(RecursoNoEncontradoException.class);
        assertThat(diaria.correr()).isEqualTo(LecturaDiaria.Resultado.APAGADO);

        assertThat(falso.llamadas()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.analisis_lectura").query(Long.class).single()).isZero();
        assertThat(contexto.getBeanNamesForType(com.renaser.crm.renaser_crm.redes.analisis.aplicacion.LecturaDiaria.class)).isNotEmpty();
        assertThat(contexto.containsBean("trabajoDeLecturaDiaria")).isFalse();
        assertThat(contexto.containsBean("recuperacionAlArrancar")).isFalse();
        assertThat(contexto.containsBean("trabajoDeExplicaciones")).isFalse();
    }

    @Test
    @DisplayName("apagado: la API responde 404 salvo /estado, que dice que está apagado")
    void apagadoEnLaApi() throws Exception {
        mvc.perform(get("/api/admin/redes/analisis/estado")).andExpect(status().isOk()).andExpect(jsonPath("$.habilitado").value(false));
        mvc.perform(get("/api/admin/redes/analisis")).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/redes/analisis/cuentas/INSTAGRAM/1")).andExpect(status().isNotFound());
        mvc.perform(post("/api/admin/redes/analisis/lecturas")).andExpect(status().isNotFound());
        assertThat(falso.llamadas()).isZero();
    }
}
