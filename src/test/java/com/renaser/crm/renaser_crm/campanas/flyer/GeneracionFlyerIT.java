package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Generar una versión del flyer con IA (specs/003, T027), con el redactor simulado. */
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

    private static RedactorFlyer.Resultado escrito(String titular, String pie) {
        return new RedactorFlyer.Resultado(true, null, borrador(titular, pie), "Retrato a cámara", false, null,
                new RedactorFlyer.Uso("deepseek-flash", 1200, 800, 300), true);
    }

    @Test
    @DisplayName("genera la v1 con el contexto de la campaña, registra el costo, la pone en uso y la audita")
    void genera() {
        when(redactor.redactar(any())).thenReturn(escrito("Resuelves lo de todos", null));

        GeneracionFlyer.Generada g = generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID());

        assertThat(g.nueva()).isTrue();
        VersionFlyer v = g.version();
        assertThat(v.getNumero()).isEqualTo(1);
        assertThat(v.getOrigen()).isEqualTo(VersionFlyer.Origen.IA);
        assertThat(v.getContenido()).contains("\"titular\":\"Resuelves lo de todos\"").doesNotContain("\"pregunta\"");
        assertThat(v.getFotoIdeal()).isEqualTo("Retrato a cámara");
        assertThat(hallazgos.findByVersionIdIn(List.of(v.getId()))).isEmpty();
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(v.getId());
        assertThat(usos.costoDeVersion(v.getId())).isNotNull().isPositive();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FLYER_GENERADO' and entidad_id = ?")
                .param(v.getId()).query(Long.class).single()).isEqualTo(1);

        ArgumentCaptor<RedactorFlyer.Peticion> peticion = ArgumentCaptor.forClass(RedactorFlyer.Peticion.class);
        verify(redactor).redactar(peticion.capture());
        assertThat(peticion.getValue().evento().nombre()).isEqualTo(evento.getNombre());
        assertThat(peticion.getValue().evento().info()).containsExactly("Dura cuatro horas.");
        assertThat(peticion.getValue().dias()).singleElement()
                .satisfies(d -> assertThat(d.sede()).isEqualTo("Auditorio Central"));
        assertThat(peticion.getValue().marca().nombre()).isEqualTo("RENASER");
        assertThat(peticion.getValue().titularMaxPalabras()).isEqualTo(8);
    }

    @Test
    @DisplayName("la misma petición dos veces devuelve la misma versión, sin otra llamada ni otro costo")
    void idempotente() {
        when(redactor.redactar(any())).thenReturn(escrito("Resuelves lo de todos", null));
        UUID peticion = UUID.randomUUID();

        GeneracionFlyer.Generada primera = generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, peticion);
        GeneracionFlyer.Generada otra = generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, peticion);

        assertThat(otra.nueva()).isFalse();
        assertThat(otra.version().getId()).isEqualTo(primera.version().getId());
        verify(redactor, times(1)).redactar(any());
        assertThat(usos.countByCampanaId(campana)).isEqualTo(1);
    }

    @Test
    @DisplayName("lo que no cuadra queda como hallazgo bloqueante y la versión no entra en uso")
    void conHallazgos() {
        when(redactor.redactar(any())).thenReturn(escrito("Resuelves lo de todos", "Te esperamos el lunes 1 de enero"));

        VersionFlyer v = generacion.generar(campana, VersionFlyer.Angulo.CASO, UUID.randomUUID()).version();

        List<HallazgoFlyer> suyos = hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v.getId());
        assertThat(suyos).isNotEmpty().allSatisfy(h -> {
            assertThat(h.getSeveridad()).isEqualTo(Hallazgo.Severidad.BLOQUEANTE);
            assertThat(h.getOrigen()).isEqualTo(Hallazgo.Origen.DETERMINISTA);
            assertThat(h.getCampo()).isEqualTo("pie");
        });
        assertThat(flyers.findById(campana)).isEmpty();
    }

    @Test
    @DisplayName("solo la primera versión entra en uso sola; la segunda espera a que la elijan")
    void segunda() {
        when(redactor.redactar(any())).thenReturn(escrito("Resuelves lo de todos", null));
        VersionFlyer v1 = generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID()).version();
        VersionFlyer v2 = generacion.generar(campana, VersionFlyer.Angulo.RECUPERA, UUID.randomUUID()).version();

        assertThat(v2.getNumero()).isEqualTo(2);
        assertThat(flyers.findById(campana).orElseThrow().getVersionEnUsoId()).isEqualTo(v1.getId());
    }

    @Test
    @DisplayName("sin un día completo no llama a la IA y dice qué falta (FR-004)")
    void faltanDatos() {
        Evento sinDias = crearEvento("vacio-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        UUID vacia = crearCampana(sinDias);

        FaltanDatosException e = catchThrowableOfType(FaltanDatosException.class,
                () -> generacion.generar(vacia, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID()));

        assertThat(e.faltan()).containsExactly(DatosDelFlyer.Falta.FECHA, DatosDelFlyer.Falta.HORA_INICIO,
                DatosDelFlyer.Falta.SEDE);
        verify(redactor, never()).redactar(any());
    }

    @Test
    @DisplayName("una campaña archivada no genera y no llama a la IA")
    void archivada() {
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        assertThat(catchThrowableOfType(OperacionNoPermitidaException.class,
                () -> generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID()))).isNotNull();
        verify(redactor, never()).redactar(any());
    }

    @Test
    @DisplayName("la IA no contestó a tiempo: 503 con su motivo, sin versión, y el uso registrado con costo desconocido")
    void noDisponible() {
        when(redactor.redactar(any())).thenReturn(RedactorFlyer.Resultado.noDisponible("tiempo_agotado"));

        RedactorNoDisponibleException e = catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID()));

        assertThat(e.motivo()).isEqualTo("tiempo_agotado");
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).isEmpty();
        assertThat(usos.countByCampanaId(campana)).isEqualTo(1);
        assertThat(usos.countByCampanaIdAndCostoIsNull(campana)).isEqualTo(1);
    }

    @Test
    @DisplayName("sin conexión con el agente no hubo llamada: 503 y ningún uso registrado")
    void sinConexion() {
        when(redactor.redactar(any())).thenReturn(RedactorFlyer.Resultado.sinLlamada("agente no disponible"));

        assertThat(catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID()))).isNotNull();
        assertThat(usos.countByCampanaId(campana)).isZero();
    }

    @Test
    @DisplayName("un texto fuera de límites es «no disponible», pero el costo de la llamada queda registrado")
    void textoFueraDeLimites() {
        when(redactor.redactar(any())).thenReturn(escrito("x".repeat(60), null));

        RedactorNoDisponibleException e = catchThrowableOfType(RedactorNoDisponibleException.class,
                () -> generacion.generar(campana, VersionFlyer.Angulo.ESPEJO, UUID.randomUUID()));

        assertThat(e.motivo()).contains("no cumplió los límites").contains("titular");
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).isEmpty();
        assertThat(usos.countByCampanaId(campana)).isEqualTo(1);
        assertThat(usos.costoConocido(campana)).isPositive();
        assertThat(jdbc.sql("select version_id from crm.uso_ia where campana_id = ?").param(campana)
                .query(UUID.class).optional()).isEmpty();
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
        when(redactor.redactar(any())).thenReturn(escrito("Llevas años decidiendo", null));

        generacion.generar(campana, VersionFlyer.Angulo.RECUPERA, UUID.randomUUID());

        ArgumentCaptor<RedactorFlyer.Peticion> peticion = ArgumentCaptor.forClass(RedactorFlyer.Peticion.class);
        verify(redactor).redactar(peticion.capture());
        assertThat(peticion.getValue().anteriores()).containsExactly(
                new RedactorFlyer.Titular("Vuelve a decidir", "con la cabeza tranquila"),
                new RedactorFlyer.Titular("Resuelves lo de todos", "y lo tuyo sigue esperando"));
        assertThat(peticion.getValue().noSirve()).containsExactly(
                new RedactorFlyer.NoSirve("Cambiar sí es posible", "y empieza hoy", "Suena a anuncio"));
    }

    private static String contenido(String titular, String acento) {
        return """
                {"antetitulo":"SESIÓN PRIVADA","titular":"%s","titularAcento":"%s",\
                "bajada":"Una tarde para ti.","puntos":["Un plan"],"accion":"RESERVA TU LUGAR"}""".formatted(titular, acento);
    }
}
