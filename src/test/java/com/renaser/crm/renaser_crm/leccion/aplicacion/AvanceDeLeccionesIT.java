package com.renaser.crm.renaser_crm.leccion.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.AvanceDeLecciones;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Spec 044, G5, A-03: el cuaderno de lecciones en H2. La respuesta cuenta para la última lección enviada sin respuesta, una sola vez. */
class AvanceDeLeccionesIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51987654321";
    @Autowired AvanceDeLecciones avance;

    private UUID asistente() {
        UUID evento = crearEvento("avance-" + UUID.randomUUID(), 60, 10).getId();
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, estado, creado_en, actualizado_en) values (?, ?, 'Ana', ?, 'INSCRITO', ?, ?)")
                .params(id, evento, TELEFONO, ahora, ahora).update();
        return id;
    }

    @Test
    @DisplayName("enviada es idempotente, responder marca la última sin respuesta una sola vez y recordar no pisa")
    void cuaderno() {
        UUID a = asistente();
        Instant t = Instant.parse("2026-11-27T15:00:00Z");
        avance.enviada(a, 1, t);
        avance.enviada(a, 1, t.plusSeconds(99));
        assertThat(avance.de(a, 1).orElseThrow().enviadaEn()).isEqualTo(t);
        assertThat(avance.de(a, 2)).isEmpty();

        avance.recordada(a, 1, t.plusSeconds(10));
        avance.recordada(a, 1, t.plusSeconds(20));
        assertThat(avance.de(a, 1).orElseThrow().recordadaEn()).isEqualTo(t.plusSeconds(10));

        assertThat(avance.responder(TELEFONO, t.plusSeconds(60))).containsExactly(new AvanceDeLecciones.Respondida(a, 1));
        assertThat(avance.responder(TELEFONO, t.plusSeconds(90))).as("el segundo aviso no cuenta").isEmpty();
        assertThat(avance.de(a, 1).orElseThrow().respondidaEn()).isEqualTo(t.plusSeconds(60));

        avance.enviada(a, 2, t.plusSeconds(100));
        assertThat(avance.responder(TELEFONO, t.plusSeconds(120))).containsExactly(new AvanceDeLecciones.Respondida(a, 2));
    }
}
