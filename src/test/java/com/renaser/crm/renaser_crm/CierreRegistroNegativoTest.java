package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.VaultEventConfigSource;
import com.renaser.crm.renaser_crm.shared.RenaserProperties;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code cierre_registro_min} negativo mantiene el registro abierto <b>durante</b> el evento.
 *
 * <p>La regla del intake es {@code ahora < inicio − cierre_registro_min}. Con el valor positivo
 * habitual eso cierra el formulario antes de empezar, que es lo que se quiere para un aforo
 * cerrado. Con un negativo la resta se vuelve suma y la ventana se extiende hacia dentro del
 * evento: es lo que permite inscribir en la puerta a quien llega sin registrarse.
 *
 * <p>Existe esta prueba porque el valor viaja por el frontmatter del vault y se parsea a mano; que
 * el signo sobreviva a ese camino no es evidente leyendo el código.
 */
class CierreRegistroNegativoTest {

    @TempDir
    Path raiz;

    @Test
    @DisplayName("el vault acepta un cierre negativo y conserva el signo")
    void elSignoSobreviveAlVault() throws Exception {
        EventConfig config = cargarCon("cierre_registro_min: -180");

        assertThat(config.cierreRegistroMin()).isEqualTo(-180);
    }

    @Test
    @DisplayName("un cierre negativo abre la ventana hacia dentro del evento")
    void laVentanaSeExtiendeHaciaDentro() throws Exception {
        // Mismo cálculo que IntakeService.diasAbiertos: inicio − cierre.
        int cierre = cargarCon("cierre_registro_min: -180").cierreRegistroMin();
        java.time.LocalTime inicio = java.time.LocalTime.of(18, 0);

        assertThat(inicio.minusMinutes(cierre)).isEqualTo(java.time.LocalTime.of(21, 0));
    }

    @Test
    @DisplayName("el positivo sigue cerrando antes, como hasta ahora")
    void elPositivoNoCambia() throws Exception {
        assertThat(cargarCon("cierre_registro_min: 60").cierreRegistroMin()).isEqualTo(60);
    }

    private EventConfig cargarCon(String lineaCierre) throws Exception {
        Path eventos = Files.createDirectories(raiz.resolve("eventos"));
        Files.writeString(eventos.resolve("prueba.md"), """
                ---
                slug: prueba
                nombre: Evento de prueba
                sede: Arequipa
                lat: -16.409
                lng: -71.537
                dias:
                  - { fecha: 2026-09-16, inicio: "18:00", fin: "21:00" }
                %s
                recordatorios_min: [120]
                qr_min: 30
                encuesta_post_min: 60
                tope_mensajes_dia: 4
                plantillas:
                  confirmacion: confirmacion_registro
                  recordatorio: recordatorio_evento
                  ubicacion: ubicacion_evento
                  qr: qr_acceso
                  encuesta: encuesta_post_evento
                ---
                Nota de prueba.
                """.formatted(lineaCierre));

        RenaserProperties propiedades = new RenaserProperties("America/Lima",
                new RenaserProperties.Vault(raiz.toString()), null, null);
        return new VaultEventConfigSource(propiedades).load("prueba");
    }
}
