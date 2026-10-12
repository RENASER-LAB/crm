package com.renaser.crm.renaser_crm.redes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;

/** La migración de Redes sociales sobre H2: sus restricciones caen aquí antes que en producción (T003). */
class MigracionRedesIT extends PruebaDeIntegracion {

    private Timestamp ahora;
    private Evento evento;

    @BeforeEach
    void preparar() {
        ahora = Timestamp.from(reloj.instant());
        evento = crearEvento("redes-migracion", 0, 3);
    }

    /** Una idea válida con lo mínimo; cada prueba cambia una columna. */
    private int insertarIdea(String columna, Object valor) {
        String sql = """
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en%s)
                values (:id, :titulo, :formato, :objetivo, :peticion, 'consola', :ahora, 'consola', :ahora%s)
                """.formatted(columna == null ? "" : ", " + columna, columna == null ? "" : ", :valor");
        var consulta = jdbc.sql(sql)
                .param("id", Uuid7.nuevo())
                .param("titulo", "Por qué tus clientes no renuevan")
                .param("formato", "REEL")
                .param("objetivo", "AGENDA")
                .param("peticion", UUID.randomUUID())
                .param("ahora", ahora);
        return (columna == null ? consulta : consulta.param("valor", valor)).update();
    }

    private UUID crearCampana(UUID eventoId) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (:id, :evento, 'Campaña de prueba', :codigo, 'ACTIVA', 'test', :ahora, :ahora)
                """)
                .param("id", id).param("evento", eventoId).param("codigo", "c" + id.toString().substring(0, 8))
                .param("ahora", ahora).update();
        return id;
    }

    @Test
    @DisplayName("una idea con lo mínimo entra en la etapa IDEA y sin quitar")
    void ideaMinima() {
        assertThat(insertarIdea(null, null)).isEqualTo(1);

        var fila = jdbc.sql("select etapa, quitada_en, guion, publicar_en from crm.idea_contenido")
                .query((rs, n) -> new Object[] {rs.getString(1), rs.getObject(2), rs.getObject(3), rs.getObject(4)})
                .single();
        assertThat(fila[0]).isEqualTo("IDEA");
        assertThat(fila).satisfies(f -> assertThat(f[1]).isNull(), f -> assertThat(f[2]).isNull(),
                f -> assertThat(f[3]).isNull());
    }

    @Test
    @DisplayName("el título va de 1 a 200 caracteres")
    void titulo() {
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en)
                values (:id, '', 'REEL', 'AGENDA', :p, 'consola', :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("p", UUID.randomUUID()).param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en)
                values (:id, :t, 'REEL', 'AGENDA', :p, 'consola', :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("t", "x".repeat(201)).param("p", UUID.randomUUID())
                .param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("formato, objetivo y etapa solo admiten los valores de su lista")
    void listasCerradas() {
        assertThat(insertarIdea("etapa", "PROGRAMADO")).isEqualTo(1);

        assertThatThrownBy(() -> insertarIdea("etapa", "PUBLICADO")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en)
                values (:id, 'x', 'TIKTOK', 'AGENDA', :p, 'consola', :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("p", UUID.randomUUID()).param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en)
                values (:id, 'x', 'REEL', 'LIKES', :p, 'consola', :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("p", UUID.randomUUID()).param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("el guion admite 4000 caracteres y no uno más")
    void guion() {
        assertThat(insertarIdea("guion", "g".repeat(4000))).isEqualTo(1);
        assertThatThrownBy(() -> insertarIdea("guion", "g".repeat(4001)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("una campaña necesita su evento, y los dos tienen que existir")
    void eventoYCampana() {
        UUID campana = crearCampana(evento.getId());

        assertThat(insertarIdea("evento_id", evento.getId())).isEqualTo(1);
        assertThat(jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, evento_id, campana_id, id_peticion,
                    creado_por, creado_en, actualizado_por, actualizado_en)
                values (:id, 'x', 'REEL', 'AGENDA', :e, :c, :p, 'consola', :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("e", evento.getId()).param("c", campana)
                .param("p", UUID.randomUUID()).param("a", ahora).update()).isEqualTo(1);

        assertThatThrownBy(() -> insertarIdea("campana_id", campana))
                .as("campaña sin evento").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarIdea("evento_id", UUID.randomUUID()))
                .as("evento que no existe").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, evento_id, campana_id, id_peticion,
                    creado_por, creado_en, actualizado_por, actualizado_en)
                values (:id, 'x', 'REEL', 'AGENDA', :e, :c, :p, 'consola', :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("e", evento.getId()).param("c", UUID.randomUUID())
                .param("p", UUID.randomUUID()).param("a", ahora).update())
                .as("campaña que no existe").isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la misma petición no crea dos ideas")
    void idPeticionUnico() {
        UUID peticion = UUID.randomUUID();
        String sql = """
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en)
                values (:id, 'x', 'REEL', 'AGENDA', :p, 'consola', :a, 'consola', :a)
                """;
        jdbc.sql(sql).param("id", Uuid7.nuevo()).param("p", peticion).param("a", ahora).update();

        assertThatThrownBy(() -> jdbc.sql(sql).param("id", Uuid7.nuevo()).param("p", peticion).param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("quitar exige quién, y ningún actor pasa de 60 caracteres")
    void quitadaYActores() {
        assertThatThrownBy(() -> insertarIdea("quitada_en", ahora)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertarIdea("quitada_por", "q".repeat(61)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                insert into crm.idea_contenido (id, titulo, formato, objetivo, id_peticion, creado_por, creado_en,
                    actualizado_por, actualizado_en)
                values (:id, 'x', 'REEL', 'AGENDA', :p, :actor, :a, 'consola', :a)
                """).param("id", Uuid7.nuevo()).param("p", UUID.randomUUID()).param("actor", "a".repeat(61))
                .param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("la copia solo guarda las claves de caché conocidas, una fila por clave")
    void copia() {
        String sql = "insert into crm.redes_copia (clave, datos, generado_en) values (:c, '{}', :a)";
        assertThat(jdbc.sql(sql).param("c", "cuentas").param("a", ahora).update()).isEqualTo(1);
        assertThat(jdbc.sql(sql).param("c", "resumen:17841400000000000:30").param("a", ahora).update()).isEqualTo(1);

        assertThatThrownBy(() -> jdbc.sql(sql).param("c", "estado").param("a", ahora).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql(sql).param("c", "cuentas").param("a", ahora).update())
                .as("una fila por clave").isInstanceOf(DataIntegrityViolationException.class);
    }
}
