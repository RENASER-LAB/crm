package com.renaser.crm.renaser_crm.redes.analisis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.redes.analisis.infraestructura.RecuperacionAlArrancar;

/** Al arrancar, lo que un proceso anterior dejó en curso se da por interrumpido (spec 050): la lectura y la explicación. */
class RecuperacionAlArrancarIT extends PruebaDeIntegracion {

    @Autowired
    private RecuperacionAlArrancar recuperacion;

    private void lecturaEnCurso() {
        jdbc.sql("insert into crm.analisis_lectura (id, inicio, estado, origen, en_curso) values (:id, :t, 'EN_CURSO', 'A_PEDIDO', true)")
                .param("id", UUID.randomUUID()).param("t", Timestamp.from(Instant.now())).update();
    }

    private void explicacionEnCurso() {
        jdbc.sql("insert into crm.analisis_explicacion (id, red, cuenta_id, formato, dias, estado, huella, publicaciones, pedido,"
                + " creada_en, iniciada_en) values (:id, 'INSTAGRAM', 'c', 'FLYER', 365, 'EN_CURSO', 'h', 6, '{}', :t, :t)")
                .param("id", UUID.randomUUID()).param("t", Timestamp.from(Instant.now())).update();
    }

    @Test
    @DisplayName("una lectura en curso de un proceso anterior queda fallida con su motivo, y «Actualizar ahora» vuelve a servir")
    void lecturaEnCurso_seInterrumpe() throws Exception {
        lecturaEnCurso();
        mvc.perform(post("/api/admin/redes/analisis/lecturas")).andExpect(status().isConflict());

        recuperacion.recuperar();

        assertThat(jdbc.sql("select estado from crm.analisis_lectura").query(String.class).single()).isEqualTo("FALLIDA");
        assertThat(jdbc.sql("select motivo from crm.analisis_lectura").query(String.class).single()).contains("interrumpió");
        mvc.perform(get("/api/admin/redes/analisis")).andExpect(jsonPath("$.lectura.enCurso").value(false))
                .andExpect(jsonPath("$.lectura.problema").exists());
        mvc.perform(post("/api/admin/redes/analisis/lecturas")).andExpect(status().isAccepted());
    }

    @Test
    @DisplayName("una explicación en curso queda fallida con su motivo, y las pendientes y las listas no se tocan")
    void explicacionEnCurso_seInterrumpe() {
        explicacionEnCurso();
        jdbc.sql("insert into crm.analisis_explicacion (id, red, cuenta_id, formato, dias, estado, huella, publicaciones, pedido, creada_en)"
                + " values (:id, 'INSTAGRAM', 'c', 'VIDEO', 365, 'PENDIENTE', 'h2', 6, '{}', :t)")
                .param("id", UUID.randomUUID()).param("t", Timestamp.from(Instant.now())).update();

        recuperacion.recuperar();

        assertThat(jdbc.sql("select count(*) from crm.analisis_explicacion where estado = 'FALLIDA' and motivo is not null")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("select count(*) from crm.analisis_explicacion where estado = 'PENDIENTE'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("sin nada en curso no hace nada")
    void sinNada() {
        recuperacion.recuperar();

        assertThat(jdbc.sql("select count(*) from crm.analisis_lectura").query(Long.class).single()).isZero();
    }
}
