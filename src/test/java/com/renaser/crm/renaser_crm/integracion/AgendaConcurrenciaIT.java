package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.scheduling.application.EnvioTransaccion;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;

/**
 * Lo que garantiza que dos instancias del backend no manden el mismo recordatorio dos veces.
 *
 * <p>{@code FOR UPDATE SKIP LOCKED} es comportamiento de PostgreSQL: con un mock esta prueba
 * no probaría nada.
 */
class AgendaConcurrenciaIT extends BaseIntegracion {

    @Autowired
    private EnvioTransaccion transaccion;

    @Autowired
    private EnvioProgramadoRepository agenda;

    /**
     * La base de pruebas persiste entre ejecuciones. Una prueba de concurrencia necesita saber
     * exactamente que filas hay: si arrastra pendientes de ayer, el reclamo se llena con ellas y
     * la asercion deja de medir lo que dice medir.
     */
    @org.junit.jupiter.api.BeforeEach
    void vaciarAgenda() {
        agenda.deleteAll();
    }

    @Test
    @DisplayName("dos workers en paralelo nunca reclaman la misma fila")
    void dosWorkersNoReclamanLaMismaFila() throws Exception {
        int filas = 40;
        int lote = filas / 2;
        List<UUID> creadas = sembrar(filas);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Medio lote cada uno: si uno pidiera las 40 se las llevaria todas y la prueba
            // dejaria de comparar nada.
            Callable<List<UUID>> workerA = () -> transaccion.reclamarVencidos(lote, "worker-A");
            Callable<List<UUID>> workerB = () -> transaccion.reclamarVencidos(lote, "worker-B");

            List<Future<List<UUID>>> resultados = pool.invokeAll(List.of(workerA, workerB));
            List<UUID> reclamadasA = resultados.get(0).get();
            List<UUID> reclamadasB = resultados.get(1).get();

            assertThat(reclamadasA).hasSize(lote);
            assertThat(reclamadasB).hasSize(lote);
            assertThat(reclamadasA).doesNotContainAnyElementsOf(reclamadasB);

            List<UUID> todas = new java.util.ArrayList<>(reclamadasA);
            todas.addAll(reclamadasB);
            assertThat(todas).containsAll(creadas);
            assertThat(todas).doesNotHaveDuplicates();
        } finally {
            pool.shutdownNow();
        }

        assertThat(agenda.findAllById(creadas))
                .allMatch(fila -> fila.getEstado() == EstadoEnvio.PROCESANDO);
    }

    @Test
    @DisplayName("una fila que no ha vencido no se reclama")
    void loNoVencidoNoSeReclama() {
        UUID futura = guardar(Instant.now().plus(Duration.ofHours(2)), "recordatorio_evento", -120);

        assertThat(transaccion.reclamarVencidos(50, "worker")).doesNotContain(futura);
    }

    @Test
    @DisplayName("el reaper devuelve a PENDIENTE lo que dejo colgado un worker muerto")
    void elReaperLiberaLoAbandonado() {
        UUID id = guardar(Instant.now().minus(Duration.ofMinutes(1)), "recordatorio_evento", -60);
        transaccion.reclamarVencidos(50, "worker-que-muere");

        assertThat(agenda.findById(id).orElseThrow().getEstado()).isEqualTo(EstadoEnvio.PROCESANDO);

        transaccion.liberarAbandonados(Instant.now().plus(Duration.ofMinutes(1)));

        assertThat(agenda.findById(id).orElseThrow().getEstado()).isEqualTo(EstadoEnvio.PENDIENTE);
    }

    private List<UUID> sembrar(int cantidad) {
        return java.util.stream.IntStream.range(0, cantidad)
                .mapToObj(i -> guardar(Instant.now().minus(Duration.ofMinutes(1)),
                        "recordatorio_evento", -(i + 1)))
                .toList();
    }

    private UUID guardar(Instant sendAt, String plantilla, int offsetMin) {
        EnvioProgramadoEntity fila = new EnvioProgramadoEntity(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), plantilla, offsetMin, sendAt, false);
        return agenda.saveAndFlush(fila).getId();
    }
}
