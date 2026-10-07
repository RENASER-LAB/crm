package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FaltanDatosException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneracionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorNoDisponibleException;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Generar el flyer con IA: cuatro versiones a la vez, cada una con su ángulo y su diseño (specs/003, T027, T056 y
 * T069), con el redactor simulado.
 */
class GeneracionFlyerIT extends PruebaDeIntegracion {

    @MockitoBean
    private RedactorFlyer redactor;

    @Autowired
    private GeneracionFlyer generacion;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    @Autowired
    private UsoIaRepository usos;

    @Autowired
    private FlyerRepository flyers;

    private Evento evento;
    private DiaEvento dia;
    private UUID campana;

    @BeforeEach
    void preparar() {
        reset(redactor);
        evento = crearEvento("gen-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDia(evento, LocalDate.now(zona).plusDays(5), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio Central' where id = ?").param(dia.getId()).update();
        campana = crearCampana(evento);
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
        jdbc.sql("insert into crm.evento_info (id, evento_id, tipo, texto, orden) values (?, ?, 'HORARIO', 'Dura cuatro horas.', 0)")
                .params(UUID.randomUUID(), evento.getId()).update();
    }

    private UUID crearCampana(Evento e) {
        UUID id = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(id, e.getId(), "c" + id.toString().substring(0, 8), cuando, cuando).update();
        return id;
    }

    private static RedactorFlyer.Borrador borrador(String titular, String pie) {
        return new RedactorFlyer.Borrador("SESIÓN PRIVADA", titular, "y lo tuyo sigue esperando",
                "Una tarde para mirar tus prioridades con calma.", null, null, List.of("Un plan para 90 días"),
                "RESERVA TU LUGAR", pie, null);
    }

    /**
     * Los titulares de cada ángulo, como haría el redactor. «El espejo» se pide dos veces, para el editorial y
     * para el retrato, y no se sabe cuál llega antes: cada llamada se lleva uno de los dos.
     */
    private static final Map<VersionFlyer.Angulo, List<String>> TITULARES = Map.of(
            VersionFlyer.Angulo.ESPEJO, List.of("Resuelves lo de todos", "Nadie te pregunta por ti"),
            VersionFlyer.Angulo.RECUPERA, List.of("Vuelve a tener tiempo"),
            VersionFlyer.Angulo.CASO, List.of("Ella también dudaba"));

    private static String titularDe(VersionFlyer.Angulo angulo) {
        return TITULARES.get(angulo).getFirst();
    }

    /** Cada ángulo responde con sus titulares, uno por llamada, salvo los que se pasen aparte. */
    private void redactorPorAngulo(Map<VersionFlyer.Angulo, RedactorFlyer.Resultado> especiales) {
        Map<VersionFlyer.Angulo, AtomicInteger> llamadas = new ConcurrentHashMap<>();
        // doAnswer y no when(): volver a stubear con when() llamaría al stub anterior con un null.
        doAnswer(inv -> {
            RedactorFlyer.Peticion p = inv.getArgument(0);
            List<String> suyos = TITULARES.get(p.angulo());
            int n = llamadas.computeIfAbsent(p.angulo(), a -> new AtomicInteger()).getAndIncrement();
            return especiales.getOrDefault(p.angulo(), escrito(suyos.get(n % suyos.size()), null));
        }).when(redactor).redactar(any());
    }

    private static RedactorFlyer.Resultado escrito(String titular, String pie) {
        return new RedactorFlyer.Resultado(true, null, borrador(titular, pie), "Retrato a cámara", false, null,
                new RedactorFlyer.Uso("deepseek-flash", 1200, 800, 300), true);
    }

    @Test
    @DisplayName("genera cuatro, cada una con su ángulo y su diseño, con el contexto de la campaña; la primera entra en uso")
    void generaCuatro() {
        redactorPorAngulo(Map.of());
        UUID peticion = UUID.randomUUID();

        GeneracionFlyer.Generacion g = generacion.generar(campana, peticion);

        assertThat(g.nueva()).isTrue();
        assertThat(g.fallidas()).isEmpty();
        assertThat(g.titularRepetido()).isFalse();
        assertThat(g.versiones()).extracting(VersionFlyer::getNumero, VersionFlyer::getAngulo, VersionFlyer::getDiseno)
                .containsExactly(
                        tuple(1, VersionFlyer.Angulo.ESPEJO, VersionFlyer.Diseno.EDITORIAL),
                        tuple(2, VersionFlyer.Angulo.RECUPERA, VersionFlyer.Diseno.DORADO),
                        tuple(3, VersionFlyer.Angulo.CASO, VersionFlyer.Diseno.CLARO),
                        tuple(4, VersionFlyer.Angulo.ESPEJO, VersionFlyer.Diseno.RETRATO));
        assertThat(g.versiones()).allSatisfy(v -> {
            assertThat(v.getOrigen()).isEqualTo(VersionFlyer.Origen.IA);
            assertThat(v.isDesdeChat()).isFalse();
            assertThat(TITULARES.get(v.getAngulo()))
                    .anySatisfy(t -> assertThat(v.getContenido()).contains("\"titular\":\"" + t + "\""));
            assertThat(usos.costoDeVersion(v.getId())).isNotNull().isPositive();
        });
        assertThat(g.versiones()).extracting(VersionFlyer::getIdPeticion).doesNotHaveDuplicates()
                .doesNotContain(peticion);
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(g.versiones().getFirst().getId());
        assertThat(usos.countByCampanaId(campana)).isEqualTo(4);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FLYER_GENERADO'")
                .query(Long.class).single()).isEqualTo(4);

        ArgumentCaptor<RedactorFlyer.Peticion> peticiones = ArgumentCaptor.forClass(RedactorFlyer.Peticion.class);
        verify(redactor, times(4)).redactar(peticiones.capture());
        assertThat(peticiones.getAllValues()).extracting(RedactorFlyer.Peticion::angulo)
                .containsExactlyInAnyOrder(VersionFlyer.Angulo.ESPEJO, VersionFlyer.Angulo.RECUPERA,
                        VersionFlyer.Angulo.CASO, VersionFlyer.Angulo.ESPEJO);
        assertThat(peticiones.getAllValues()).allSatisfy(p -> {
            assertThat(p.evento().nombre()).isEqualTo(evento.getNombre());
            assertThat(p.evento().info()).containsExactly("Dura cuatro horas.");
            assertThat(p.dias()).singleElement().satisfies(d -> assertThat(d.sede()).isEqualTo("Auditorio Central"));
            assertThat(p.marca().nombre()).isEqualTo("RENASER");
            assertThat(p.titularMaxPalabras()).isEqualTo(8);
        });
    }

    @Test
    @DisplayName("la misma petición dos veces devuelve las mismas cuatro, sin otra llamada ni otro costo")
    void idempotente() {
        redactorPorAngulo(Map.of());
        UUID peticion = UUID.randomUUID();

        GeneracionFlyer.Generacion primera = generacion.generar(campana, peticion);
        GeneracionFlyer.Generacion otra = generacion.generar(campana, peticion);

        assertThat(otra.nueva()).isFalse();
        assertThat(otra.versiones()).extracting(VersionFlyer::getId)
                .containsExactlyElementsOf(primera.versiones().stream().map(VersionFlyer::getId).toList());
        verify(redactor, times(4)).redactar(any());
        assertThat(usos.countByCampanaId(campana)).isEqualTo(4);
    }

    @Test
    @DisplayName("si falla una pieza se guardan las otras, con su motivo; reintentar la misma petición solo pide la que faltó")
    void unoFallaYSeReintenta() {
        redactorPorAngulo(Map.of(VersionFlyer.Angulo.CASO, RedactorFlyer.Resultado.noDisponible("tiempo_agotado")));
        UUID peticion = UUID.randomUUID();

        GeneracionFlyer.Generacion g = generacion.generar(campana, peticion);

        assertThat(g.nueva()).isTrue();
        assertThat(g.versiones()).extracting(VersionFlyer::getDiseno)
                .containsExactly(VersionFlyer.Diseno.EDITORIAL, VersionFlyer.Diseno.DORADO, VersionFlyer.Diseno.RETRATO);
        assertThat(g.fallidas()).containsExactly(
                new GeneracionFlyer.Fallida(VersionFlyer.Angulo.CASO, VersionFlyer.Diseno.CLARO, "tiempo_agotado"));
        // La llamada que falló también se pagó: cuenta como uso, con costo desconocido.
        assertThat(usos.countByCampanaId(campana)).isEqualTo(4);
        assertThat(usos.countByCampanaIdAndCostoIsNull(campana)).isEqualTo(1);

        redactorPorAngulo(Map.of());
        GeneracionFlyer.Generacion reintento = generacion.generar(campana, peticion);

        assertThat(reintento.nueva()).isTrue();
        assertThat(reintento.fallidas()).isEmpty();
        // En el orden de las piezas; la que faltó toma el número siguiente.
        assertThat(reintento.versiones()).extracting(VersionFlyer::getDiseno, VersionFlyer::getNumero)
                .containsExactly(tuple(VersionFlyer.Diseno.EDITORIAL, 1), tuple(VersionFlyer.Diseno.DORADO, 2),
                        tuple(VersionFlyer.Diseno.CLARO, 4), tuple(VersionFlyer.Diseno.RETRATO, 3));
        verify(redactor, times(5)).redactar(any());
    }

    @Test
    @DisplayName("si fallan las dos de «El espejo», lo que faltó se dice con su diseño (R20)")
    void fallanLasDosDelEspejo() {
        redactorPorAngulo(Map.of(VersionFlyer.Angulo.ESPEJO, RedactorFlyer.Resultado.noDisponible("tiempo_agotado")));

        GeneracionFlyer.Generacion g = generacion.generar(campana, UUID.randomUUID());

        assertThat(g.versiones()).extracting(VersionFlyer::getDiseno)
                .containsExactly(VersionFlyer.Diseno.DORADO, VersionFlyer.Diseno.CLARO);
        assertThat(g.fallidas()).containsExactly(
                new GeneracionFlyer.Fallida(VersionFlyer.Angulo.ESPEJO, VersionFlyer.Diseno.EDITORIAL, "tiempo_agotado"),
                new GeneracionFlyer.Fallida(VersionFlyer.Angulo.ESPEJO, VersionFlyer.Diseno.RETRATO, "tiempo_agotado"));
    }

    @Test
    @DisplayName("si fallan todas: 503 con el motivo, ninguna versión, y los cuatro usos registrados")
    void fallanTodas() {
        when(redactor.redactar(any())).thenReturn(RedactorFlyer.Resultado.noDisponible("tiempo_agotado"));

        RedactorNoDisponibleException e = catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> generacion.generar(campana, UUID.randomUUID()));

        assertThat(e.motivo()).isEqualTo("tiempo_agotado");
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).isEmpty();
        assertThat(usos.countByCampanaId(campana)).isEqualTo(4);
        assertThat(usos.countByCampanaIdAndCostoIsNull(campana)).isEqualTo(4);
    }

    @Test
    @DisplayName("mientras se generan las de una campaña, otra petición da 409 y no llama a la IA (U1)")
    void enCurso() throws Exception {
        CountDownLatch dentro = new CountDownLatch(1);
        CountDownLatch soltar = new CountDownLatch(1);
        when(redactor.redactar(any())).thenAnswer(inv -> {
            dentro.countDown();
            soltar.await(10, TimeUnit.SECONDS);
            RedactorFlyer.Peticion p = inv.getArgument(0);
            return escrito(titularDe(p.angulo()), null);
        });
        ExecutorService otro = Executors.newSingleThreadExecutor();
        try {
            Future<GeneracionFlyer.Generacion> primera = otro.submit(() -> generacion.generar(campana, UUID.randomUUID()));
            assertThat(dentro.await(10, TimeUnit.SECONDS)).isTrue();

            OperacionNoPermitidaException e = catchThrowableOfType(OperacionNoPermitidaException.class,
                    () -> generacion.generar(campana, UUID.randomUUID()));
            assertThat(e.getMessage()).contains("Ya se está generando");

            soltar.countDown();
            assertThat(primera.get(20, TimeUnit.SECONDS).versiones()).hasSize(4);
        } finally {
            soltar.countDown();
            otro.shutdownNow();
        }
        verify(redactor, times(4)).redactar(any());
        // Terminada la primera, se puede volver a generar.
        assertThat(generacion.generar(campana, UUID.randomUUID()).versiones()).hasSize(4);
    }

    @Test
    @DisplayName("lo que no cuadra queda como hallazgo y esa no entra en uso: entra la primera sin hallazgos, en orden")
    void conHallazgos() {
        redactorPorAngulo(Map.of(VersionFlyer.Angulo.ESPEJO,
                escrito(titularDe(VersionFlyer.Angulo.ESPEJO), "Te esperamos el lunes 1 de enero")));

        GeneracionFlyer.Generacion g = generacion.generar(campana, UUID.randomUUID());

        VersionFlyer espejo = g.versiones().get(0);
        List<HallazgoFlyer> suyos = hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(espejo.getId());
        assertThat(suyos).isNotEmpty().allSatisfy(h -> {
            assertThat(h.getSeveridad()).isEqualTo(Hallazgo.Severidad.BLOQUEANTE);
            assertThat(h.getOrigen()).isEqualTo(Hallazgo.Origen.DETERMINISTA);
            assertThat(h.getCampo()).isEqualTo("pie");
        });
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(g.versiones().get(1).getId());
    }

    @Test
    @DisplayName("solo la primera tanda entra en uso sola; las siguientes esperan a que las elijan")
    void segundaTanda() {
        redactorPorAngulo(Map.of());
        GeneracionFlyer.Generacion primera = generacion.generar(campana, UUID.randomUUID());
        GeneracionFlyer.Generacion segunda = generacion.generar(campana, UUID.randomUUID());

        assertThat(segunda.versiones()).extracting(VersionFlyer::getNumero).containsExactly(5, 6, 7, 8);
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId())
                .isEqualTo(primera.versiones().getFirst().getId());
    }

    @Test
    @DisplayName("si dos salen con el mismo titular, sin contar mayúsculas, tildes ni signos, se avisa (FR-009)")
    void titularRepetido() {
        redactorPorAngulo(Map.of(VersionFlyer.Angulo.CASO, escrito("¡RESUELVES lo de tódos!", null)));

        assertThat(generacion.generar(campana, UUID.randomUUID()).titularRepetido()).isTrue();
    }

    @Test
    @DisplayName("sin un día completo no llama a la IA y dice qué falta (FR-004)")
    void faltanDatos() {
        Evento sinDias = crearEvento("vacio-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        UUID vacia = crearCampana(sinDias);

        FaltanDatosException e = catchThrowableOfType(FaltanDatosException.class,
                () -> generacion.generar(vacia, UUID.randomUUID()));

        assertThat(e.faltan()).containsExactly(DatosDelFlyer.Falta.FECHA, DatosDelFlyer.Falta.HORA_INICIO,
                DatosDelFlyer.Falta.SEDE);
        verify(redactor, never()).redactar(any());
    }

    @Test
    @DisplayName("una campaña archivada no genera y no llama a la IA")
    void archivada() {
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        assertThat(catchThrowableOfType(OperacionNoPermitidaException.class,
                () -> generacion.generar(campana, UUID.randomUUID()))).isNotNull();
        verify(redactor, never()).redactar(any());
    }

    @Test
    @DisplayName("sin conexión con el agente no hubo llamada: 503 y ningún uso registrado")
    void sinConexion() {
        when(redactor.redactar(any())).thenReturn(RedactorFlyer.Resultado.sinLlamada("agente no disponible"));

        assertThat(catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> generacion.generar(campana, UUID.randomUUID()))).isNotNull();
        assertThat(usos.countByCampanaId(campana)).isZero();
    }

    @Test
    @DisplayName("un texto fuera de límites cuenta como fallido, pero el costo de su llamada queda registrado")
    void textoFueraDeLimites() {
        redactorPorAngulo(Map.of(VersionFlyer.Angulo.RECUPERA, escrito("x".repeat(60), null)));

        GeneracionFlyer.Generacion g = generacion.generar(campana, UUID.randomUUID());

        assertThat(g.versiones()).extracting(VersionFlyer::getDiseno)
                .containsExactly(VersionFlyer.Diseno.EDITORIAL, VersionFlyer.Diseno.CLARO, VersionFlyer.Diseno.RETRATO);
        assertThat(g.fallidas()).singleElement().satisfies(f -> {
            assertThat(f.angulo()).isEqualTo(VersionFlyer.Angulo.RECUPERA);
            assertThat(f.diseno()).isEqualTo(VersionFlyer.Diseno.DORADO);
            assertThat(f.motivo()).contains("no cumplió los límites").contains("titular");
        });
        assertThat(usos.countByCampanaId(campana)).isEqualTo(4);
        assertThat(jdbc.sql("select count(*) from crm.uso_ia where campana_id = ? and version_id is null").param(campana)
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("pasa al redactor los titulares anteriores y las «no sirve» con su motivo, sin repetir (FR-009, T038)")
    void anterioresYNoSirve() {
        java.time.Instant ahora = reloj.instant();
        versiones.save(VersionFlyer.deIa(com.renaser.crm.renaser_crm.shared.Uuid7.nuevo(reloj), campana, 1,
                VersionFlyer.Angulo.ESPEJO, contenido("Resuelves lo de todos", "y lo tuyo sigue esperando"), null, false,
                null, UUID.randomUUID(), ahora));
        VersionFlyer v2 = versiones.save(VersionFlyer.deIa(com.renaser.crm.renaser_crm.shared.Uuid7.nuevo(reloj), campana,
                2, VersionFlyer.Angulo.CASO, contenido("Cambiar sí es posible", "y empieza hoy"), null, false, null,
                UUID.randomUUID(), ahora));
        v2.valorar(VersionFlyer.Veredicto.NO_SIRVE, "Suena a anuncio", ahora);
        versiones.save(v2);
        versiones.save(VersionFlyer.aMano(com.renaser.crm.renaser_crm.shared.Uuid7.nuevo(reloj), campana, 3,
                VersionFlyer.Angulo.ESPEJO, contenido("Vuelve a decidir", "con la cabeza tranquila"), null,
                UUID.randomUUID(), ahora));
        versiones.save(VersionFlyer.aMano(com.renaser.crm.renaser_crm.shared.Uuid7.nuevo(reloj), campana, 4,
                VersionFlyer.Angulo.ESPEJO, contenido("Vuelve a decidir", "con la cabeza tranquila"), null,
                UUID.randomUUID(), ahora));
        redactorPorAngulo(Map.of());

        generacion.generar(campana, UUID.randomUUID());

        ArgumentCaptor<RedactorFlyer.Peticion> peticiones = ArgumentCaptor.forClass(RedactorFlyer.Peticion.class);
        verify(redactor, times(4)).redactar(peticiones.capture());
        assertThat(peticiones.getAllValues()).allSatisfy(p -> {
            assertThat(p.anteriores()).containsExactly(
                    new RedactorFlyer.Titular("Vuelve a decidir", "con la cabeza tranquila"),
                    new RedactorFlyer.Titular("Resuelves lo de todos", "y lo tuyo sigue esperando"));
            assertThat(p.noSirve()).containsExactly(
                    new RedactorFlyer.NoSirve("Cambiar sí es posible", "y empieza hoy", "Suena a anuncio"));
        });
    }

    private static String contenido(String titular, String acento) {
        return """
                {"antetitulo":"SESIÓN PRIVADA","titular":"%s","titularAcento":"%s",\
                "bajada":"Una tarde para ti.","puntos":["Un plan"],"accion":"RESERVA TU LUGAR"}""".formatted(titular, acento);
    }
}
