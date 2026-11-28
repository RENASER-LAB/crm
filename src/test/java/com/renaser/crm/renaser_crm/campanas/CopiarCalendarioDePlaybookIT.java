package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.grupos.aplicacion.CopiarCalendarioDePlaybook;
import com.renaser.crm.renaser_crm.campanas.aplicacion.SembradorDePlaybooks;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Spec 044, G1, C-05: crear una campaña desde un playbook trae su calendario de grupos con fechas reales a partir de la fecha del evento,
 * no programa nada (el publicador nace apagado) y editar la copia no cambia el modelo.
 */
class CopiarCalendarioDePlaybookIT extends PruebaDeAltas {

    @Autowired SembradorDePlaybooks sembrador;
    @Autowired CopiarCalendarioDePlaybook copiador;

    UUID modelo;
    UUID grupo;

    @BeforeEach
    void sembrar() {
        sembrador.sembrar();
        modelo = jdbc.sql("select id from crm.campana where playbook = 'EVENTO_GRATUITO'").query(UUID.class).single();
        grupo = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.grupo_whatsapp (id, nombre, enlace, ciudades, ciudades_texto, fuera_del_peru, activo, revision,
                creado_por, creado_en, actualizado_en) values (?, 'Arequipa', 'https://chat.whatsapp.com/xyz', ?, ?, false, true, 1, 'prueba', ?, ?)""")
                .params(grupo, new String[]{"arequipa"}, new String[]{"Arequipa"}, ahora, ahora).update();
        plantilla(-2, "09:00", "Falta poco");
        plantilla(0, "07:30", "Hoy es el día");
    }

    @AfterEach
    void limpiar() {
        com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos.todo(jdbc);
    }

    void plantilla(int dias, String hora, String texto) {
        jdbc.sql("""
                insert into crm.plantilla_publicacion_grupo (id, campana_modelo_id, grupo_id, dias_desde_evento, hora, tipo, redacciones)
                values (?, ?, ?, ?, ?, 'TEXTO', ?)""")
                .params(UUID.randomUUID(), modelo, grupo, dias, LocalTime.parse(hora), new String[]{texto}).update();
    }

    String cuerpo(LocalDate fecha) {
        return """
                {"evento":{"nombre":"Evento con calendario","quienDirige":"Ana Torres"},"copiarDe":"%s","prepararConIA":false,
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa","sede":"Hotel","cupos":80}}"""
                .formatted(modelo, fecha);
    }

    @Test
    @DisplayName("la campaña nace con las publicaciones del modelo a sus fechas reales, sin publicador encendido, y el modelo no cambia")
    void copiaConFechasReales() throws Exception {
        LocalDate fecha = LocalDate.now(zona).plusDays(30);
        JsonNode creada = json(alta(UUID.randomUUID(), cuerpo(fecha)).andExpect(status().isCreated()));
        UUID campana = UUID.fromString(creada.get("campanaId").asString());

        List<String> horas = jdbc.sql("select programada_para from crm.publicacion_grupo where campana_id = ? order by programada_para")
                .param(campana).query((rs, i) -> rs.getTimestamp(1).toInstant().atZone(zona).toLocalDateTime().toString()).list();
        assertThat(horas).containsExactly(fecha.minusDays(2).atTime(9, 0).toString(), fecha.atTime(7, 30).toString());
        assertThat(jdbc.sql("select publicador_asistido from crm.campana where id = ?").param(campana).query(Boolean.class).single()).isFalse();
        assertThat(jdbc.sql("select distinct estado from crm.publicacion_grupo where campana_id = ?").param(campana).query(String.class).single())
                .as("el grupo no tiene administradora").isEqualTo("SIN_ADMIN");

        jdbc.sql("update crm.publicacion_grupo set redacciones = ? where campana_id = ?").params(new String[]{"Cambiada"}, campana).update();
        assertThat(jdbc.sql("select count(*) from crm.plantilla_publicacion_grupo where campana_modelo_id = ?").param(modelo).query(Long.class).single())
                .isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from crm.publicacion_grupo where campana_id = ?").param(modelo).query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("repetir la copia no duplica y un modelo sin calendario no copia nada")
    void idempotente() throws Exception {
        JsonNode creada = json(alta(UUID.randomUUID(), cuerpo(LocalDate.now(zona).plusDays(30))).andExpect(status().isCreated()));
        UUID campana = UUID.fromString(creada.get("campanaId").asString());
        assertThat(copiador.copiar(modelo, campana)).isZero();
        assertThat(jdbc.sql("select count(*) from crm.publicacion_grupo where campana_id = ?").param(campana).query(Long.class).single()).isEqualTo(2);
        jdbc.sql("delete from crm.plantilla_publicacion_grupo").update();
        jdbc.sql("delete from crm.publicacion_grupo").update();
        assertThat(copiador.copiar(modelo, campana)).isZero();
    }
}
