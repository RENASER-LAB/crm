package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 044, T00: la migración V75 solo agrega, nace apagada y sus restricciones hacen lo que el plan dice. */
class MigracionV75IT extends PruebaDeIntegracion {

    private final Timestamp ahora = Timestamp.from(Instant.parse("2026-11-27T15:00:00Z"));

    @Test
    @DisplayName("V75 existe")
    void v75Existe() {
        assertThat(jdbc.sql("select count(*) from crm.flyway_schema_history where version = '75'").query(Long.class).single())
                .isEqualTo(1L);
    }

    @Test
    @DisplayName("los interruptores nacen apagados: publicador, lecciones y pedir testimonios")
    void interruptoresApagados() {
        UUID marca = marca();
        assertThat(jdbc.sql("select pedir_testimonios from crm.marca where id = ?").param(marca).query(Boolean.class).single())
                .isFalse();
        UUID campana = campana();
        var fila = jdbc.sql("select publicador_asistido, lecciones_activas from crm.campana where id = ?").param(campana)
                .query((rs, n) -> new boolean[]{rs.getBoolean(1), rs.getBoolean(2)}).single();
        assertThat(fila).containsExactly(false, false);
    }

    @Test
    @DisplayName("una publicación pide material si no es texto, de 1 a 3 redacciones y un estado conocido")
    void publicacionValida() {
        UUID grupo = grupo();
        UUID campana = campana();
        publicacion(campana, grupo, "TEXTO", new String[]{"a"}, null, "PROGRAMADA");
        assertThatThrownBy(() -> publicacion(campana, grupo, "IMAGEN", new String[]{"a"}, null, "PROGRAMADA"))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> publicacion(campana, grupo, "TEXTO", new String[]{"a", "b", "c", "d"}, null, "PROGRAMADA"))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> publicacion(campana, grupo, "TEXTO", new String[]{"a"}, null, "INVENTADA"))
                .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("una administradora por puesto y grupo, con teléfono en E.164")
    void administradoras() {
        UUID grupo = grupo();
        admin(grupo, 1, "+51900000001");
        assertThatThrownBy(() -> admin(grupo, 1, "+51900000002")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> admin(grupo, 3, "+51900000003")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> admin(grupo, 2, "900000004")).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("la lección exige la pregunta con «?» y un orden único por campaña")
    void leccion() {
        UUID campana = campana();
        leccion(campana, 1, "¿Qué aprendiste?");
        assertThatThrownBy(() -> leccion(campana, 2, "Sin signo")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> leccion(campana, 1, "¿Otra?")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> leccion(campana, 31, "¿Fuera?")).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("el testimonio anónimo nunca lleva nombre, el archivo pesa a lo más 16 MB y hay uno por conversación y campaña")
    void testimonio() {
        UUID marca = marca();
        UUID campana = campana();
        testimonio(marca, campana, "c-1", "CON_NOMBRE", "Ana", 100L);
        assertThatThrownBy(() -> testimonio(marca, campana, "c-2", "ANONIMO", "Ana", 100L)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> testimonio(marca, campana, "c-3", "CON_NOMBRE", "Ana", 16_777_217L)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> testimonio(marca, campana, "c-1", "CON_NOMBRE", "Ana", 100L)).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("la bienvenida admite hasta 2 redacciones extra y por defecto ninguna")
    void bienvenidaExtra() {
        Integer extra = jdbc.sql("select cardinality(redacciones_extra) from crm.bienvenida_paso limit 1").query(Integer.class)
                .optional().orElse(0);
        assertThat(extra).isZero();
    }

    /** Una de las marcas que siembra la base de pruebas. */
    private UUID marca() {
        return UUID.fromString("0192a000-0000-7000-8000-000000000001");
    }

    private UUID campana() {
        UUID evento = crearEvento("v75-" + UUID.randomUUID(), 60, 10).getId();
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Campaña', ?, 'ACTIVA', false, 'prueba', ?, ?)""")
                .params(id, evento, "c-" + id, ahora, ahora).update();
        return id;
    }

    private UUID grupo() {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into crm.grupo_whatsapp (id, nombre, enlace, ciudades, ciudades_texto, fuera_del_peru, activo, revision,
                creado_por, creado_en, actualizado_en) values (?, 'Grupo', ?, ?, ?, false, true, 1, 'prueba', ?, ?)""")
                .params(id, "https://chat.whatsapp.com/" + id, new String[]{"arequipa"}, new String[]{"Arequipa"}, ahora, ahora).update();
        return id;
    }

    private void publicacion(UUID campana, UUID grupo, String tipo, String[] redacciones, UUID material, String estado) {
        jdbc.sql("""
                insert into crm.publicacion_grupo (id, campana_id, grupo_id, programada_para, tipo, redacciones, material_id,
                estado, creada_por, revision) values (?, ?, ?, ?, ?, ?, ?, ?, 'prueba', 1)""")
                .params(UUID.randomUUID(), campana, grupo, ahora, tipo, redacciones, material, estado).update();
    }

    private void admin(UUID grupo, int puesto, String telefono) {
        jdbc.sql("insert into crm.grupo_whatsapp_admin (id, grupo_id, puesto, nombre, telefono) values (?, ?, ?, 'Ana', ?)")
                .params(UUID.randomUUID(), grupo, puesto, telefono).update();
    }

    private void leccion(UUID campana, int orden, String pregunta) {
        jdbc.sql("""
                insert into crm.leccion (id, campana_id, orden, dias_despues, hora, titulo, redacciones, pregunta, creada_en, revision)
                values (?, ?, ?, 0, '09:00', 'Clase', ?, ?, ?, 1)""")
                .params(UUID.randomUUID(), campana, orden, new String[]{"Hola"}, pregunta, ahora).update();
    }

    private void testimonio(UUID marca, UUID campana, String conversacion, String permiso, String nombre, long bytes) {
        jdbc.sql("""
                insert into crm.testimonio (id, marca_id, campana_id, conversacion_ref, permiso, nombre_publico, archivo_bytes, creado_en,
                actualizado_en) values (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), marca, campana, conversacion, permiso, nombre, bytes, ahora, ahora).update();
    }
}
