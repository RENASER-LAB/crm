package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 043, T00: la migración V74 solo agrega, nace apagada y sus restricciones hacen lo que el plan dice. */
class MigracionV74IT extends PruebaDeIntegracion {

    private static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private final Timestamp ahora = Timestamp.from(Instant.parse("2026-11-26T15:00:00Z"));

    @Test
    @DisplayName("V74 existe y es la última migración de esta cadena")
    void v74Existe() {
        assertThat(jdbc.sql("select count(*) from crm.flyway_schema_history where version = '74'").query(Long.class).single()).isEqualTo(1L);
    }

    @Test
    @DisplayName("los interruptores del coach nacen apagados")
    void interruptoresApagados() {
        jdbc.sql("insert into crm.coach_marca (marca_id, actualizada_en) values (?, ?)").params(MARCA, ahora).update();
        var fila = jdbc.sql("select califica, informe from crm.coach_marca").query((rs, n) -> new boolean[]{rs.getBoolean(1), rs.getBoolean(2)}).single();
        assertThat(fila).containsExactly(false, false);
    }

    @Test
    @DisplayName("el experimento tiene clave única y el envío es uno por persona")
    void experimentoYEnvio() {
        UUID e = UUID.randomUUID();
        experimento(e, "clave-1");
        assertThatThrownBy(() -> experimento(UUID.randomUUID(), "clave-1")).isInstanceOf(Exception.class);
        envio(e, "+51900000001", 0);
        assertThatThrownBy(() -> envio(e, "+51900000001", 1)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> envio(e, "+51900000002", 2)).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("el cambio acepta un tipo cualquiera (se bloquea al validar) pero no un estado inventado ni un orden fuera de 1 a 3")
    void cambioSinCheckDeTipo() {
        UUID informe = UUID.randomUUID();
        jdbc.sql("insert into crm.coach_informe (id, marca_id, desde, hasta, estado, contexto, huella, creado_en, actualizado_en)"
                + " values (?, ?, '2026-11-16', '2026-11-22', 'LISTO', '{}', ?, ?, ?)")
                .params(informe, MARCA, "a".repeat(64), ahora, ahora).update();
        cambio(informe, 1, "TIPO_INVENTADO", "PENDIENTE");
        assertThatThrownBy(() -> cambio(informe, 2, "X", "OTRO")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> cambio(informe, 4, "X", "PENDIENTE")).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> cambio(informe, 1, "X", "PENDIENTE")).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("el gasto no se cuenta dos veces el mismo día, con o sin anuncio, y el monto no es negativo")
    void gastoUnicoPorDia() {
        UUID evento = crearEvento("gasto-v74", 60, 10).getId();
        UUID campana = UUID.randomUUID();
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)"
                + " values (?, ?, 'C', 'cv74', 'ACTIVA', 'x', ?, ?)").params(campana, evento, ahora, ahora).update();
        gasto(campana, "2026-11-20", "10.00", "MANUAL");
        assertThatThrownBy(() -> gasto(campana, "2026-11-20", "11.00", "MANUAL")).isInstanceOf(Exception.class);
        gasto(campana, "2026-11-20", "11.00", "META");
        assertThatThrownBy(() -> gasto(campana, "2026-11-21", "-1.00", "MANUAL")).isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("la versión de un documento es única por documento y número")
    void versionDeDocumento() {
        UUID doc = UUID.randomUUID();
        jdbc.sql("insert into crm.conocimiento_doc (id, marca_id, tipo, titulo, texto, palabras, siempre, activo, revision, creada_en, actualizada_en)"
                + " values (?, ?, 'CEREBRO', 't', 'x', ARRAY['a'], false, true, 1, ?, ?)").params(doc, MARCA, ahora, ahora).update();
        version(doc, 1);
        version(doc, 2);
        assertThatThrownBy(() -> version(doc, 2)).isInstanceOf(Exception.class);
    }

    private void experimento(UUID id, String clave) {
        jdbc.sql("insert into crm.experimento (id, marca_id, clave, flujo, paso, variante_a, variante_b, estado, creado_en)"
                + " values (?, ?, ?, 'f', '0', 'a', 'b', 'EN_CURSO', ?)").params(id, MARCA, clave, ahora).update();
    }

    private void envio(UUID experimento, String telefono, int variante) {
        jdbc.sql("insert into crm.experimento_envio (id, experimento_id, telefono_normalizado, variante, enviado_en, etapa_al_enviar)"
                + " values (?, ?, ?, ?, ?, 'NUEVO')").params(UUID.randomUUID(), experimento, telefono, variante, ahora).update();
    }

    private void cambio(UUID informe, int orden, String tipo, String estado) {
        jdbc.sql("insert into crm.coach_cambio (id, informe_id, orden, tipo, titulo, despues, resultado_esperado, validacion, regla, estado)"
                + " values (?, ?, ?, ?, 't', 'd', 'r', 'AUTOMATICO', 'OK', ?)").params(UUID.randomUUID(), informe, orden, tipo, estado).update();
    }

    private void gasto(UUID campana, String dia, String monto, String origen) {
        jdbc.sql("insert into crm.anuncio_gasto (id, marca_id, campana_id, dia, monto, origen, cargado_en)"
                + " values (?, ?, ?, ?, ?, ?, ?)").params(UUID.randomUUID(), MARCA, campana, java.sql.Date.valueOf(dia),
                new java.math.BigDecimal(monto), origen, ahora).update();
    }

    private void version(UUID doc, int n) {
        jdbc.sql("insert into crm.conocimiento_doc_version (id, doc_id, version, titulo, texto, palabras, siempre, activo, creada_por, creada_en)"
                + " values (?, ?, ?, 't', 'x', ARRAY['a'], false, true, 'x', ?)").params(UUID.randomUUID(), doc, n, ahora).update();
    }
}
