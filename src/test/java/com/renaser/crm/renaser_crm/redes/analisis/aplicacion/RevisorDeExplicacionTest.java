package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.agentes.dominio.Validador;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.PedidoDeExplicacion.PublicacionDelPedido;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Punto;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Resultado;
import com.renaser.crm.renaser_crm.shared.ports.RevisorDeSalidaDeIA;

/**
 * La revisión del CRM admite lo mismo que el agent-service (agents/analisis_contenido/guards.py): las cifras, las medianas, las
 * fechas del periodo y de las publicaciones, y los números que ya traen los textos enviados. Un número que no sale de ahí se bloquea.
 */
class RevisorDeExplicacionTest {

    private final Validador validador = new Validador();
    private final RevisorDeSalidaDeIA puerto = new RevisorDeSalidaDeIA() {
        @Override
        public List<String> numerosSobrantes(String texto, LocalDate desde, LocalDate hasta, Collection<BigDecimal> permitidos) {
            return validador.numerosSobrantes(texto, new Validador.Alcance(null, desde, hasta, null, permitidos));
        }

        @Override
        public boolean tieneDatoPersonal(String texto) {
            return Validador.tieneDatoPersonal(texto);
        }
    };
    private final RevisorDeExplicacion revisor = new RevisorDeExplicacion(puerto);

    private static PedidoDeExplicacion pedido() {
        return new PedidoDeExplicacion("@cuenta", LocalDate.of(2025, 12, 14), LocalDate.of(2026, 12, 14),
                Map.of("interes", new BigDecimal("2.0"), "alcance", new BigDecimal("150")),
                List.of(new PublicacionDelPedido("P1", "m1", "MEJOR", LocalDate.of(2026, 11, 12),
                                "Curso en 3 cuotas de S/ 149. Cupos hasta el 20 de noviembre.",
                                Map.of("interes", new BigDecimal("5.0"), "alcance", new BigDecimal("200")), null),
                        new PublicacionDelPedido("P2", "m2", "PEOR", LocalDate.of(2026, 3, 7), "Sin números en este texto",
                                Map.of("interes", new BigDecimal("0.5")), null)));
    }

    private static Resultado con(String texto) {
        return new Resultado(true, null, List.of(new Punto(texto, List.of("P1"))), List.of(new Punto("Las flojas no piden nada", List.of("P2"))),
                List.of(), List.of(), 0, "SUSCRIPCION", null, null, null, null);
    }

    @Test
    @DisplayName("admite los números que ya estaban en los textos enviados")
    void numerosDelTexto() {
        assertThat(revisor.problema(con("Repetir lo de las 3 cuotas de 149 que gustó"), pedido())).isEmpty();
        assertThat(revisor.problema(con("El cierre del 20 funcionó"), pedido())).isEmpty();
    }

    @Test
    @DisplayName("admite el día, el mes y el año de las fechas de las publicaciones y del periodo")
    void numerosDeLasFechas() {
        assertThat(revisor.problema(con("Publicado el 12 del mes 11 de 2026"), pedido())).isEmpty();
        assertThat(revisor.problema(con("La del día 7 del mes 3"), pedido())).isEmpty();
        assertThat(revisor.problema(con("Del 14 de 12 de 2025"), pedido())).isEmpty();
    }

    @Test
    @DisplayName("admite las cifras y las medianas, y no cuenta «P1» como número")
    void cifrasYMedianas() {
        assertThat(revisor.problema(con("Como en P1, el interés de 5 duplica lo normal de 2 y alcanzó a 200 personas, sobre 150"), pedido())).isEmpty();
    }

    @Test
    @DisplayName("sigue bloqueando un número que no sale de ningún dato enviado")
    void numeroInventado() {
        assertThat(revisor.problema(con("Subió un 87 %"), pedido())).hasValueSatisfying(m -> assertThat(m).contains("números que el CRM no calculó"));
        assertThat(revisor.problema(con("Con 4 cuotas"), pedido())).isPresent();
        assertThat(revisor.problema(con("El día 29 del mes 8"), pedido())).isPresent();
    }
}
