package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;


/**
 * «Confirmo» y «No podré» en la entrada de un día (specs/021), por la integración de conversación: la
 * confirmación marca solo ese día y «No podré» lo suelta cancelando sus pendientes. En un evento gratuito y en
 * uno de pago. Mismos casos en H2 y en PostgreSQL aislado de puerto 15435; jamás en el CRM existente.
 */
class ConfirmacionPorDiaIT extends BaseOperacionesPorDia {
    @ParameterizedTest(name = "AC-03 «Confirmo» marca solo ese dia y no cambia el estado (pago={0})")
    @ValueSource(booleans = {false, true})
    void confirmoMarcaSoloEseDia(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999041");
        JsonNode alta = aplicar(n);
        UUID registro = registroDe(alta);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        if (pago) {
            hacerDePago(alta);
            // Sin pago no hay entrada (R0): confirmar el día se rechaza con la razón y no marca nada.
            JsonNode rechazado = confirmarDia(alta, sujeto, sabado);
            assertThat(rechazado.path("estado").asString()).isEqualTo("RECHAZADA");
            assertThat(rechazado.path("reason").asString()).isEqualTo("pago_pendiente");
            assertThat(confirmado(registro, sabado)).isFalse();
            // Con el pago (la compra aprobada), el mismo botón sí confirma.
            pagar(registro);
        }

        JsonNode confirmadoElSabado = confirmarDia(alta, sujeto, sabado);

        assertThat(confirmadoElSabado.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(confirmado(registro, sabado)).isTrue();
        assertThat(confirmado(registro, jueves)).isFalse();
        assertThat(confirmado(registro, lunes)).isFalse();
        assertThat(asistentes.findById(registro).orElseThrow().getEstado().name()).isEqualTo("REGISTRADO");
        // Dos veces es lo mismo: la primera hora se conserva y sigue APLICADA.
        Instant primera = jdbc.sql("select confirmado_en from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?")
                .params(registro, sabado).query(java.sql.Timestamp.class).single().toInstant();
        assertThat(confirmarDia(confirmadoElSabado, sujeto, sabado).path("estado").asString()).isEqualTo("APLICADA");
        assertThat(jdbc.sql("select confirmado_en from crm.inscripcion_dia where asistente_id = ? and dia_evento_id = ?")
                .params(registro, sabado).query(java.sql.Timestamp.class).single().toInstant()).isEqualTo(primera);
    }

    @ParameterizedTest(name = "«Confirmo» un dia que no esta en la inscripcion se rechaza (pago={0})")
    @ValueSource(booleans = {false, true})
    void confirmarUnDiaQueNoEsDeLaPersonaSeRechaza(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999042");
        JsonNode alta = aplicar(n);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        JsonNode sinElLunes = elegirDias(alta, sujeto, jueves, sabado);
        if (pago) {
            hacerDePago(alta);
            pagar(registroDe(alta));
        }

        JsonNode rechazado = confirmarDia(sinElLunes, sujeto, lunes);

        assertThat(rechazado.path("estado").asString()).isEqualTo("RECHAZADA");
        assertThat(rechazado.path("reason").asString()).isEqualTo("dia_no_confirmable");
    }

    @ParameterizedTest(name = "AC-02 «No podre» en un dia lo quita y cancela sus pendientes, los demas intactos (pago={0})")
    @ValueSource(booleans = {false, true})
    void noPodreSueltaEseDiaYDejaLosDemas(boolean pago) throws Exception {
        ObjectNode n = inscribir("51999999043");
        JsonNode alta = aplicar(n);
        UUID registro = registroDe(alta);
        ObjectNode sujeto = (ObjectNode) n.path("subject_ref");
        if (pago) {
            hacerDePago(alta);
            pagar(registro);
        }
        JsonNode confirmada = aplicar(operacion("CONFIRMAR_PARTICIPACION", alta, sujetoNuevo(sujeto)));
        for (UUID dia : List.of(jueves, sabado, lunes)) {
            escritor.programar(registro, dia, EVENTO, "recordatorio_evento", -120, Instant.now().plusSeconds(3600), null);
        }
        long delJueves = pendientes(registro, jueves);
        long delLunes = pendientes(registro, lunes);
        assertThat(pendientes(registro, sabado)).isPositive();
        assertThat(ticketsVigentes(registro, sabado)).isEqualTo(1);

        // «No podré» el sábado: el bot manda ELEGIR_DIAS con el jueves y el lunes.
        JsonNode resultado = elegirDias(confirmada, sujeto, jueves, lunes);

        assertThat(resultado.path("estado").asString()).isEqualTo("APLICADA");
        assertThat(estados.diasDe(registro)).containsExactlyInAnyOrder(jueves, lunes);
        assertThat(pendientes(registro, sabado)).isZero();
        assertThat(ticketsVigentes(registro, sabado)).isZero();
        assertThat(pendientes(registro, jueves)).isEqualTo(delJueves);
        assertThat(pendientes(registro, lunes)).isEqualTo(delLunes);
        assertThat(ticketsVigentes(registro, jueves)).isEqualTo(1);
        assertThat(ticketsVigentes(registro, lunes)).isEqualTo(1);
        assertThat(asistentes.findById(registro).orElseThrow().getEstado().name()).isEqualTo("CONFIRMADO");
    }
}
