package com.renaser.crm.renaser_crm.cupos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.PoliticaEntrada;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.pagos.Cobros;
import com.renaser.crm.renaser_crm.pagos.aplicacion.CambiarCuentaActiva;
import com.renaser.crm.renaser_crm.pagos.aplicacion.OrdenesPago;
import com.renaser.crm.renaser_crm.pagos.aplicacion.SolicitarCobro;
import com.renaser.crm.renaser_crm.pagos.dominio.EstadoOrden;
import com.renaser.crm.renaser_crm.pagos.dominio.OrdenPago;
import com.renaser.crm.renaser_crm.pagos.proveedores.SimuladorPago;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Criterios de aceptación de los cupos con reserva (specs/023) con el dominio real, la base real, el simulador de
 * pagos y un reloj que se mueve: reservas, vencimiento, pago fuera de tiempo, red de seguridad con devolución, lista de
 * espera y eventos gratuitos. Los mensajes se capturan en lugar de salir por WhatsApp; la ventana de 24 h se abre y
 * se cierra a voluntad.
 */
@Import(CuposYReservaIT.Pruebas.class)
class CuposYReservaIT extends PruebaDeIntegracion {

    private static final String SECRETO = "renaser.pagos.secreto-simulador-prueba";
    static final AtomicBoolean VENTANA = new AtomicBoolean(true);

    /** Un reloj que se adelanta a mano. */
    static class RelojMovil extends Clock {
        volatile Instant ahora = Instant.now();

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zona) { return this; }
        @Override public Instant instant() { return ahora; }
    }

    @TestConfiguration
    static class Pruebas {
        @Bean
        @Primary
        RelojMovil relojMovil() {
            return new RelojMovil();
        }

        @Bean
        @Primary
        ChannelPolicy ventanaDeLaPrueba() {
            return new ChannelPolicy() {
                @Override public boolean ventanaAbierta(UUID conversacionId) { return VENTANA.get(); }
                @Override public boolean ventanaAbiertaPorTelefono(String telefono) { return VENTANA.get(); }
                @Override public EstadoPlantilla estadoDe(String plantilla) { return EstadoPlantilla.APROBADA; }
                @Override public boolean tierPermite(int destinatariosHoy) { return true; }
            };
        }
    }

    @MockitoBean private MensajeriaSaliente mensajeria;

    @Autowired private RelojMovil relojMovil;
    @Autowired private Cupos cupos;
    @Autowired private TareaDeCupos tarea;
    @Autowired private SolicitarCobro solicitar;
    @Autowired private Cobros cobros;
    @Autowired private OrdenesPago ordenes;
    @MockitoSpyBean private SimuladorPago simulador;
    @Autowired private com.renaser.crm.renaser_crm.pagos.aplicacion.ElegirMetodoDePago metodos;
    @Autowired private com.renaser.crm.renaser_crm.pagos.aplicacion.Devoluciones devoluciones;
    @Autowired private CampanaRepository campanas;
    @Autowired private AsistenteRepository asistentes;
    @Autowired private AsistenteService estados;
    @Autowired private PoliticaEntrada politicaEntrada;
    @Autowired private CambiarCuentaActiva cuentas;

    private Evento evento;
    private int telefonos;

    @BeforeEach
    void preparar() {
        relojMovil.ahora = Instant.now();
        VENTANA.set(true);
        reset(mensajeria);
        given(mensajeria.enviar(any())).willReturn(new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.x", null, null));
        evento = crearEvento("taller-con-cupos", 15, 6);
        crearDiaFuturo(evento);
        cuentas.activar("simulador", "Cuenta simulada", SECRETO, "BCP 191-xxx", "prueba");
    }

    // ------------------------------------------------------------------ caso 7 y 8

    @Test
    void unaCampanaSinCuposNoTieneLimiteYSuOrdenSigueVaLiendo24Horas() throws Exception {
        Campana libre = campanaDePago("Sin límite", null);

        for (int i = 0; i < 5; i++) {
            SolicitarCobro.Resultado r = solicitar.para(inscrito(true), libre.getId(), null);
            assertThat(r.estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
            assertThat(Duration.between(r.orden().creadaEn(), r.orden().venceEn())).isEqualTo(Duration.ofHours(24));
        }
        assertThat(jdbc.sql("select count(*) from crm.cupo").query(Long.class).single()).isZero();
        assertThat(cupos.resumen(libre.getId(), relojMovil.ahora).libres()).isNull();
    }

    @Test
    void dosCampanasDelMismoEventoCuentanCadaUnaLosSuyos() throws Exception {
        Campana a = campanaDePago("Campaña A", 1);
        Campana b = campanaDePago("Campaña B", 2);

        assertThat(solicitar.para(inscrito(true), a.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
        assertThat(solicitar.para(inscrito(true), a.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);
        assertThat(solicitar.para(inscrito(true), b.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
        assertThat(solicitar.para(inscrito(true), b.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
        assertThat(solicitar.para(inscrito(true), b.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);

        assertThat(cupos.resumen(a.getId(), relojMovil.ahora).reservados()).isEqualTo(1);
        assertThat(cupos.resumen(b.getId(), relojMovil.ahora).reservados()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ reserva y orden

    @Test
    void sinCupoLibreNoSeCreaLaOrdenYLaPersonaQuedaEnEspera() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);

        SolicitarCobro.Resultado primera = solicitar.para(ana, c.getId(), null);
        SolicitarCobro.Resultado segunda = solicitar.para(bea, c.getId(), null);

        assertThat(primera.estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
        // La orden vence exactamente cuando vence la reserva (10 minutos con link) y la pasarela recibe ese vencimiento.
        assertThat(Duration.between(primera.orden().creadaEn(), primera.orden().venceEn())).isEqualTo(Duration.ofMinutes(10));
        assertThat(segunda.estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);
        assertThat(segunda.orden()).isNull();
        assertThat(ordenes.deAsistente(bea)).isEmpty();
        assertThat(cupos.filaDeEspera(c.getId())).containsExactly(bea);
        assertThat(politicaEntrada.puedeTenerEntrada(bea)).isFalse();
    }

    @Test
    void laReservaDuraLoQueDiceLaCampanaYSinEllaLoQueDiceLaConfiguracion() throws Exception {
        Campana c = campanaDePago("Taller", 5);
        cupos.configurarReserva(c.getId(), 3, null);

        OrdenPago conLink = solicitar.para(inscrito(true), c.getId(), null).orden();
        OrdenPago conCip = solicitar.para(inscrito(true), c.getId(), null, Cupos.Medio.CIP).orden();

        assertThat(Duration.between(conLink.creadaEn(), conLink.venceEn())).isEqualTo(Duration.ofMinutes(3));
        assertThat(Duration.between(conCip.creadaEn(), conCip.venceEn())).isEqualTo(Duration.ofMinutes(60));
    }

    // ------------------------------------------------------------------ caso 2

    @Test
    void siVenceLaReservaSeSueltaElCupoLaOrdenVenceYSeAvisaAlSiguiente() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        OrdenPago deAna = solicitar.para(ana, c.getId(), null).orden();
        assertThat(solicitar.para(bea, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);

        relojMovil.ahora = relojMovil.ahora.plus(Duration.ofMinutes(10)).plusSeconds(1);
        assertThat(tarea.soltarVencidas()).isEqualTo(1);
        // Una segunda pasada no cambia nada (idempotente).
        assertThat(tarea.soltarVencidas()).isZero();

        assertThat(ordenes.porCodigo(deAna.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.VENCIDA);
        assertThat(estadoDelCupo(c, ana)).isEqualTo("LIBERADO");
        assertThat(estadoDelCupo(c, bea)).isEqualTo("RESERVADO");
        List<PeticionEnvio> salieron = enviados();
        // A Ana: «Se venció…» con el botón «Generar otro» y los minutos de la campaña.
        PeticionEnvio aAna = para(salieron, ana);
        assertThat(aAna.interactivo().texto()).isEqualTo("Se venció el tiempo para tu pago (10 minutos) y liberamos tu cupo. "
                + "Si todavía quieres ir, te genero un nuevo pago.");
        assertThat(aAna.interactivo().botones()).singleElement()
                .satisfies(b -> assertThat(b.titulo()).isEqualTo("Generar otro"));
        // A Bea, la primera de la lista con la ventana abierta: se le reservó el cupo y le llegó su instrucción.
        assertThat(para(salieron, bea).texto()).contains("Se liberó un cupo").contains("RN-");
        assertThat(cupos.filaDeEspera(c.getId())).isEmpty();
    }

    @Test
    void conLaVentanaCerradaNoSeEscribeNadaYElCupoQuedaLibreParaQuienLlegue() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        solicitar.para(ana, c.getId(), null);
        solicitar.para(bea, c.getId(), null);
        VENTANA.set(false);

        relojMovil.ahora = relojMovil.ahora.plus(Duration.ofMinutes(11));
        tarea.soltarVencidas();

        assertThat(enviados()).as("nada proactivo fuera de la ventana").isEmpty();
        assertThat(estadoDelCupo(c, bea)).isNull();
        assertThat(cupos.resumen(c.getId(), relojMovil.ahora).libres()).isEqualTo(1);
        // Cuando Bea escribe después y pide pagar, hay cupo.
        VENTANA.set(true);
        assertThat(solicitar.para(bea, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);
    }

    // ------------------------------------------------------------------ «Generar otro»

    @Test
    void siPideOtroConCupoRecibeUnaReservaNuevaYSinCupoUnMensajeSolidarioConAlternativas() throws Exception {
        Campana c = campanaDePago("Taller sábado", 1);
        Campana otra = campanaDePago("Taller domingo", 3);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        OrdenPago primera = solicitar.para(ana, c.getId(), null).orden();
        relojMovil.ahora = relojMovil.ahora.plus(Duration.ofMinutes(11));
        tarea.soltarVencidas();

        Cobros.InstruccionDePago nueva = cobros.instruccionPara(ana, c.getId());
        assertThat(nueva.lista()).isTrue();
        assertThat(nueva.codigo()).isNotEqualTo(primera.codigo().valor());

        // Ahora el cupo es de Ana; Bea lo pide y no hay.
        Cobros.InstruccionDePago sinCupo = cobros.instruccionPara(bea, c.getId());
        assertThat(sinCupo.estado()).isEqualTo("SIN_CUPO");
        assertThat(sinCupo.nombre()).isEqualTo("Ana Quispe");
        assertThat(sinCupo.campana()).isEqualTo("Taller sábado");
        assertThat(sinCupo.alternativas()).containsExactly(otra.getNombre());
        assertThat(sinCupo.primera()).isFalse();
    }

    @Test
    void quienYaHabiaReservadoYVuelveAPedirQuedaPrimeroEnLaListaYConservaSuLugar() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        UUID carla = inscrito(true);
        solicitar.para(ana, c.getId(), null);
        assertThat(solicitar.para(bea, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);
        relojMovil.ahora = relojMovil.ahora.plus(Duration.ofMinutes(11));
        // Carla toma el cupo que dejó Ana al vencer (lo cuenta libre aunque la tarea no haya corrido).
        assertThat(solicitar.para(carla, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);

        assertThat(solicitar.para(ana, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);
        assertThat(cupos.filaDeEspera(c.getId())).containsExactly(ana, bea);
        // Pedir otra vez no le quita el lugar.
        assertThat(solicitar.para(ana, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);
        assertThat(cupos.filaDeEspera(c.getId())).containsExactly(ana, bea);
    }

    // ------------------------------------------------------------------ caso 3

    @Test
    void elPagoEnElUltimoSegundoTrasVencerYTomadoElCupoNoSeAcepta() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        OrdenPago deAna = solicitar.para(ana, c.getId(), null).orden();
        relojMovil.ahora = deAna.venceEn().plusSeconds(1);
        assertThat(solicitar.para(bea, c.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.LISTA);

        // La pasarela rechaza el link vencido: no hay aviso, no hay pago.
        mvc.perform(post("/api/admin/simulador-pagos/" + deAna.codigo().valor() + "/pagar"))
                .andExpect(status().isConflict()).andExpect(content().string("RECHAZADO_VENCIDO"));

        assertThat(ordenes.porCodigo(deAna.codigo().valor()).orElseThrow().estado()).isNotEqualTo(EstadoOrden.PAGADA);
        assertThat(entradas(ana)).isZero();
        // Si vuelve a pedir, la explicación es que no hay aforo, y queda primera en la lista de espera.
        Cobros.InstruccionDePago otra = cobros.instruccionPara(ana, c.getId());
        assertThat(otra.estado()).isEqualTo("SIN_CUPO");
        assertThat(otra.primera()).isTrue();
        assertThat(estadoDelCupo(c, bea)).isEqualTo("RESERVADO");
    }

    // ------------------------------------------------------------------ caso 4

    @Test
    void siLlegaUnPagoConfirmadoSinCupoSeDevuelveSeAvisaYQuedaPrimeraEnEspera() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        OrdenPago deAna = solicitar.para(ana, c.getId(), null).orden();
        relojMovil.ahora = deAna.venceEn().plusSeconds(1);
        solicitar.para(bea, c.getId(), null);

        // Diferencia de reloj: la pasarela todavía cree que el link vale y cobra; el aviso llega al CRM.
        mvc.perform(post("/api/admin/simulador-pagos/" + deAna.codigo().valor() + "/pagar")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"desfaseReloj\":3600}"))
                .andExpect(status().isOk()).andExpect(content().string("PROCESADO"));

        OrdenPago despues = ordenes.porCodigo(deAna.codigo().valor()).orElseThrow();
        assertThat(despues.estado()).isEqualTo(EstadoOrden.REEMBOLSADA);
        assertThat(simulador.devoluciones()).containsKey(deAna.codigo().valor());
        assertThat(jdbc.sql("select estado || '/' || cast(avisada as varchar(5)) from crm.devolucion where orden_id = ?")
                .param(deAna.id()).query(String.class).single()).isEqualToIgnoringCase("HECHA/true");
        assertThat(entradas(ana)).isZero();
        assertThat(cupos.filaDeEspera(c.getId())).first().isEqualTo(ana);
        assertThat(estadoDelCupo(c, bea)).isEqualTo("RESERVADO");
        assertThat(para(enviados(), ana).texto()).contains("Lo sentimos mucho, Ana").contains("no tenemos aforo")
                .contains("devolvimos tu pago de S/ 30.00").contains("lista de espera");
    }

    // ------------------------------------------------------------------ CIP y devolución al equipo

    @Test
    void ampliarLaReservaParaCipNoPierdeElCupoYUnaVencidaNoSeResucita() throws Exception {
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        OrdenPago orden = solicitar.para(ana, c.getId(), null).orden();

        Cupos.Resultado ampliada = cupos.ampliar(c.getId(), ana, Cupos.Medio.CIP, relojMovil.ahora);

        assertThat(ampliada.estado()).isEqualTo(Cupos.Estado.RESERVADO);
        assertThat(Duration.between(relojMovil.ahora, ampliada.venceEn())).isEqualTo(Duration.ofMinutes(60));
        // A los 11 minutos la reserva con link ya habría vencido; con CIP sigue.
        relojMovil.ahora = relojMovil.ahora.plus(Duration.ofMinutes(11));
        assertThat(tarea.soltarVencidas()).isZero();
        assertThat(estadoDelCupo(c, ana)).isEqualTo("RESERVADO");
        relojMovil.ahora = relojMovil.ahora.plus(Duration.ofMinutes(50));
        assertThat(tarea.soltarVencidas()).isEqualTo(1);
        assertThat(para(enviados(), ana).interactivo().texto()).contains("(60 minutos)");

        // Una reserva ya vencida no se resucita.
        UUID bea = inscrito(true);
        OrdenPago deBea = solicitar.para(bea, c.getId(), null).orden();
        relojMovil.ahora = deBea.venceEn().plusSeconds(1);
        assertThat(cupos.ampliar(c.getId(), bea, Cupos.Medio.CIP, relojMovil.ahora).estado()).isEqualTo(Cupos.Estado.SIN_CUPO);
        assertThat(orden.codigo()).isNotNull();
    }

    @Test
    void siLaPasarelaNoDevuelvePorApiLaDevolucionQuedaParaElEquipoYSeLeDiceLaVerdad() throws Exception {
        org.mockito.Mockito.doThrow(new com.renaser.crm.renaser_crm.pagos.aplicacion.ProveedorPago.DevolucionNoDisponible(
                "PagoEfectivo no tiene API de devoluciones")).when(simulador).devolver(any(), any(), any());
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        OrdenPago deAna = solicitar.para(ana, c.getId(), null).orden();
        relojMovil.ahora = deAna.venceEn().plusSeconds(1);
        solicitar.para(bea, c.getId(), null);

        mvc.perform(post("/api/admin/simulador-pagos/" + deAna.codigo().valor() + "/pagar")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"desfaseReloj\":3600}"))
                .andExpect(status().isOk()).andExpect(content().string("PROCESADO"));

        assertThat(ordenes.porCodigo(deAna.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.REEMBOLSADA);
        assertThat(jdbc.sql("select estado from crm.devolucion where orden_id = ?").param(deAna.id())
                .query(String.class).single()).isEqualTo("EQUIPO");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'DEVOLUCION_PARA_EL_EQUIPO'")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(para(enviados(), ana).texto()).contains("una persona del equipo te lo devolverá")
                .doesNotContain("Te devolvimos");
        assertThat(cupos.filaDeEspera(c.getId())).first().isEqualTo(ana);
        // No se reintenta para siempre: otra pasada no vuelve a llamar a la pasarela.
        devoluciones.reintentar();
        org.mockito.Mockito.verify(simulador, org.mockito.Mockito.times(1)).devolver(any(), any(), any());
    }

    // ------------------------------------------------------------------ revisión: espera en una campaña, paga en otra

    @Test
    void quienEsperaEnUnaCampanaYPagaEnOtraDelEventoRecibeSuEntrada() throws Exception {
        Campana a = campanaDePago("Campaña A", 1);
        Campana b = campanaDePago("Campaña B", 2);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        solicitar.para(ana, a.getId(), null);
        assertThat(solicitar.para(bea, a.getId(), null).estado()).isEqualTo(SolicitarCobro.Estado.SIN_CUPO);
        assertThat(cupos.enEspera(bea)).isTrue();

        OrdenPago deBea = solicitar.para(bea, b.getId(), null).orden();
        mvc.perform(post("/api/admin/simulador-pagos/" + deBea.codigo().valor() + "/pagar"))
                .andExpect(status().isOk()).andExpect(content().string("PROCESADO"));

        assertThat(entradas(bea)).as("pagó en B: tiene su entrada").isEqualTo(1);
        assertThat(cupos.enEspera(bea)).as("ya no espera en A").isFalse();
        assertThat(jdbc.sql("select estado from crm.lista_espera where asistente_id = ? and campana_id = ?")
                .params(bea, a.getId()).query(String.class).single()).isEqualTo("RETIRADA");
    }

    @Test
    void enUnEventoGratuitoQuienEsperaEnUnaCampanaYEntraEnOtraTieneEntrada() throws Exception {
        UUID ana = inscrito(false);
        UUID bea = inscrito(false);
        Campana a = campanaGratuita("Gratis A", 1);
        Campana b = campanaGratuita("Gratis B", 2);
        cupos.ocupar(a.getId(), ana, relojMovil.ahora);
        assertThat(cupos.ocupar(a.getId(), bea, relojMovil.ahora).hayCupo()).isFalse();
        cupos.esperar(a.getId(), bea, false, relojMovil.ahora);
        assertThat(politicaEntrada.puedeTenerEntrada(bea)).isFalse();

        assertThat(cupos.ocupar(b.getId(), bea, relojMovil.ahora).hayCupo()).isTrue();

        assertThat(politicaEntrada.puedeTenerEntrada(bea)).isTrue();
        assertThat(cupos.filaDeEspera(a.getId())).isEmpty();
    }

    @Test
    void elResumenDeCuposSoloSeLeeBajoRutaAdmin() throws Exception {
        Campana c = campanaDePago("Taller", 3);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/admin/campanas/" + c.getId() + "/cupos"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.libres").value(3));
        // La ruta vieja no existe más: quedaba fuera de lo que protege el proxy (todo lo administrativo va bajo /api/admin).
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/campanas/" + c.getId() + "/cupos"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void unaDevolucionQueLaPasarelaNuncaLograPasaAlEquipoDespuesDeLosIntentosYNoQuedaPendienteParaSiempre() throws Exception {
        org.mockito.Mockito.doThrow(new IllegalStateException("la pasarela no responde"))
                .when(simulador).devolver(any(), any(), any());
        Campana c = campanaDePago("Taller", 1);
        UUID ana = inscrito(true);
        UUID bea = inscrito(true);
        OrdenPago deAna = solicitar.para(ana, c.getId(), null).orden();
        relojMovil.ahora = deAna.venceEn().plusSeconds(1);
        solicitar.para(bea, c.getId(), null);
        mvc.perform(post("/api/admin/simulador-pagos/" + deAna.codigo().valor() + "/pagar")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"desfaseReloj\":3600}"))
                .andExpect(status().isOk());
        assertThat(estadoDeLaDevolucion(deAna)).isEqualTo("PENDIENTE");

        for (int i = 0; i < 30; i++) {
            devoluciones.reintentar();
        }

        assertThat(estadoDeLaDevolucion(deAna)).isEqualTo("EQUIPO");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'DEVOLUCION_PARA_EL_EQUIPO'")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(para(enviados(), ana).texto()).contains("una persona del equipo te lo devolver\u00e1");
        org.mockito.Mockito.verify(simulador, org.mockito.Mockito.times(20)).devolver(any(), any(), any());
    }

    private String estadoDeLaDevolucion(OrdenPago orden) {
        return jdbc.sql("select estado from crm.devolucion where orden_id = ?").param(orden.id()).query(String.class).single();
    }

    // ------------------------------------------------------------------ caso 5

    @Test
    void elPagoDentroDelTiempoEmiteLaEntradaYElCupoPasaDeReservadoAOcupado() throws Exception {
        Campana c = campanaDePago("Taller", 2);
        UUID ana = inscrito(true);
        OrdenPago orden = solicitar.para(ana, c.getId(), null).orden();
        assertThat(cupos.resumen(c.getId(), relojMovil.ahora).reservados()).isEqualTo(1);

        mvc.perform(post("/api/admin/simulador-pagos/" + orden.codigo().valor() + "/pagar"))
                .andExpect(status().isOk()).andExpect(content().string("PROCESADO"));

        assertThat(ordenes.porCodigo(orden.codigo().valor()).orElseThrow().estado()).isEqualTo(EstadoOrden.PAGADA);
        assertThat(entradas(ana)).isEqualTo(1);
        Cupos.Resumen r = cupos.resumen(c.getId(), relojMovil.ahora);
        assertThat(r.ocupados()).isEqualTo(1);
        assertThat(r.reservados()).isZero();
        assertThat(r.libres()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ caso 6

    @Test
    void enUnEventoGratuitoLlenoSeEsperaYAlCancelarAlguienElPrimeroRecibeLaOferta() throws Exception {
        // Se inscriben antes de que existan los cupos: aquí el cupo se prueba directamente (la landing, en CuposConNiubizIT).
        UUID ana = inscrito(false);
        UUID bea = inscrito(false);
        UUID carla = inscrito(false);
        Campana c = campanaGratuita("Taller gratis", 1);

        assertThat(cupos.ocupar(c.getId(), ana, relojMovil.ahora).estado()).isEqualTo(Cupos.Estado.OCUPADO);
        assertThat(cupos.ocupar(c.getId(), bea, relojMovil.ahora).hayCupo()).isFalse();
        cupos.esperar(c.getId(), bea, false, relojMovil.ahora);
        relojMovil.ahora = relojMovil.ahora.plusSeconds(1);
        assertThat(cupos.ocupar(c.getId(), carla, relojMovil.ahora).hayCupo()).isFalse();
        cupos.esperar(c.getId(), carla, false, relojMovil.ahora);
        assertThat(politicaEntrada.puedeTenerEntrada(bea)).as("en espera no hay entrada").isFalse();

        VENTANA.set(true);
        estados.cancelar(ana, "TEST", "No podrá");

        assertThat(estadoDelCupo(c, ana)).isEqualTo("LIBERADO");
        assertThat(estadoDelCupo(c, bea)).isEqualTo("OCUPADO");
        assertThat(para(enviados(), bea).texto()).contains("Se liberó un cupo").contains("ya quedaste inscrito");
        assertThat(politicaEntrada.puedeTenerEntrada(bea)).isTrue();
        assertThat(entradas(bea)).isEqualTo(1);
        assertThat(cupos.filaDeEspera(c.getId())).containsExactly(carla);
    }

    @Test
    void enUnEventoGratuitoLaOfertaNoSale_SiLaVentanaDelPrimeroEstaCerrada() throws Exception {
        UUID ana = inscrito(false);
        UUID bea = inscrito(false);
        Campana c = campanaGratuita("Taller gratis", 1);
        cupos.ocupar(c.getId(), ana, relojMovil.ahora);
        cupos.esperar(c.getId(), bea, false, relojMovil.ahora);

        VENTANA.set(false);
        estados.cancelar(ana, "TEST", "No podrá");

        assertThat(enviados()).isEmpty();
        assertThat(estadoDelCupo(c, bea)).isNull();
        assertThat(cupos.ocupar(c.getId(), bea, relojMovil.ahora).estado()).isEqualTo(Cupos.Estado.OCUPADO);
    }

    // ------------------------------------------------------------------ ayudas

    private Campana campanaDePago(String nombre, Integer cuposTotales) {
        Campana c = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, nombre,
                "c" + UUID.randomUUID().toString().substring(0, 6), null, "prueba", relojMovil.ahora));
        jdbc.sql("update crm.campana set acceso = 'PAGO', precio = ?, moneda = 'PEN', modo_cobro = 'CRM', cupos = ? where id = ?")
                .params(new BigDecimal("30.00"), cuposTotales, c.getId()).update();
        return c;
    }

    private Campana campanaGratuita(String nombre, Integer cuposTotales) {
        Campana c = campanas.save(new Campana(UUID.randomUUID(), evento.getId(), null, nombre,
                "g" + UUID.randomUUID().toString().substring(0, 6), null, "prueba", relojMovil.ahora));
        jdbc.sql("update crm.campana set cupos = ? where id = ?").params(cuposTotales, c.getId()).update();
        return c;
    }

    private UUID inscrito(boolean dePago) throws Exception {
        String telefono = "+5199960%04d".formatted(++telefonos);
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                        {"eventoSlug":"taller-con-cupos","nombre":"Ana Quispe","telefono":"%s","requierePago":%s,
                         "consentimiento":{"aceptado":true,"textoVersion":"v1",
                           "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"}}"""
                        .formatted(telefono, dePago)))
                .andExpect(status().isCreated());
        return asistentes.findByTelefonoNormalizado(telefono).getFirst().getId();
    }

    private String estadoDelCupo(Campana c, UUID asistente) {
        return jdbc.sql("select estado from crm.cupo where campana_id = ? and asistente_id = ?")
                .params(c.getId(), asistente).query(String.class).optional().orElse(null);
    }

    private long entradas(UUID asistente) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(asistente).query(Long.class).single();
    }

    private List<PeticionEnvio> enviados() {
        ArgumentCaptor<PeticionEnvio> captor = ArgumentCaptor.forClass(PeticionEnvio.class);
        try {
            verify(mensajeria, org.mockito.Mockito.atLeast(0)).enviar(captor.capture());
        } catch (RuntimeException e) {
            return List.of();
        }
        return captor.getAllValues();
    }

    private static PeticionEnvio para(List<PeticionEnvio> envios, UUID asistente) {
        return envios.stream().filter(e -> e.asistenteId().equals(asistente)).findFirst()
                .orElseThrow(() -> new AssertionError("no se le escribió a " + asistente + ": " + envios));
    }
}
