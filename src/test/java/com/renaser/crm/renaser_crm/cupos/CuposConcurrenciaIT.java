package com.renaser.crm.renaser_crm.cupos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.integracion.PostgresDisponible;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;

/**
 * Hilos de verdad contra PostgreSQL (specs/023): 20 personas piden a la vez una campaña de 18 cupos y la base, con el
 * bloqueo de la fila de la campaña, deja pasar exactamente 18. Solo corre con {@code TEST_CRM_JDBC_URL} (la base de
 * ensayo aislada); en H2 no tendría sentido porque el bloqueo de filas de H2 no es el de PostgreSQL.
 */
@PostgresDisponible
@EnabledIfEnvironmentVariable(named = "TEST_CRM_JDBC_URL", matches = ".+")
class CuposConcurrenciaIT extends PruebaDeIntegracion {

    private static final int PERSONAS = 20;
    private static final int CUPOS = 18;

    @Autowired private SolicitarCobro solicitar;
    @Autowired private Cupos cupos;
    @Autowired private CampanaRepository campanas;
    @Autowired private AsistenteRepository asistentes;
    @Autowired private CambiarCuentaActiva cuentas;

    private Evento evento;

    @BeforeEach
    void preparar() {
        evento = crearEvento("taller-concurrente", 15, 6);
        crearDiaFuturo(evento);
        cuentas.activar("simulador", "Cuenta simulada", "renaser.pagos.secreto-simulador-prueba", "BCP 191-xxx", "prueba");
    }

    @Test
    void veintePersonasPagandoAlaVezUnaCampanaDe18CuposReservanExactamente18() throws Exception {
        Campana c = campana(true);
        List<UUID> personas = inscritos(PERSONAS, true);

        List<SolicitarCobro.Estado> resultados = enParalelo(personas,
                persona -> solicitar.para(persona, c.getId(), null).estado());

        assertThat(resultados.stream().filter(e -> e == SolicitarCobro.Estado.LISTA)).hasSize(CUPOS);
        assertThat(resultados.stream().filter(e -> e == SolicitarCobro.Estado.SIN_CUPO)).hasSize(PERSONAS - CUPOS);
        assertThat(contar("select count(*) from crm.cupo where campana_id = ? and estado = 'RESERVADO'", c)).isEqualTo(CUPOS);
        assertThat(contar("select count(*) from crm.orden_pago where campana_id = ? and estado = 'PENDIENTE'", c))
                .isEqualTo(CUPOS);
        assertThat(contar("select count(*) from crm.lista_espera where campana_id = ? and estado = 'ESPERANDO'", c))
                .isEqualTo(PERSONAS - CUPOS);
        Cupos.Resumen r = cupos.resumen(c.getId(), java.time.Instant.now());
        assertThat(r.reservados()).isEqualTo(CUPOS);
        assertThat(r.libres()).isZero();
        assertThat(r.enEspera()).isEqualTo(PERSONAS - CUPOS);
    }

    @Test
    void veintePersonasInscribiendoseAlaVezEnUnEventoGratuitoOcupanExactamente18() throws Exception {
        Campana c = campana(false);
        List<UUID> personas = inscritos(PERSONAS, false);

        List<Cupos.Estado> resultados = enParalelo(personas,
                persona -> cupos.ocupar(c.getId(), persona, java.time.Instant.now()).estado());

        assertThat(resultados.stream().filter(e -> e == Cupos.Estado.OCUPADO)).hasSize(CUPOS);
        assertThat(resultados.stream().filter(e -> e == Cupos.Estado.SIN_CUPO)).hasSize(PERSONAS - CUPOS);
        assertThat(contar("select count(*) from crm.cupo where campana_id = ? and estado = 'OCUPADO'", c)).isEqualTo(CUPOS);
    }

    @Test
    void lasMismasPersonasPidiendoDosVecesNoOcupanDosCupos() throws Exception {
        Campana c = campana(true);
        List<UUID> personas = inscritos(CUPOS, true);

        enParalelo(personas, persona -> solicitar.para(persona, c.getId(), null).estado());
        List<SolicitarCobro.Estado> otraVez = enParalelo(personas,
                persona -> solicitar.para(persona, c.getId(), null).estado());

        assertThat(otraVez).containsOnly(SolicitarCobro.Estado.LISTA);
        assertThat(contar("select count(*) from crm.cupo where campana_id = ?", c)).isEqualTo(CUPOS);
        assertThat(contar("select count(*) from crm.orden_pago where campana_id = ?", c)).isEqualTo(CUPOS);
    }

    // ------------------------------------------------------------------ ayudas

    private <T> List<T> enParalelo(List<UUID> personas, java.util.function.Function<UUID, T> accion) throws Exception {
        ExecutorService hilos = Executors.newFixedThreadPool(personas.size());
        CountDownLatch salida = new CountDownLatch(1);
        try {
            List<Future<T>> futuros = new ArrayList<>();
            for (UUID persona : personas) {
                Callable<T> tarea = () -> {
                    salida.await();
                    return accion.apply(persona);
                };
                futuros.add(hilos.submit(tarea));
            }
            salida.countDown();
            List<T> resultados = new ArrayList<>();
            for (Future<T> f : futuros) {
                resultados.add(f.get());
            }
            return resultados;
        } finally {
            hilos.shutdownNow();
        }
    }

    private Campana campana(boolean dePago) {
        Campana c = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, "Campaña " + UUID.randomUUID(),
                "c" + UUID.randomUUID().toString().substring(0, 6), null, "prueba", reloj.instant()));
        if (dePago) {
            jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM', cupos = ? where id = ?")
                    .params(new BigDecimal("30.00"), CUPOS, c.getId()).update();
        } else {
            jdbc.sql("update crm.campana set cupos = ? where id = ?").params(CUPOS, c.getId()).update();
        }
        return c;
    }

    private List<UUID> inscritos(int cantidad, boolean dePago) throws Exception {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < cantidad; i++) {
            String telefono = "+5199950%04d".formatted(i);
            mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                            {"eventoSlug":"taller-concurrente","nombre":"Persona %d","telefono":"%s","requierePago":%s,
                             "consentimiento":{"aceptado":true,"textoVersion":"v1",
                               "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                            .formatted(i, telefono, dePago)))
                    .andExpect(status().isCreated());
            ids.add(asistentes.findByTelefonoNormalizado(telefono).getFirst().getId());
        }
        return ids;
    }

    private long contar(String sql, Campana c) {
        return jdbc.sql(sql).param(c.getId()).query(Long.class).single();
    }
}
