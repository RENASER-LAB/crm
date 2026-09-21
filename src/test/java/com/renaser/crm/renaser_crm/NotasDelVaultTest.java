package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Todas las notas de {@code vault/eventos/} tienen que poder leerse.
 *
 * <p>Existe por lo que pasa cuando una no se lee: {@code AgendaService.cargarConfig} traduce la
 * excepción a «no hay configuración», registra {@code schedule.sin_config_evento} y <b>no programa
 * nada para esa persona</b>. Ni el envío falla ni nadie se entera: el seguimiento simplemente no
 * ocurre. Un despliegue con una nota mal formada apaga el canal en silencio.
 *
 * <p>El vault viaja dentro de la imagen ({@code COPY vault/ ./vault/}), así que aquí se lee el
 * mismo directorio que acabará en producción.
 */
class NotasDelVaultTest extends PruebaDeIntegracion {

    @Autowired
    private EventConfigSource configuracion;

    static Stream<String> slugs() throws IOException {
        try (Stream<Path> notas = Files.list(Path.of("vault", "eventos"))) {
            return notas.map(Path::getFileName)
                    .map(Path::toString)
                    .filter(n -> n.endsWith(".md"))
                    .map(n -> n.substring(0, n.length() - 3))
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("slugs")
    @DisplayName("la nota se lee y declara lo que la agenda necesita")
    void laNotaSeLee(String slug) {
        assertThatCode(() -> configuracion.load(slug)).doesNotThrowAnyException();

        EventConfig config = configuracion.load(slug);
        assertThat(config.slug()).as("el slug del frontmatter es el del archivo").isEqualTo(slug);
        assertThat(config.dias()).as("sin días no hay nada que programar").isNotEmpty();
        assertThat(config.topeMensajesDia()).as("un tope de 0 lo suprimiría todo").isPositive();

        // La secuencia completa son seis mensajes y tres caen el día del evento. Con el tope
        // por debajo de eso, el seguimiento se corta solo cuando más importa: ya costó ocho
        // envíos en producción, todos con motivo TOPE_DIARIO.
        assertThat(config.topeMensajesDia())
                .as("tope suficiente para la secuencia del día del evento")
                .isGreaterThanOrEqualTo(6);

        PlantillasEvento p = config.plantillas();
        assertThat(List.of(p.confirmacion(), p.recordatorio(), p.ubicacion(), p.qr()))
                .as("las cuatro plantillas del camino feliz están declaradas")
                .doesNotContainNull();
        // `qr_acceso` se renombró a `entrada_evento`; el nombre viejo no existe en Meta y el
        // gate lo rechazaría como DESCONOCIDA.
        assertThat(p.qr()).isNotEqualTo("qr_acceso");
    }
}
