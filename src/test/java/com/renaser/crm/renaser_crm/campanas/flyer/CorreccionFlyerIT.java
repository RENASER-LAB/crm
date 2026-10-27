package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ContenidoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.CorreccionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneracionFlyer.Generada;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.MaquetacionesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorFlyer.Borrador;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.ObjectMapper;

/**
 * Versiones escritas o corregidas a mano (specs/003, T040; el actor, specs/005, T004; la copia de la
 * maquetación, specs/005, T017).
 */
class CorreccionFlyerIT extends PruebaDeIntegracion {

    @Autowired
    private CorreccionFlyer correccion;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private HallazgoFlyerRepository hallazgos;

    /** Real; solo la prueba de la copia que falla lo cambia. */
    @MockitoSpyBean
    private MaquetacionesFlyer maquetaciones;

    @Autowired
    private ObjectMapper json;

    private DiaEvento dia;
    private UUID campana;

    @BeforeEach
    void preparar() {
        Evento evento = crearEvento("correccion-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        dia = crearDia(evento, LocalDate.now(zona).plusDays(10), LocalTime.of(17, 0), LocalTime.of(21, 0));
        jdbc.sql("update crm.dia_evento set sede = 'Auditorio' where id = ?").param(dia.getId()).update();
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
        jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (?, ?)").params(campana, dia.getId()).update();
    }

    private static Borrador texto(String titular, String pie) {
        return new Borrador("SESIÓN PRIVADA", titular, "por todos menos por ti", "Una tarde para ordenar tus prioridades.",
                null, null, List.of("Un plan para 90 días"), "RESERVA TU LUGAR", pie, null);
    }

    private Generada escribir(UUID base, Borrador texto) {
        return correccion.crear(campana, UUID.randomUUID(), base, VersionFlyer.Angulo.ESPEJO, texto, null);
    }

    private UUID enUso() {
        return flyers.findById(campana).map(f -> f.getVersionEnUsoId()).orElse(null);
    }

    /** Un día que la campaña no tiene, en el mismo mes que el suyo (si cambia de mes, el hallazgo es MES_INCORRECTO). */
    private LocalDate otroDiaDelMismoMes() {
        LocalDate siguiente = dia.getFecha().plusDays(1);
        return siguiente.getMonth() == dia.getFecha().getMonth() ? siguiente : dia.getFecha().minusDays(1);
    }

    @Test
    @DisplayName("desde cero (la IA caída): versión de una persona, sin base, y la v1 entra en uso sola")
    void desdeCero() {
        Generada g = correccion.crear(campana, UUID.randomUUID(), null, VersionFlyer.Angulo.RECUPERA,
                texto("Llevas años decidiendo", null), "Retrato a cámara");

        VersionFlyer v = g.version();
        assertThat(g.nueva()).isTrue();
        assertThat(v.getNumero()).isEqualTo(1);
        assertThat(v.getOrigen()).isEqualTo(VersionFlyer.Origen.PERSONA);
        assertThat(v.getVersionBaseId()).isNull();
        assertThat(v.getFotoIdeal()).isEqualTo("Retrato a cámara");
        assertThat(v.getTitularSobra()).isNull();
        assertThat(enUso()).isEqualTo(v.getId());
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_CORREGIDO' and entidad_id = ?")
                .param(v.getId()).query(String.class).single()).isEqualTo("v1 · desde cero · RECUPERA · DORADO · en uso");
        // Desde cero, el diseño es el de su ángulo (FR-038, C1).
        assertThat(v.getDiseno()).isEqualTo(VersionFlyer.Diseno.DORADO);
    }

    @Test
    @DisplayName("corregir la versión en uso: nace otra, la anterior no cambia, y la corrección la reemplaza (T040)")
    void corregirLaEnUso() {
        VersionFlyer v1 = escribir(null, texto("Llevas años decidiendo", null)).version();
        String antes = v1.getContenido();

        VersionFlyer v2 = escribir(v1.getId(), texto("Llevas años eligiendo", null)).version();

        assertThat(v2.getNumero()).isEqualTo(2);
        assertThat(v2.getVersionBaseId()).isEqualTo(v1.getId());
        assertThat(v2.getContenido()).contains("Llevas años eligiendo");
        assertThat(versiones.findById(v1.getId()).orElseThrow().getContenido()).isEqualTo(antes);
        assertThat(enUso()).isEqualTo(v2.getId());
    }

    @Test
    @DisplayName("una fecha que la campaña no tiene: el mismo hallazgo que con la IA, y la base sigue en uso")
    void fechaFuera() {
        VersionFlyer v1 = escribir(null, texto("Llevas años decidiendo", null)).version();
        String otroDia = FormatoParaPersonas.fecha(otroDiaDelMismoMes());

        VersionFlyer v2 = escribir(v1.getId(), texto("Llevas años decidiendo", "Te esperamos el " + otroDia)).version();

        assertThat(hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v2.getId())).singleElement().satisfies(h -> {
            assertThat(h.getTipo()).isEqualTo(Hallazgo.Tipo.FECHA_FUERA_DEL_EVENTO);
            assertThat(h.getCampo()).isEqualTo("pie");
        });
        assertThat(hallazgos.bloqueada(v2.getId())).isTrue();
        assertThat(enUso()).isEqualTo(v1.getId());
    }

    @Test
    @DisplayName("la misma petición dos veces devuelve la misma versión")
    void idempotente() {
        UUID peticion = UUID.randomUUID();
        Generada una = correccion.crear(campana, peticion, null, VersionFlyer.Angulo.ESPEJO, texto("Llevas años decidiendo", null), null);
        Generada otra = correccion.crear(campana, peticion, null, VersionFlyer.Angulo.ESPEJO, texto("Llevas años decidiendo", null), null);

        assertThat(otra.nueva()).isFalse();
        assertThat(otra.version().getId()).isEqualTo(una.version().getId());
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(1);
    }

    @Test
    @DisplayName("los límites de FR-002 se comprueban: 422 con cada campo que falla")
    void limites() {
        Borrador largo = new Borrador("SESIÓN PRIVADA", "x".repeat(46), "por ti", "Bajada.", null, null,
                List.of("Uno", "Dos", "Tres"), "RESERVA", null, null);

        ContenidoFlyer.Invalido e = catchThrowableOfType(ContenidoFlyer.Invalido.class, () -> escribir(null, largo));

        assertThat(e.fallas()).extracting(ContenidoFlyer.Falla::campo).contains("titular", "puntos");
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).isEmpty();
    }

    @Test
    @DisplayName("una corrección que no cambia nada: 422; sin dirección de foto, se queda la de la base")
    void sinCambios() {
        VersionFlyer v1 = correccion.crear(campana, UUID.randomUUID(), null, VersionFlyer.Angulo.ESPEJO,
                texto("Llevas años decidiendo", null), "Retrato a cámara").version();

        assertThatThrownBy(() -> escribir(v1.getId(), texto("Llevas años decidiendo", null)))
                .isInstanceOf(DatoNoProcesableException.class).hasMessageContaining("no cambia nada");
        assertThat(escribir(v1.getId(), texto("Llevas años decidiendo", "Cupos limitados")).version().getFotoIdeal())
                .isEqualTo("Retrato a cámara");
    }

    @Test
    @DisplayName("un titular de más de 8 palabras se guarda con el aviso de cuántas sobran (FR-008)")
    void titularLargo() {
        Borrador largo = new Borrador("SESIÓN PRIVADA", "Llevas muchos años decidiendo cosas", "por todos menos por ti",
                "Bajada.", null, null, List.of("Un plan"), "RESERVA", null, null);
        assertThat(escribir(null, largo).version().getTitularSobra()).isEqualTo(2);
    }

    @Test
    @DisplayName("archivada: 409; base de otra campaña: 404")
    void archivadaYAjena() {
        assertThatThrownBy(() -> escribir(UUID.randomUUID(), texto("Llevas años decidiendo", null)))
                .isInstanceOf(RecursoNoEncontradoException.class);
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();
        assertThatThrownBy(() -> escribir(null, texto("Llevas años decidiendo", null)))
                .isInstanceOf(OperacionNoPermitidaException.class);
    }

    @Test
    @DisplayName("el diseño (FR-038, C1): una corrección conserva el de su base aunque cambie de ángulo; desde cero, el de su ángulo")
    void diseno() {
        VersionFlyer clara = versiones.save(VersionFlyer.deIa(com.renaser.crm.renaser_crm.shared.Uuid7.nuevo(reloj),
                campana, versiones.siguienteNumero(campana), VersionFlyer.Angulo.CASO, VersionFlyer.Diseno.CLARO,
                "{\"antetitulo\":\"SESIÓN PRIVADA\",\"titular\":\"Ella también dudaba\",\"titularAcento\":\"y fue\","
                        + "\"bajada\":\"Una tarde.\",\"puntos\":[\"Un plan\"],\"accion\":\"RESERVA\"}",
                null, false, null, UUID.randomUUID(), reloj.instant()));

        VersionFlyer corregida = escribir(clara.getId(), texto("Ella también dudaba", null)).version();
        assertThat(corregida.getAngulo()).isEqualTo(VersionFlyer.Angulo.ESPEJO);
        assertThat(corregida.getDiseno()).isEqualTo(VersionFlyer.Diseno.CLARO);

        assertThat(correccion.crear(campana, UUID.randomUUID(), null, VersionFlyer.Angulo.CASO,
                texto("Cambiar sí es posible", null), null).version().getDiseno()).isEqualTo(VersionFlyer.Diseno.CLARO);
        assertThat(escribir(null, texto("Llevas años decidiendo", null)).version().getDiseno())
                .isEqualTo(VersionFlyer.Diseno.EDITORIAL);
    }

    private String firmaDe(UUID version) {
        return jdbc.sql("select actor from crm.auditoria where accion = 'FLYER_CORREGIDO' and entidad_id = ?")
                .param(version).query(String.class).single();
    }

    @Test
    @DisplayName("el actor (specs/005, T004): FLYER_CORREGIDO lo firma quien corrigió; sin nombre o en blanco, «consola»")
    void actor() {
        VersionFlyer v1 = escribir(null, texto("Llevas años decidiendo", null)).version();
        VersionFlyer v2 = correccion.crear(campana, UUID.randomUUID(), v1.getId(), VersionFlyer.Angulo.ESPEJO,
                texto("Llevas años eligiendo", null), null, "  Andy  ").version();
        VersionFlyer v3 = correccion.crear(campana, UUID.randomUUID(), v2.getId(), VersionFlyer.Angulo.ESPEJO,
                texto("Llevas años esperando", null), null, " ").version();

        assertThat(firmaDe(v1.getId())).isEqualTo("consola");
        assertThat(firmaDe(v2.getId())).isEqualTo("Andy");
        assertThat(firmaDe(v3.getId())).isEqualTo("consola");
        assertThatThrownBy(() -> correccion.crear(campana, UUID.randomUUID(), v3.getId(), VersionFlyer.Angulo.ESPEJO,
                texto("Llevas años probando", null), null, "x".repeat(61)))
                .isInstanceOf(DatoNoProcesableException.class).hasMessageContaining("60");
    }

    @Test
    @DisplayName("el actor llega por la ruta: POST …/versiones/manual con «actor» firma la auditoría")
    void actorPorLaRuta() throws Exception {
        String id = com.jayway.jsonpath.JsonPath.read(mvc.perform(post("/api/admin/campanas/" + campana + "/flyer/versiones/manual")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"idPeticion":"%s","angulo":"ESPEJO","actor":"Andy","contenido":{"antetitulo":"SESIÓN PRIVADA",\
                                "titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
                                "bajada":"Una tarde para ti.","puntos":["Un plan"],"accion":"RESERVA TU LUGAR"}}""".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");

        assertThat(firmaDe(UUID.fromString(id))).isEqualTo("Andy");
    }

    // ---- specs/005, FR-118: la corrección lleva la maquetación de su base

    private void maquetar(UUID version, MaquetacionFlyer.Formato formato, int revision, String bloques) {
        maquetaciones.guardar(campana, version, formato, UUID.randomUUID(), revision, json.readTree(bloques), null, "Andy");
    }

    private java.util.Map<String, String> filasDe(UUID version) {
        return jdbc.sql("""
                select formato, revision || ' ' || bloques || ' ' || coalesce(cast(descargada_revision as varchar), '-')
                    || ' ' || actualizado_por as fila
                from crm.flyer_maquetacion where version_id = ?""")
                .param(version).query((rs, i) -> java.util.Map.entry(rs.getString("formato"), rs.getString("fila")))
                .list().stream().collect(java.util.stream.Collectors.toMap(java.util.Map.Entry::getKey,
                        java.util.Map.Entry::getValue));
    }

    @Test
    @DisplayName("FR-118: la corrección trae la maquetación de su base, con la revisión 1 y sin la descarga; la auditoría lo dice")
    void copiaLaMaquetacion() {
        VersionFlyer v1 = escribir(null, texto("Llevas años decidiendo", null)).version();
        maquetar(v1.getId(), MaquetacionFlyer.Formato.HISTORIA, 0, "{\"titular\":{\"x\":96}}");
        maquetar(v1.getId(), MaquetacionFlyer.Formato.HISTORIA, 1, "{\"titular\":{\"x\":120}}");
        maquetar(v1.getId(), MaquetacionFlyer.Formato.VERTICAL, 0, "{\"boton\":{\"escala\":1.2}}");
        jdbc.sql("update crm.flyer_maquetacion set descargada_en = actualizado_en, descargada_revision = revision where version_id = ?")
                .param(v1.getId()).update();

        VersionFlyer v2 = escribir(v1.getId(), texto("Llevas años eligiendo", null)).version();

        assertThat(filasDe(v2.getId())).containsOnly(
                java.util.Map.entry("HISTORIA", "1 {\"titular\":{\"x\":120}} - Andy"),
                java.util.Map.entry("VERTICAL", "1 {\"boton\":{\"escala\":1.2}} - Andy"));
        // La base no cambia.
        assertThat(filasDe(v1.getId())).containsEntry("HISTORIA", "2 {\"titular\":{\"x\":120}} 2 Andy");
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_CORREGIDO' and entidad_id = ?")
                .param(v2.getId()).query(String.class).single())
                .isEqualTo("v2 · a partir de v1 · ESPEJO · EDITORIAL · en uso · maquetación copiada de v1");
    }

    @Test
    @DisplayName("FR-118: desde cero, o en otro diseño, la versión nueva no lleva maquetación: usa la de su diseño")
    void sinCopia() {
        VersionFlyer v1 = escribir(null, texto("Llevas años decidiendo", null)).version();
        maquetar(v1.getId(), MaquetacionFlyer.Formato.HISTORIA, 0, "{\"titular\":{\"x\":96}}");

        VersionFlyer otroDiseno = correccion.otroDiseno(campana, v1.getId(), UUID.randomUUID(), VersionFlyer.Diseno.CLARO,
                null).version();
        VersionFlyer deCero = escribir(null, texto("Cambiar sí es posible", null)).version();

        assertThat(filasDe(otroDiseno.getId())).isEmpty();
        assertThat(filasDe(deCero.getId())).isEmpty();
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_DISENO' and entidad_id = ?")
                .param(otroDiseno.getId()).query(String.class).single()).doesNotContain("maquetación");
    }

    @Test
    @DisplayName("FR-118: si falla la copia de la maquetación, la versión no nace (misma transacción)")
    void copiaFallida() {
        VersionFlyer v1 = escribir(null, texto("Llevas años decidiendo", null)).version();
        maquetar(v1.getId(), MaquetacionFlyer.Formato.HISTORIA, 0, "{\"titular\":{\"x\":96}}");
        doThrow(new IllegalStateException("la copia se cayó")).when(maquetaciones).copiarDeBase(any(), any());

        assertThatThrownBy(() -> escribir(v1.getId(), texto("Llevas años eligiendo", null)))
                .isInstanceOf(IllegalStateException.class).hasMessage("la copia se cayó");

        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).extracting(VersionFlyer::getId)
                .containsExactly(v1.getId());
        assertThat(enUso()).isEqualTo(v1.getId());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FLYER_CORREGIDO'").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("la copia solo se hace dentro de una transacción")
    void copiaFueraDeTransaccion() {
        assertThatThrownBy(() -> maquetaciones.copiarDeBase(UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }
}
