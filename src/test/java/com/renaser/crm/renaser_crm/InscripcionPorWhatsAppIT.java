package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.Consentimiento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat.Respuesta;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Sacar la entrada por WhatsApp, de punta a punta en la base: el texto del enlace, el nombre, el
 * «SÍ, ACEPTO», y al final la persona inscrita en el CRM con su ticket y su QR saliendo ya.
 */
class InscripcionPorWhatsAppIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51911222333";
    private static final String ENLACE = "Hola, quiero mi entrada 🎟️ (alto-rendimiento-26)";

    @Autowired
    private InscripcionPorChat inscripcion;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Autowired
    private com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext registro;

    @Autowired
    private com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource dominio;

    private Evento evento;

    @org.junit.jupiter.api.AfterEach
    void soltarDominio() {
        registro.leerDelDominio(null);
    }

    @BeforeEach
    void evento() {
        // La persona se crea a mitad de la prueba: la agenda tiene que leerla de las tablas.
        registro.leerDelDominio(dominio);
        evento = conInscripcionPorWhatsApp(crearEvento("alto-rendimiento-26", 15, 4));
        crearDiaFuturo(evento);
    }

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transaccion;

    /**
     * Como en producción: el bot atiende en un listener AFTER_COMMIT del mensaje entrante. Ahí la
     * transacción ya terminó, y antes la fila pendiente se «guardaba» en ella sin llegar nunca a la
     * base: la persona daba su nombre y le respondía el menú. Visto en la prueba local del 30/09.
     */
    @Test
    void despuesDelCommitDelMensajeLaInscripcionPendienteSeGuardaDeVerdad() {
        transaccion.executeWithoutResult(estado -> org.springframework.transaction.support
                .TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                inscripcion.atender(TELEFONO, ENLACE);
                            }
                        }));

        assertThat(pendientes()).isEqualTo(1);
        assertThat(inscripcion.atender(TELEFONO, "María Pérez")).get()
                .extracting(InscripcionPorChat.Respuesta::texto).asString().contains("SÍ, ACEPTO");
    }

    @Test
    void unEventoSinLaOpcionActivadaNoAtiendeSuEnlace() {
        crearDiaFuturo(crearEvento("otro-evento", 15, 4));

        assertThat(inscripcion.atender(TELEFONO, "Hola, quiero mi entrada (otro-evento)")).isEmpty();
        assertThat(pendientes()).isZero();
    }

    /**
     * El botón «Recibir mi entrada por WhatsApp» de la landing: quien ya se registró pide su entrada
     * y la recibe, aunque el evento no tenga activada la inscripción por chat (esa opción es para
     * inscribir a gente nueva, no para entregar entradas).
     */
    @Test
    void quienYaSeRegistroRecibeSuEntradaAunqueElEventoNoInscribaPorChat() {
        inscribirPorChat();
        UUID id = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();
        evento.permitirInscripcionPorWhatsApp(false);
        eventos.save(evento);

        Respuesta r = inscripcion.atender(TELEFONO,
                "Hola, ya me registré, quiero mi entrada (alto-rendimiento-26) (c:q1zyfqm2)").orElseThrow();

        assertThat(r.texto()).contains("Hola de nuevo").contains("entrada otra vez");
        assertThat(qrParaYa(id)).isEqualTo(2);
        assertThat(asistentes.findById(id).orElseThrow().getEstado()).isEqualTo(Estado.CONFIRMADO);
        // Alguien que no está inscrito no se inscribe por aquí: sigue apagado para gente nueva.
        assertThat(inscripcion.atender("+51944555666", "Hola, quiero mi entrada (alto-rendimiento-26)")).isEmpty();
    }

    @Test
    void siLaApaganAMitadLaInscripcionPendienteSeCorta() {
        inscripcion.atender(TELEFONO, ENLACE);
        evento.permitirInscripcionPorWhatsApp(false);
        eventos.save(evento);

        assertThat(inscripcion.atender(TELEFONO, "María Pérez")).isEmpty();
    }

    private Evento conInscripcionPorWhatsApp(Evento e) {
        e.permitirInscripcionPorWhatsApp(true);
        return eventos.save(e);
    }

    @Test
    void unNumeroNuevoSeInscribeEnTresMensajesYSuQrSaleEnElMomento() {
        Respuesta saludo = inscripcion.atender(TELEFONO, ENLACE).orElseThrow();
        assertThat(saludo.asistenteId()).isNull();
        assertThat(saludo.texto()).contains("Evento alto-rendimiento-26").contains("nombre y apellido");

        Respuesta pideConsentimiento = inscripcion.atender(TELEFONO, "María Pérez").orElseThrow();
        assertThat(pideConsentimiento.texto()).contains("María").contains("SÍ, ACEPTO");
        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).isEmpty(); // aún no acepta

        Respuesta listo = inscripcion.atender(TELEFONO, "Sí, acepto").orElseThrow();
        assertThat(listo.asistenteId()).isNotNull();
        assertThat(listo.texto()).contains("Listo, María").contains("QR");

        Asistente maria = asistentes.findByTelefonoNormalizadoAndEventoId(TELEFONO, evento.getId()).orElseThrow();
        assertThat(maria.getNombre()).isEqualTo("María Pérez");
        assertThat(consentimientos.findByAsistenteIdOrderByOtorgadoEnDesc(maria.getId()))
                .singleElement()
                .satisfies(c -> assertThat(c.getCanalOrigen()).isEqualTo(CanalOrigen.WHATSAPP));
        assertThat(ticketsVigentes(maria.getId())).isEqualTo(1);
        assertThat(qrParaYa(maria.getId())).isEqualTo(1);
        assertThat(pendientes()).isZero();
        // Ya leyó «¡Listo!» en el chat: la plantilla de confirmación sería un mensaje nuestro de más.
        assertThat(jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ?"
                + " and plantilla = 'confirmacion_registro'").param(maria.getId()).query(Long.class).single())
                .isZero();
    }

    @Test
    void quienYaEstaInscritoRecibeSaludoYSuQrOtraVez() {
        inscribirPorChat();
        UUID id = asistentes.findByTelefonoNormalizado(TELEFONO).getFirst().getId();

        Respuesta otraVez = inscripcion.atender(TELEFONO, ENLACE).orElseThrow();

        assertThat(otraVez.texto()).contains("Hola de nuevo, María").contains("entrada otra vez");
        assertThat(ticketsVigentes(id)).isEqualTo(1); // el anterior quedó invalidado
        assertThat(qrParaYa(id)).isEqualTo(2);
        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).hasSize(1);
        // Pedir la entrada es confirmar: lo que manda el formulario al terminar.
        assertThat(asistentes.findById(id).orElseThrow().getEstado()).isEqualTo(Estado.CONFIRMADO);
    }

    @Test
    void quienYaVinoAOtroEventoQuedaInscritoSinVolverAPreguntar() {
        Evento anterior = crearEvento("dirige-18", 15, 4);
        crearDiaFuturo(anterior);
        Asistente ana = asistentes.save(Asistente.registrar(anterior.getId(), "Ana Quispe", TELEFONO, null,
                reloj.instant()));
        consentimientos.save(new Consentimiento(ana.getId(), true, "v1", "Acepto", null, CanalOrigen.LANDING,
                reloj.instant()));

        Respuesta listo = inscripcion.atender(TELEFONO, ENLACE).orElseThrow();

        assertThat(listo.texto()).contains("Listo, Ana");
        Asistente enEste = asistentes.findByTelefonoNormalizadoAndEventoId(TELEFONO, evento.getId()).orElseThrow();
        assertThat(qrParaYa(enEste.getId())).isEqualTo(1);
    }

    @Test
    void siNoAceptaNoSeGuardaNada() {
        inscripcion.atender(TELEFONO, ENLACE);
        inscripcion.atender(TELEFONO, "Luis Rojas");

        Respuesta no = inscripcion.atender(TELEFONO, "No").orElseThrow();

        assertThat(no.texto()).contains("No guardamos tus datos");
        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).isEmpty();
        assertThat(pendientes()).isZero();
    }

    @Test
    void unaRespuestaDudosaVuelveAPreguntar() {
        inscripcion.atender(TELEFONO, ENLACE);
        assertThat(inscripcion.atender(TELEFONO, "123").orElseThrow().texto()).contains("solo con letras");
        inscripcion.atender(TELEFONO, "Luis Rojas");

        assertThat(inscripcion.atender(TELEFONO, "¿para qué?").orElseThrow().texto()).contains("SÍ, ACEPTO");
        assertThat(asistentes.findByTelefonoNormalizado(TELEFONO)).isEmpty();
    }

    @Test
    void unMensajeSinEnlaceNiInscripcionEnCursoSigueAlAgente() {
        assertThat(inscripcion.atender(TELEFONO, "hola, ¿dónde es?")).isEqualTo(Optional.empty());
        assertThat(inscripcion.atender(TELEFONO, "quiero ir (no-existe-este)")).isEqualTo(Optional.empty());
    }

    @Test
    void conElRegistroCerradoLoDiceSinPedirDatos() {
        Evento pasado = conInscripcionPorWhatsApp(crearEvento("ya-cerro", 15, 4));
        crearDia(pasado, java.time.LocalDate.now(zona).minusDays(1), java.time.LocalTime.of(9, 0),
                java.time.LocalTime.of(18, 0));

        Respuesta cerrado = inscripcion.atender(TELEFONO, "Quiero mi entrada (ya-cerro)").orElseThrow();

        assertThat(cerrado.texto()).contains("ya cerraron");
        assertThat(pendientes()).isZero();
    }

    private void inscribirPorChat() {
        inscripcion.atender(TELEFONO, ENLACE);
        inscripcion.atender(TELEFONO, "María Pérez");
        inscripcion.atender(TELEFONO, "SI ACEPTO");
    }

    private long ticketsVigentes(UUID asistenteId) {
        return jdbc.sql("select count(*) from crm.ticket_checkin where asistente_id = ? and invalidado_en is null")
                .param(asistenteId).query(Long.class).single();
    }

    /** Filas de la entrada marcadas «a pedido»: salen ya y como respuesta, sin esperar a −qr_min. */
    private long qrParaYa(UUID asistenteId) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and a_pedido"
                        + " and send_at <= ?")
                .param(asistenteId).param(java.sql.Timestamp.from(reloj.instant().plusSeconds(5)))
                .query(Long.class).single();
    }

    private long pendientes() {
        return jdbc.sql("select count(*) from crm.inscripcion_chat").query(Long.class).single();
    }
}
