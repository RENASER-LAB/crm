package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** El vault es la fuente de verdad de los offsets: se lee tal cual está la nota. */
class VaultEventConfigSourceTest extends PruebaDeIntegracion {

    @Autowired
    private EventConfigSource configuracion;

    @Test
    void leeElFrontmatterDeLaNotaDemo() {
        EventConfig config = configuracion.load("demo");

        assertThat(config.slug()).isEqualTo("demo");
        assertThat(config.nombre()).isEqualTo("Evento Demo");
        assertThat(config.sede()).isEqualTo("Sala de reuniones");
        assertThat(config.cierreRegistroMin()).isEqualTo(1);
        assertThat(config.recordatoriosMin()).containsExactly(4, 3);
        assertThat(config.qrMin()).isEqualTo(2);
        assertThat(config.encuestaPostMin()).isEqualTo(1);
        assertThat(config.topeMensajesDia()).isEqualTo(6);
        assertThat(config.plantillas().confirmacion()).isEqualTo("confirmacion_registro");
        assertThat(config.plantillas().qr()).isEqualTo("entrada_evento");
        assertThat(config.dias()).hasSize(1);
        assertThat(config.dias().getFirst().fecha()).isEqualTo(LocalDate.of(2026, 9, 16));
        assertThat(config.dias().getFirst().inicio()).isEqualTo(LocalTime.of(10, 0));
        assertThat(config.dias().getFirst().fin()).isEqualTo(LocalTime.of(12, 0));
    }

    @Test
    void seCacheaPeroDevuelveLoMismo() {
        assertThat(configuracion.load("demo")).isEqualTo(configuracion.load("demo"));
    }

    @Test
    void fallaClaroSiNoExisteLaNota() {
        assertThatThrownBy(() -> configuracion.load("no-existe"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No existe la nota");
    }
}
