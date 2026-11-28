package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.tablero.aplicacion.LecturaDeGastoMeta;
import com.renaser.crm.renaser_crm.tablero.aplicacion.LeerGastoDeMeta;
import com.renaser.crm.renaser_crm.tablero.infraestructura.GastoMetaFalso;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** Spec 043, C-11 (FR-31, A-03): el gasto se carga a mano (idempotente por día), Meta no lo pisa, y la lectura nace apagada y tolera fallos. */
class GastoIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final LocalDate DIA = LocalDate.of(2026, 11, 20);
    @Autowired GastoMetaFalso falso;
    @Autowired LeerGastoDeMeta leer;
    @Autowired org.springframework.core.env.Environment entorno;

    UUID campana, variante;

    void campana() {
        var evento = crearEvento("gasto-it", 60, 10);
        campana = Uuid7.nuevo();
        variante = Uuid7.nuevo();
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en) values (?, ?, 'C', 'gastac01', 'ACTIVA', 'x', ?, ?)")
                .params(campana, evento.getId(), t, t).update();
        jdbc.sql("insert into crm.campana_variante (id, campana_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en) values (?, ?, 'V', 'gastav01', 'ACTIVA', 'x', ?, ?)")
                .params(variante, campana, t, t).update();
    }

    void cargar(String variante, String monto, int estado) throws Exception {
        mvc.perform(put("/api/admin/tablero/gasto").contentType(MediaType.APPLICATION_JSON).content("{\"campanaId\":\"" + campana + "\",\"varianteId\":" + variante
                + ",\"dia\":\"" + DIA + "\",\"monto\":" + monto + "}")).andExpect(status().is(estado));
    }

    BigDecimal total() {
        return jdbc.sql("select coalesce(sum(monto), 0) from crm.anuncio_gasto").query(BigDecimal.class).single();
    }

    @Test
    @DisplayName("la carga manual guarda por día y es idempotente por campaña, anuncio, día y origen (repetir reemplaza, no suma); un monto negativo es 422")
    void manual() throws Exception {
        campana();
        cargar("null", "100.00", 204);
        cargar("null", "120.50", 204);
        cargar("\"" + variante + "\"", "30", 204);
        assertThat(jdbc.sql("select count(*) from crm.anuncio_gasto").query(Long.class).single()).isEqualTo(2L);
        assertThat(total()).isEqualByComparingTo("150.50");
        cargar("null", "-1", 422);
        cargar("null", "10.123", 422);
        assertThat(total()).isEqualByComparingTo("150.50");
        mvc.perform(put("/api/admin/tablero/gasto").contentType(MediaType.APPLICATION_JSON).content("{\"campanaId\":\"" + UUID.randomUUID() + "\",\"dia\":\"" + DIA
                + "\",\"monto\":5}")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("la lectura de Meta (con el falso) trae gasto por el código (c:…) del anuncio, no pisa lo manual y un fallo de Meta es un motivo, no una excepción")
    void meta() throws Exception {
        campana();
        Timestamp t = Timestamp.from(Instant.now());
        UUID cuenta = Uuid7.nuevo();
        jdbc.sql("insert into crm.cuenta_anuncios (id, id_externo, nombre, marca_id, estado, creada_en, actualizada_en) values (?, 'act_1', 'Cuenta', ?, 'ACTIVA', ?, ?)")
                .params(cuenta, MARCA, t, t).update();
        cargar("\"" + variante + "\"", "30.00", 204);                       // manual del anuncio el día 20
        falso.programar(new LecturaDeGastoMeta.Resultado(true, null, List.of(
                new LecturaDeGastoMeta.Fila("Anuncio (c:gastav01)", DIA, new BigDecimal("99.00"), "PEN"),            // lo manual gana
                new LecturaDeGastoMeta.Fila("Anuncio (c:gastav01)", DIA.plusDays(1), new BigDecimal("12.00"), "PEN"),
                new LecturaDeGastoMeta.Fila("Anuncio (c:gastav01)", DIA.plusDays(1), new BigDecimal("8.00"), "PEN"),
                new LecturaDeGastoMeta.Fila("Otro (c:gastac01)", DIA, new BigDecimal("5.00"), "PEN"),
                new LecturaDeGastoMeta.Fila("Sin código", DIA, new BigDecimal("7.00"), "PEN"),
                new LecturaDeGastoMeta.Fila("En dólares (c:gastav01)", DIA, new BigDecimal("7.00"), "USD"))));
        assertThat(leer.leer(DIA, DIA.plusDays(1))).isEqualTo(2);
        assertThat(jdbc.sql("select monto from crm.anuncio_gasto where origen = 'MANUAL'").query(BigDecimal.class).single()).isEqualByComparingTo("30.00");
        assertThat(jdbc.sql("select monto from crm.anuncio_gasto where origen = 'META' and variante_id is not null").query(BigDecimal.class).single()).isEqualByComparingTo("20.00");
        assertThat(jdbc.sql("select monto from crm.anuncio_gasto where origen = 'META' and variante_id is null").query(BigDecimal.class).single()).isEqualByComparingTo("5.00");
        leer.leer(DIA, DIA.plusDays(1));                                     // repetir no duplica
        assertThat(jdbc.sql("select count(*) from crm.anuncio_gasto").query(Long.class).single()).isEqualTo(3L);

        // si después alguien carga el dato a mano, el de Meta de ese día se quita (no se cuenta dos veces)
        cargar("\"" + variante + "\"", "25.00", 204);
        cargar("\"" + variante + "\"", "40.00", 204);
        assertThat(jdbc.sql("select count(*) from crm.anuncio_gasto where origen = 'META' and variante_id is not null").query(Long.class).single()).isEqualTo(1L);

        falso.programar(LecturaDeGastoMeta.Resultado.noDisponible("limite_de_uso"));
        assertThat(leer.leer(DIA, DIA)).isZero();
        falso.programar(new LecturaDeGastoMeta.Resultado(true, null, List.of()));
    }

    @Test
    @DisplayName("la lectura programada nace apagada: el cron por defecto es «-» y en las pruebas también")
    void apagadaPorDefecto() {
        assertThat(entorno.getProperty("renaser.tablero.gasto-meta.lectura-cron", "-")).isEqualTo("-");
        assertThat(entorno.getProperty("renaser.tablero.gasto-meta.modo", "fake")).isEqualTo("fake");
    }
}
