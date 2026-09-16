package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;

/**
 * La traducción del estado de Meta y el conteo de variables.
 *
 * <p>Lo que se protege aquí es una sola regla: <b>sólo {@code APPROVED} puede acabar en
 * {@code APROBADA}</b>. Cualquier relajación de esto deja salir mensajes con plantillas que Meta
 * no autorizó, y eso es lo que hace que un número pierda calidad y acabe bloqueado.
 */
class SincronizadorPlantillasTest {

    @Test
    @DisplayName("APPROVED es el unico estado que aprueba")
    void soloApprovedAprueba() {
        assertThat(SincronizadorPlantillas.traducir("APPROVED")).isEqualTo(EstadoPlantilla.APROBADA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "IN_APPEAL", "PENDING_DELETION"})
    @DisplayName("lo que Meta aun esta revisando queda PENDIENTE")
    void enRevisionQuedaPendiente(String estadoMeta) {
        assertThat(SincronizadorPlantillas.traducir(estadoMeta)).isEqualTo(EstadoPlantilla.PENDIENTE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REJECTED", "DISABLED", "PAUSED", "DELETED", "LIMIT_EXCEEDED"})
    @DisplayName("un negativo explicito de Meta es RECHAZADA, tambien si llega despues de aprobar")
    void negativoEsRechazada(String estadoMeta) {
        assertThat(SincronizadorPlantillas.traducir(estadoMeta)).isEqualTo(EstadoPlantilla.RECHAZADA);
    }

    @Test
    @DisplayName("un estado que Meta invente manana no se cuela como aprobado")
    void estadoDesconocidoNoAprueba() {
        assertThat(SincronizadorPlantillas.traducir("ALGO_NUEVO_DE_META"))
                .isEqualTo(EstadoPlantilla.DESCONOCIDA);
        assertThat(SincronizadorPlantillas.traducir(null)).isEqualTo(EstadoPlantilla.DESCONOCIDA);
        assertThat(SincronizadorPlantillas.traducir("")).isEqualTo(EstadoPlantilla.DESCONOCIDA);
    }

    @Test
    @DisplayName("el estado llega en minusculas y se traduce igual")
    void noDependeDeMayusculas() {
        assertThat(SincronizadorPlantillas.traducir("approved")).isEqualTo(EstadoPlantilla.APROBADA);
    }

    // ------------------------------------------------------------------ variables

    @Test
    @DisplayName("cuenta el mayor {{n}} del cuerpo, no cuantas veces aparece")
    void cuentaElMayorIndice() {
        List<MetaPlantillasRespuesta.Componente> componentes = List.of(
                new MetaPlantillasRespuesta.Componente("BODY",
                        "Hola {{1}}, te esperamos en {{2}} el {{3}}. Nos vemos, {{1}}."));

        assertThat(SincronizadorPlantillas.contarVariables(componentes)).isEqualTo(3);
    }

    @Test
    @DisplayName("solo mira el BODY: la cabecera y los botones no aportan variables al texto")
    void soloElCuerpo() {
        List<MetaPlantillasRespuesta.Componente> componentes = List.of(
                new MetaPlantillasRespuesta.Componente("HEADER", "{{1}} {{2}} {{3}} {{4}}"),
                new MetaPlantillasRespuesta.Componente("BODY", "Hola {{1}}."),
                new MetaPlantillasRespuesta.Componente("FOOTER", "Responde BAJA para dejar de recibir."));

        assertThat(SincronizadorPlantillas.contarVariables(componentes)).isEqualTo(1);
    }

    @Test
    @DisplayName("una plantilla sin variables no declara cero, declara nada")
    void sinVariablesEsNulo() {
        List<MetaPlantillasRespuesta.Componente> componentes = List.of(
                new MetaPlantillasRespuesta.Componente("BODY", "Gracias por escribirnos."));

        assertThat(SincronizadorPlantillas.contarVariables(componentes)).isNull();
        assertThat(SincronizadorPlantillas.contarVariables(null)).isNull();
    }

    @Test
    @DisplayName("un componente sin texto no revienta el conteo")
    void componenteSinTextoNoRevienta() {
        List<MetaPlantillasRespuesta.Componente> componentes = java.util.Arrays.asList(
                new MetaPlantillasRespuesta.Componente("BODY", null),
                null,
                new MetaPlantillasRespuesta.Componente("BODY", "Hola {{2}}."));

        assertThat(SincronizadorPlantillas.contarVariables(componentes)).isEqualTo(2);
    }
}
