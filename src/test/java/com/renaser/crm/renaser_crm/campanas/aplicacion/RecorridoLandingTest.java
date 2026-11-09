package com.renaser.crm.renaser_crm.campanas.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.ToLongFunction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding.Aporte;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding.EtapaContada;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding.MetaVariante;
import com.renaser.crm.renaser_crm.campanas.medicion.LecturasMeta;

/**
 * Las etapas del «Recorrido en la landing»: lo que contó el CRM más las configuradas sin visitas (specs/025, QA F-01) y
 * el total de la campaña (QA F-04, F-05 y F-06).
 */
class RecorridoLandingTest {

    private static EtapaContada etapa(String evento, String nombre, int orden, long personas) {
        return new EtapaContada(evento, nombre, orden, "entro", personas);
    }

    @Test
    @DisplayName("una etapa configurada que el CRM no contó aparece con 0, en su orden")
    void configuradaSinVisitasEnSuOrden() {
        List<EtapaContada> delCrm = List.of(etapa("Etapa_X_Entro", "Entró", 1, 4), etapa("Etapa_X_Se_Registro", "Se registró", 3, 1));
        List<EtapaContada> configuradas = List.of(etapa("Etapa_X_Entro", "Entró", 1, 0),
                etapa("Etapa_X_Vio_Precios", "Vio precios", 2, 0), etapa("Etapa_X_Se_Registro", "Se registró", 3, 0),
                etapa("Etapa_X_Toco_Pagar", "Tocó pagar", 4, 0));

        List<EtapaContada> todas = RecorridoLanding.conConfiguradas(delCrm, configuradas);

        assertThat(todas).extracting(EtapaContada::evento).containsExactly("Etapa_X_Entro", "Etapa_X_Vio_Precios",
                "Etapa_X_Se_Registro", "Etapa_X_Toco_Pagar");
        assertThat(todas).extracting(EtapaContada::personas).containsExactly(4L, 0L, 1L, 0L);
        // Lo que contó el CRM no se pisa con la configurada del mismo nombre en Meta.
        assertThat(todas.getFirst()).isSameAs(delCrm.getFirst());
        assertThat(todas).extracting(EtapaContada::meta).containsOnlyNulls();
    }

    @Test
    @DisplayName("sin visitas, se ven todas las configuradas con 0; sin configuradas, queda lo del CRM tal cual")
    void sinVisitasOSinConfiguradas() {
        List<EtapaContada> configuradas = List.of(etapa("Etapa_X_Entro", "Entró", 1, 0), etapa("Etapa_X_Bajo", "Bajó", 2, 0));
        assertThat(RecorridoLanding.conConfiguradas(List.of(), configuradas)).extracting(EtapaContada::evento)
                .containsExactly("Etapa_X_Entro", "Etapa_X_Bajo");

        List<EtapaContada> delCrm = List.of(etapa("Etapa_X_Entro", "Entró", 1, 4));
        assertThat(RecorridoLanding.conConfiguradas(delCrm, List.of())).isSameAs(delCrm);
        assertThat(RecorridoLanding.conConfiguradas(delCrm, List.of(etapa("Etapa_X_Entro", "Entró", 1, 0)))).isSameAs(delCrm);
    }

    @Test
    @DisplayName("el orden configurado manda sobre el que mandó la página, sin perder lo contado")
    void ordenConfigurado() {
        List<EtapaContada> delCrm = List.of(etapa("Etapa_X_Califico", "Calificó", 1, 1), etapa("Etapa_X_Entro", "Entró", 1, 1));
        List<EtapaContada> configuradas = List.of(etapa("Etapa_X_Entro", "Entró", 1, 0),
                etapa("Etapa_X_Vio_Precios", "Vio precios", 2, 0), etapa("Etapa_X_Califico", "Calificó", 3, 0));

        List<EtapaContada> todas = RecorridoLanding.conConfiguradas(delCrm, configuradas);

        assertThat(todas).extracting(EtapaContada::evento).containsExactly("Etapa_X_Entro", "Etapa_X_Vio_Precios",
                "Etapa_X_Califico");
        assertThat(todas).extracting(EtapaContada::orden).containsExactly(1, 2, 3);
        assertThat(todas).extracting(EtapaContada::personas).containsExactly(1L, 0L, 1L);
    }

    @Test
    @DisplayName("una etapa renombrada: la vieja sigue con sus datos y la nueva aparece con 0 a su lado")
    void renombradaYDeVariasLandings() {
        // Lo del CRM viene ordenado por orden y nombre en Meta; las configuradas de varias landings pueden repetirse.
        List<EtapaContada> delCrm = List.of(etapa("Etapa_X_Entro", "Entró", 1, 9), etapa("Etapa_Y_Entro", "Entró", 1, 3),
                etapa("Etapa_X_Bajo", "Bajó", 2, 5));
        List<EtapaContada> configuradas = List.of(etapa("Etapa_X_Entro_A_La_Landing", "Entró a la landing", 1, 0),
                etapa("Etapa_X_Bajo", "Bajó", 2, 0), etapa("Etapa_Y_Entro", "Entró", 1, 0),
                etapa("Etapa_Y_Vio", "Vio", 2, 0), etapa("Etapa_Y_Vio", "Vio", 2, 0));

        assertThat(RecorridoLanding.conConfiguradas(delCrm, configuradas)).extracting(EtapaContada::evento)
                .containsExactly("Etapa_X_Entro", "Etapa_Y_Entro", "Etapa_X_Entro_A_La_Landing", "Etapa_X_Bajo",
                        "Etapa_Y_Vio");
    }

    // ------------------------------------------------------------------ el total de la campaña (QA F-04)

    private static final BiFunction<String, Collection<String>, Map<String, Long>> SIN_META = (p, e) -> Map.of();
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();

    /** Una fila con una sola etapa con visitas no pregunta por las distintas: ya lo son. */
    private static final ToLongFunction<Map<UUID, Set<String>>> SIN_PREGUNTAR = etapas -> {
        throw new AssertionError("No hacía falta contar visitas distintas: " + etapas);
    };

    /**
     * Las visitas distintas de esas etapas, a partir de las visitas de cada landing y etapa (nombre en Meta), como
     * {@code count(distinct visita)} en la base.
     */
    private static ToLongFunction<Map<UUID, Set<String>>> visitas(Map<UUID, Map<String, Set<String>>> deCadaLanding) {
        return etapas -> {
            Set<String> distintas = new HashSet<>();
            etapas.forEach((landing, eventos) -> eventos.forEach(evento ->
                    distintas.addAll(deCadaLanding.getOrDefault(landing, Map.of()).getOrDefault(evento, Set.of()))));
            return distintas.size();
        };
    }

    @Test
    @DisplayName("una landing sin visitas ni datos de Meta no suma filas con 0 al total")
    void landingVaciaNoSumaFilas() {
        Aporte medida = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 4),
                etapa("Etapa_A_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 2)), null);
        Aporte vacia = new Aporte(B, false, List.of(etapa("Etapa_B_Entro", "Entró", 1, 0),
                etapa("Etapa_B_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 0)), null);

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(medida, vacia), SIN_META, SIN_PREGUNTAR);

        assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Bajó a la mitad");
        assertThat(total).extracting(EtapaContada::personas).containsExactly(4L, 2L);
        assertThat(total).extracting(EtapaContada::eventos).containsOnlyNulls();
        assertThat(total).extracting(EtapaContada::sinVisitas).containsOnlyNulls();
        // Sin nada en ninguna landing, el total queda vacío.
        assertThat(RecorridoLanding.totalDeLaCampana(List.of(vacia), SIN_META, SIN_PREGUNTAR)).isEmpty();
    }

    @Test
    @DisplayName("el mismo nombre en dos landings es una fila: junta el CRM y suma Meta, en el orden de cada landing")
    void mismoNombreUnaFila() {
        Aporte a = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 4),
                etapa("Etapa_A_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 2)), "111");
        Aporte b = new Aporte(B, true, List.of(etapa("Etapa_B_Entro", "entro", 1, 3),
                etapa("Etapa_B_Vio_Precios", "Vio precios", 2, 1), etapa("Etapa_B_Bajo_A_La_Mitad", "Bajó a la mitad", 3, 1)),
                "222");
        Map<String, Map<String, Long>> meta = Map.of("111", Map.of("Etapa_A_Entro", 3L),
                "222", Map.of("Etapa_B_Entro", 2L, "Etapa_B_Vio_Precios", 1L));
        var visitas = visitas(Map.of(
                A, Map.of("Etapa_A_Entro", Set.of("a1", "a2", "a3", "a4"), "Etapa_A_Bajo_A_La_Mitad", Set.of("a1", "a2")),
                B, Map.of("Etapa_B_Entro", Set.of("b1", "b2", "b3"), "Etapa_B_Vio_Precios", Set.of("b1"),
                        "Etapa_B_Bajo_A_La_Mitad", Set.of("b1"))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(a, b), (p, e) -> meta.get(p), visitas);

        // QA F-05: «Vio precios» va antes de «Bajó a la mitad», como en la única landing que tiene las dos.
        assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Vio precios", "Bajó a la mitad");
        assertThat(total).extracting(EtapaContada::orden).containsExactly(1, 2, 3);
        assertThat(total).extracting(EtapaContada::personas).containsExactly(7L, 1L, 3L);
        assertThat(total).extracting(EtapaContada::meta).containsExactly(5L, 1L, null);
        assertThat(total.getFirst().evento()).isEqualTo("Etapa_A_Entro");
        assertThat(total.getFirst().eventos()).containsExactly("Etapa_A_Entro", "Etapa_B_Entro");
        assertThat(total.get(1).eventos()).isNull();
        // «Vio precios» es solo de la segunda: ni ella ni la siguiente se comparan con la anterior.
        assertThat(total).extracting(EtapaContada::sinCaida).containsExactly(null, true, true);
        // Las dos se comparan con Meta: la base de «Meta recibió» es todo lo del CRM.
        assertThat(total).extracting(EtapaContada::personasComparables).containsExactly(7L, 1L, 3L);
    }

    @Test
    @DisplayName("dos etapas distintas de la misma landing con el mismo nombre visible no se juntan")
    void mismaLandingNoSeJunta() {
        Aporte a = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "x", 1, 2), etapa("Etapa_A_Califico", "x", 1, 1)), null);
        Aporte b = new Aporte(B, true, List.of(etapa("Etapa_B_Entro", "x", 1, 5)), null);
        var visitas = visitas(Map.of(A, Map.of("Etapa_A_Entro", Set.of("a1", "a2"), "Etapa_A_Califico", Set.of("a1")),
                B, Map.of("Etapa_B_Entro", Set.of("b1", "b2", "b3", "b4", "b5"))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(a, b), SIN_META, visitas);

        assertThat(total).extracting(EtapaContada::evento).containsExactly("Etapa_A_Entro", "Etapa_A_Califico");
        assertThat(total).extracting(EtapaContada::personas).containsExactly(7L, 1L);
    }

    @Test
    @DisplayName("dos landings con el mismo Pixel y los mismos nombres en Meta no cuentan dos veces lo de Meta")
    void mismoPixelNoSumaDosVeces() {
        AtomicInteger lecturas = new AtomicInteger();
        Aporte a = new Aporte(A, true, List.of(etapa("Etapa_X_Entro", "Entró", 1, 2)), "111");
        Aporte b = new Aporte(B, true, List.of(etapa("Etapa_X_Entro", "Entró", 1, 1)), "111");
        var visitas = visitas(Map.of(A, Map.of("Etapa_X_Entro", Set.of("a1", "a2")), B, Map.of("Etapa_X_Entro", Set.of("b1"))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(a, b), (p, e) -> {
            lecturas.incrementAndGet();
            return Map.of("Etapa_X_Entro", 3L);
        }, visitas);

        assertThat(total).hasSize(1);
        assertThat(total.getFirst().personas()).isEqualTo(3);
        assertThat(total.getFirst().meta()).isEqualTo(3);
        assertThat(total.getFirst().eventos()).isNull();
        assertThat(lecturas.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("una landing sin visitas en el CRM pero con datos de Meta suma sus etapas y lo dice (QA F-03)")
    void soloMeta() {
        Aporte medida = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 4)), null);
        Aporte soloMeta = new Aporte(B, false, List.of(etapa("Etapa_B_Entro", "Entró", 1, 0),
                etapa("Etapa_B_Vio_Precios", "Vio precios", 2, 0)), "222");
        Map<String, Long> meta = Map.of("Etapa_B_Entro", 3L, "Etapa_B_Vio_Precios", 2L);

        // Una sola landing con visitas en la fila: no hace falta contar visitas distintas.
        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(medida, soloMeta), (p, e) -> meta,
                SIN_PREGUNTAR);

        assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Vio precios");
        assertThat(total).extracting(EtapaContada::personas).containsExactly(4L, 0L);
        assertThat(total).extracting(EtapaContada::meta).containsExactly(3L, 2L);
        // «Entró» tiene una landing con visitas; «Vio precios», solo la que midió Meta: su 0 no es una caída.
        assertThat(total).extracting(EtapaContada::sinVisitas).containsExactly(null, true);
        assertThat(RecorridoLanding.totalDeLaCampana(List.of(soloMeta), (p, e) -> meta, SIN_PREGUNTAR))
                .extracting(EtapaContada::sinVisitas).containsExactly(true, true);
    }

    @Test
    @DisplayName("la misma visita en dos landings de la fila cuenta una vez en el total, no una por landing")
    void mismaVisitaEnDosLandings() {
        // «v1» entró a las dos landings: con el mismo nombre en Meta (Etapa_X_Entro) y con otro que se ve igual.
        UUID c = UUID.randomUUID();
        Aporte a = new Aporte(A, true, List.of(etapa("Etapa_X_Entro", "Entró", 1, 3), etapa("Etapa_X_Bajo", "Bajó", 2, 2)),
                "111");
        Aporte b = new Aporte(B, true, List.of(etapa("Etapa_X_Entro", "Entró", 1, 1), etapa("Etapa_X_Bajo", "Bajó", 2, 1)),
                "111");
        Aporte otra = new Aporte(c, true, List.of(etapa("Etapa_C_Entro", "entró", 1, 2), etapa("Etapa_C_Bajo", "Bajó", 2, 0)),
                null);
        var visitas = visitas(Map.of(
                A, Map.of("Etapa_X_Entro", Set.of("v1", "v2", "v3"), "Etapa_X_Bajo", Set.of("v1", "v3")),
                B, Map.of("Etapa_X_Entro", Set.of("v1"), "Etapa_X_Bajo", Set.of("v1")),
                c, Map.of("Etapa_C_Entro", Set.of("v1", "v4"))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(a, b, otra),
                (p, e) -> Map.of("Etapa_X_Entro", 5L, "Etapa_X_Bajo", 2L), visitas);

        assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Bajó");
        // Entró: v1, v2, v3 y v4 (no 3 + 1 + 2); Bajó: v1 y v3 (no 2 + 1).
        assertThat(total).extracting(EtapaContada::personas).containsExactly(4L, 2L);
        // Meta, una sola vez por Pixel y nombre en Meta.
        assertThat(total).extracting(EtapaContada::meta).containsExactly(5L, 2L);
        assertThat(total.getFirst().eventos()).containsExactly("Etapa_X_Entro", "Etapa_C_Entro");
        assertThat(total).extracting(EtapaContada::sinVisitas).containsOnlyNulls();
        // La base de «Meta recibió» son solo las dos landings con Pixel: v1, v2 y v3 entraron; v1 y v3 bajaron.
        assertThat(total).extracting(EtapaContada::personasComparables).containsExactly(3L, 2L);
    }

    // ------------------------------------------------------------------ matriz del total (QA F-05 y F-06)

    private static final UUID C = UUID.randomUUID();

    /** {@code n} visitas distintas: «a0», «a1»… */
    private static Set<String> ids(String prefijo, int n) {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < n; i++) {
            ids.add(prefijo + i);
        }
        return ids;
    }

    @Test
    @DisplayName("matriz F-05: con etapas distintas en dos landings, el total sigue el orden de cada una y no inventa caídas")
    void matrizEtapasDistintas() {
        Aporte uno = new Aporte(A, true, List.of(etapa("Etapa_C_Entro", "Entró", 1, 10),
                etapa("Etapa_C_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 5)), null);
        Aporte dos = new Aporte(B, true, List.of(etapa("Etapa_D_Entro", "Entró", 1, 2),
                etapa("Etapa_D_Vio_Precios", "Vio precios", 2, 2), etapa("Etapa_D_Bajo_A_La_Mitad", "Bajó a la mitad", 3, 2)), null);
        var visitas = visitas(Map.of(
                A, Map.of("Etapa_C_Entro", ids("a", 10), "Etapa_C_Bajo_A_La_Mitad", ids("a", 5)),
                B, Map.of("Etapa_D_Entro", ids("b", 2), "Etapa_D_Vio_Precios", ids("b", 2), "Etapa_D_Bajo_A_La_Mitad", ids("b", 2))));

        for (List<Aporte> aportes : List.of(List.of(uno, dos), List.of(dos, uno))) {
            List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(aportes, SIN_META, visitas);

            assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Vio precios", "Bajó a la mitad");
            assertThat(total).extracting(EtapaContada::orden).containsExactly(1, 2, 3);
            assertThat(total).extracting(EtapaContada::personas).containsExactly(12L, 2L, 7L);
            // «Vio precios» es solo de la segunda y «Bajó a la mitad» viene de ella: ninguna se compara con la anterior.
            assertThat(total).extracting(EtapaContada::sinCaida).containsExactly(null, true, true);
            assertThat(total).extracting(EtapaContada::sinVisitas).containsOnlyNulls();
            assertThat(total).extracting(EtapaContada::personasComparables).containsOnlyNulls();
        }

        // Con las mismas etapas en las dos, la caída de «Bajó a la mitad» sí se compara (12 → 7).
        Aporte dosIgual = new Aporte(B, true, List.of(etapa("Etapa_D_Entro", "Entró", 1, 2),
                etapa("Etapa_D_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 2)), null);
        List<EtapaContada> igual = RecorridoLanding.totalDeLaCampana(List.of(uno, dosIgual), SIN_META, visitas);
        assertThat(igual).extracting(EtapaContada::personas).containsExactly(12L, 7L);
        assertThat(igual).extracting(EtapaContada::sinCaida).containsOnlyNulls();
    }

    @Test
    @DisplayName("matriz F-06: «Meta recibió» se mide con las visitas de las landings que se comparan con Meta")
    void matrizSinPixelYConPixel() {
        Aporte sinPixel = new Aporte(A, true, List.of(etapa("Etapa_E_Entro", "Entró", 1, 10)), null);
        Aporte conPixel = new Aporte(B, true, List.of(etapa("Etapa_F_Entro", "Entró", 1, 2)), "111");
        var visitas = visitas(Map.of(A, Map.of("Etapa_E_Entro", ids("a", 10)), B, Map.of("Etapa_F_Entro", ids("b", 2))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(sinPixel, conPixel),
                (p, e) -> Map.of("Etapa_F_Entro", 2L), visitas);

        // En el CRM, las dos (12); en Meta, la del Pixel (2), comparada con sus 2 visitas: 100 %, no 17 %.
        assertThat(total).hasSize(1);
        assertThat(total.getFirst().personas()).isEqualTo(12);
        assertThat(total.getFirst().meta()).isEqualTo(2);
        assertThat(total.getFirst().personasComparables()).isEqualTo(2);

        // Lo de Meta de una landing sin visitas en el CRM no se divide entre las de otra sin Pixel (el «150 %»).
        Aporte soloMeta = new Aporte(B, false, List.of(etapa("Etapa_F_Entro", "Entró", 1, 0)), "111");
        List<EtapaContada> mezcla = RecorridoLanding.totalDeLaCampana(
                List.of(new Aporte(A, true, List.of(etapa("Etapa_E_Entro", "Entró", 1, 4)), null), soloMeta),
                (p, e) -> Map.of("Etapa_F_Entro", 6L), SIN_PREGUNTAR);
        assertThat(mezcla.getFirst().personas()).isEqualTo(4);
        assertThat(mezcla.getFirst().meta()).isEqualTo(6);
        assertThat(mezcla.getFirst().personasComparables()).isZero();

        // Ninguna landing de la fila se compara con Meta: ni Meta ni base.
        List<EtapaContada> ninguna = RecorridoLanding.totalDeLaCampana(List.of(sinPixel), SIN_META, SIN_PREGUNTAR);
        assertThat(ninguna.getFirst().meta()).isNull();
        assertThat(ninguna.getFirst().personasComparables()).isNull();
    }

    @Test
    @DisplayName("matriz: una landing en modo de prueba o publicada antes de la spec no se compara con Meta, aunque comparta Pixel")
    void matrizPruebaYAntesConReal() {
        Instant ahora = Instant.parse("2026-11-03T12:00:00Z");
        Map<String, LecturasMeta.EstadoPixel> estados = Map.of(
                "111", new LecturasMeta.EstadoPixel("111", "Alto", "OK", ahora, ahora, ahora),
                "222", new LecturasMeta.EstadoPixel("222", null, "SIN_LEER", null, null, null));
        assertThat(RecorridoLanding.seComparaConMeta(false, new MetaVariante("SUBIDA", "OK", "111", "Alto"), estados)).isTrue();
        assertThat(RecorridoLanding.seComparaConMeta(false, new MetaVariante("GENERADOR", "OK", "111", "Alto"), estados)).isTrue();
        // En modo de prueba no envía nada a Meta, aunque otra landing de la campaña tenga ese Pixel leído.
        assertThat(RecorridoLanding.seComparaConMeta(false, new MetaVariante("GENERADOR", "PRUEBA", "111", null), estados)).isFalse();
        assertThat(RecorridoLanding.seComparaConMeta(false, new MetaVariante("GENERADOR", "ANTES", null, null), estados)).isFalse();
        assertThat(RecorridoLanding.seComparaConMeta(false, new MetaVariante("SUBIDA", "SIN_PIXEL", null, null), estados)).isFalse();
        assertThat(RecorridoLanding.seComparaConMeta(false, new MetaVariante("SUBIDA", "SIN_LEER", "222", null), estados)).isFalse();
        assertThat(RecorridoLanding.seComparaConMeta(true, new MetaVariante("SUBIDA", "OK", "111", "Alto"), estados)).isFalse();

        Aporte prueba = new Aporte(A, true, List.of(etapa("Etapa_P_Entro", "Entró", 1, 5),
                etapa("Etapa_P_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 3)), null);
        Aporte real = new Aporte(B, true, List.of(etapa("Etapa_R_Entro", "Entró", 1, 3),
                etapa("Etapa_R_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 1)), "111");
        var visitas = visitas(Map.of(A, Map.of("Etapa_P_Entro", ids("p", 5), "Etapa_P_Bajo_A_La_Mitad", ids("p", 3)),
                B, Map.of("Etapa_R_Entro", ids("r", 3), "Etapa_R_Bajo_A_La_Mitad", ids("r", 1))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(prueba, real),
                (p, e) -> Map.of("Etapa_R_Entro", 3L, "Etapa_R_Bajo_A_La_Mitad", 1L), visitas);

        assertThat(total).extracting(EtapaContada::personas).containsExactly(8L, 4L);
        assertThat(total).extracting(EtapaContada::meta).containsExactly(3L, 1L);
        assertThat(total).extracting(EtapaContada::personasComparables).containsExactly(3L, 1L);
        // Las dos landings tienen las dos etapas: la caída se compara.
        assertThat(total).extracting(EtapaContada::sinCaida).containsOnlyNulls();
    }

    @Test
    @DisplayName("matriz: la misma visita en dos landings cuenta una vez, también en la base de Meta")
    void matrizMismaVisita() {
        Aporte a = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 3), etapa("Etapa_A_Bajo", "Bajó", 2, 2)), "111");
        Aporte b = new Aporte(B, true, List.of(etapa("Etapa_B_Entro", "Entró", 1, 2), etapa("Etapa_B_Bajo", "Bajó", 2, 1)), "222");
        Aporte c = new Aporte(C, true, List.of(etapa("Etapa_C_Entro", "Entró", 1, 2), etapa("Etapa_C_Bajo", "Bajó", 2, 1)), null);
        var visitas = visitas(Map.of(
                A, Map.of("Etapa_A_Entro", Set.of("v1", "v2", "v3"), "Etapa_A_Bajo", Set.of("v1", "v2")),
                B, Map.of("Etapa_B_Entro", Set.of("v1", "v4"), "Etapa_B_Bajo", Set.of("v1")),
                C, Map.of("Etapa_C_Entro", Set.of("v1", "v5"), "Etapa_C_Bajo", Set.of("v5"))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(a, b, c), (p, e) -> "111".equals(p)
                ? Map.of("Etapa_A_Entro", 3L, "Etapa_A_Bajo", 2L) : Map.of("Etapa_B_Entro", 2L, "Etapa_B_Bajo", 1L), visitas);

        // Entró: v1…v5 (no 3 + 2 + 2); Bajó: v1, v2 y v5.
        assertThat(total).extracting(EtapaContada::personas).containsExactly(5L, 3L);
        assertThat(total).extracting(EtapaContada::meta).containsExactly(5L, 3L);
        // La base de Meta, sin la landing sin Pixel y con v1 una sola vez: Entró v1…v4, Bajó v1 y v2.
        assertThat(total).extracting(EtapaContada::personasComparables).containsExactly(4L, 2L);
        assertThat(total).extracting(EtapaContada::sinCaida).containsOnlyNulls();
    }

    @Test
    @DisplayName("matriz: si las landings se contradicen en el orden, esas filas van por su menor orden y sin caídas")
    void matrizOrdenContradictorio() {
        Aporte a = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 10), etapa("Etapa_A_Vio", "Vio precios", 2, 8),
                etapa("Etapa_A_Bajo", "Bajó a la mitad", 3, 6), etapa("Etapa_A_Toco", "Tocó WhatsApp", 4, 2),
                etapa("Etapa_A_Registro", "Se registró", 5, 1)), null);
        Aporte b = new Aporte(B, true, List.of(etapa("Etapa_B_Entro", "Entró", 1, 10), etapa("Etapa_B_Bajo", "Bajó a la mitad", 2, 6),
                etapa("Etapa_B_Vio", "Vio precios", 3, 4), etapa("Etapa_B_Toco", "Tocó WhatsApp", 4, 1),
                etapa("Etapa_B_Registro", "Se registró", 5, 1)), null);
        var visitas = visitas(Map.of(
                A, Map.of("Etapa_A_Entro", ids("a", 10), "Etapa_A_Vio", ids("a", 8), "Etapa_A_Bajo", ids("a", 6),
                        "Etapa_A_Toco", ids("a", 2), "Etapa_A_Registro", ids("a", 1)),
                B, Map.of("Etapa_B_Entro", ids("b", 10), "Etapa_B_Bajo", ids("b", 6), "Etapa_B_Vio", ids("b", 4),
                        "Etapa_B_Toco", ids("b", 1), "Etapa_B_Registro", ids("b", 1))));

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(a, b), SIN_META, visitas);

        // «Vio precios» y «Bajó a la mitad» se contradicen: van por su menor orden (2 y 2) y, a igual, por cuál apareció.
        assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Vio precios", "Bajó a la mitad",
                "Tocó WhatsApp", "Se registró");
        assertThat(total).extracting(EtapaContada::personas).containsExactly(20L, 12L, 12L, 3L, 2L);
        // Sin caídas en las que se contradicen ni en la que les sigue; la última vuelve a compararse (3 → 2).
        assertThat(total).extracting(EtapaContada::sinCaida).containsExactly(null, true, true, true, null);
    }

    @Test
    @DisplayName("matriz: una landing sin datos no cambia el total; una solo de Meta con una etapa más no corta la caída de la otra")
    void matrizLandingSinDatos() {
        Aporte medida = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 4),
                etapa("Etapa_A_Bajo_A_La_Mitad", "Bajó a la mitad", 2, 2)), null);
        List<EtapaContada> etapasB = List.of(etapa("Etapa_B_Entro", "Entró", 1, 0), etapa("Etapa_B_Vio_Precios", "Vio precios", 2, 0),
                etapa("Etapa_B_Bajo_A_La_Mitad", "Bajó a la mitad", 3, 0));

        List<EtapaContada> conVacia = RecorridoLanding.totalDeLaCampana(List.of(medida, new Aporte(B, false, etapasB, null)),
                SIN_META, SIN_PREGUNTAR);
        assertThat(conVacia).extracting(EtapaContada::nombre).containsExactly("Entró", "Bajó a la mitad");
        assertThat(conVacia).extracting(EtapaContada::sinCaida).containsOnlyNulls();
        assertThat(conVacia).extracting(EtapaContada::personasComparables).containsOnlyNulls();

        // La otra solo la midió Meta: su «Vio precios» va en su lugar, sin caída; «Bajó a la mitad» se compara con
        // «Entró» (de la landing con visitas, 4 → 2), porque la de Meta no suma nada al CRM.
        Map<String, Long> meta = Map.of("Etapa_B_Entro", 3L, "Etapa_B_Vio_Precios", 2L, "Etapa_B_Bajo_A_La_Mitad", 1L);
        List<EtapaContada> conSoloMeta = RecorridoLanding.totalDeLaCampana(List.of(medida, new Aporte(B, false, etapasB, "222")),
                (p, e) -> meta, SIN_PREGUNTAR);
        assertThat(conSoloMeta).extracting(EtapaContada::nombre).containsExactly("Entró", "Vio precios", "Bajó a la mitad");
        assertThat(conSoloMeta).extracting(EtapaContada::personas).containsExactly(4L, 0L, 2L);
        assertThat(conSoloMeta).extracting(EtapaContada::meta).containsExactly(3L, 2L, 1L);
        assertThat(conSoloMeta).extracting(EtapaContada::sinVisitas).containsExactly(null, true, null);
        assertThat(conSoloMeta).extracting(EtapaContada::sinCaida).containsOnlyNulls();
        // Meta se compara con las visitas de la landing que tiene Pixel: ninguna.
        assertThat(conSoloMeta).extracting(EtapaContada::personasComparables).containsExactly(0L, 0L, 0L);
    }

    @Test
    @DisplayName("matriz: con una sola landing, el total es esa landing: su orden, sus caídas y su base de Meta")
    void matrizUnaSolaLanding() {
        Aporte sola = new Aporte(A, true, List.of(etapa("Etapa_A_Entro", "Entró", 1, 10),
                etapa("Etapa_A_Vio_Precios", "Vio precios", 3, 0), etapa("Etapa_A_Bajo_A_La_Mitad", "Bajó a la mitad", 5, 4)), "111");

        List<EtapaContada> total = RecorridoLanding.totalDeLaCampana(List.of(sola),
                (p, e) -> Map.of("Etapa_A_Entro", 9L, "Etapa_A_Bajo_A_La_Mitad", 3L), SIN_PREGUNTAR);

        assertThat(total).extracting(EtapaContada::nombre).containsExactly("Entró", "Vio precios", "Bajó a la mitad");
        assertThat(total).extracting(EtapaContada::orden).containsExactly(1, 2, 3);
        assertThat(total).extracting(EtapaContada::personas).containsExactly(10L, 0L, 4L);
        assertThat(total).extracting(EtapaContada::meta).containsExactly(9L, null, 3L);
        assertThat(total).extracting(EtapaContada::personasComparables).containsExactly(10L, 0L, 4L);
        assertThat(total).extracting(EtapaContada::sinCaida).containsOnlyNulls();
        assertThat(total).extracting(EtapaContada::sinVisitas).containsOnlyNulls();
        assertThat(total).extracting(EtapaContada::eventos).containsOnlyNulls();
        // Sin Pixel que se compare, no hay base de Meta.
        assertThat(RecorridoLanding.totalDeLaCampana(List.of(new Aporte(A, true, sola.etapas(), null)), SIN_META, SIN_PREGUNTAR))
                .extracting(EtapaContada::personasComparables).containsOnlyNulls();
    }
}
