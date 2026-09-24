package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.Consentimiento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.consent.SupresionGlobal;
import com.renaser.crm.renaser_crm.consent.SupresionGlobalRepository;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.Auditoria;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaRepository;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.MotivoDecision;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * El filtro único de salida. Con un {@link ChannelPolicy} de mentira (lo que hará P1 con su
 * {@code FakeChannelPolicy} en dev) para poder recorrer los seis pasos.
 */
@Import(PolicyGateIT.CanalDePrueba.class)
class PolicyGateIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999888777";
    private static final String PLANTILLA = "confirmacion_registro";

    @TestConfiguration
    static class CanalDePrueba {
        @Bean
        ChannelPolicy channelPolicy() {
            return new ChannelPolicy() {
                @Override
                public boolean ventanaAbierta(UUID conversacionId) {
                    return true;
                }

                @Override
                public boolean ventanaAbiertaPorTelefono(String telefonoE164) {
                    return true;
                }

                @Override
                public EstadoPlantilla estadoDe(String plantilla) {
                    return PLANTILLA.equals(plantilla)
                            ? EstadoPlantilla.APROBADA : EstadoPlantilla.PENDIENTE;
                }

                @Override
                public boolean tierPermite(int destinatariosHoy) {
                    return destinatariosHoy < 1000;
                }
            };
        }
    }

    @Autowired
    private PolicyGate gate;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Autowired
    private SupresionGlobalRepository supresiones;

    @Autowired
    private AuditoriaRepository auditorias;

    @Test
    void autorizaAQuienDioConsentimiento() {
        conConsentimiento();

        Decision decision = gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(decision.esAutorizado()).isTrue();
        assertThat(auditorias.findByAccionAndClaveOrderByOcurridoEnDesc(
                Acciones.ENVIO_AUTORIZADO, TELEFONO)).hasSize(1);
    }

    @Test
    void rechazaYAuditaLaSupresion() {
        conConsentimiento();
        supresiones.save(new SupresionGlobal(TELEFONO, "SOLICITUD_USUARIO", "WHATSAPP",
                reloj.instant()));

        Decision decision = gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(decision.resultado()).isEqualTo(Decision.Resultado.SUPRIMIDO);
        assertThat(decision.motivo()).isEqualTo(MotivoDecision.SUPRIMIDO);
        assertThat(motivosAuditados()).contains(MotivoDecision.SUPRIMIDO.name());
    }

    @Test
    void rechazaYAuditaElTopeDelDia() {
        conConsentimiento();  // el evento se crea con tope_mensajes_dia = 2

        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null))
                .esAutorizado()).isTrue();
        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null))
                .esAutorizado()).isTrue();

        Decision tercera = gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(tercera.resultado()).isEqualTo(Decision.Resultado.RECHAZADO);
        assertThat(tercera.motivo()).isEqualTo(MotivoDecision.TOPE_DIARIO);
        assertThat(motivosAuditados()).contains(MotivoDecision.TOPE_DIARIO.name());
    }

    /**
     * Regresión de produccion (23 sep): con el tope de envios programados gastado, el bot dejaba
     * de contestar a quien le escribia. Responder a alguien que acaba de escribir no es spam.
     */
    @Test
    void lasRespuestasNoGastanElTopeNiQuedanCortadasPorEl() {
        conConsentimiento();  // tope_mensajes_dia = 2
        nosEscribio();
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Hola", OrigenEnvio.AGENTE, null))
                .esAutorizado()).isTrue();
        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Te respondemos pronto", OrigenEnvio.FALLBACK, null))
                .esAutorizado()).isTrue();
        // Y lo programado sigue frenado: las respuestas no cuentan, pero tampoco lo liberan.
        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null))
                .motivo()).isEqualTo(MotivoDecision.TOPE_DIARIO);
    }

    /** Regresión de producción (23 sep): pedía su QR, se reemitía y el tope lo frenaba. */
    @Test
    void laEntradaQuePidioLaPersonaSaleAunqueElTopeEsteGastado() {
        conConsentimiento();  // tope_mensajes_dia = 2
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.A_PEDIDO, null))
                .esAutorizado()).isTrue();
    }

    @Test
    void lasRespuestasTienenSuPropioFreno() {
        conConsentimiento();
        nosEscribio();
        for (int i = 0; i < 30; i++) {
            gate.evaluar(SolicitudEnvio.texto(TELEFONO, "respuesta " + i, OrigenEnvio.AGENTE, null));
        }

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "una mas", OrigenEnvio.AGENTE, null))
                .motivo()).isEqualTo(MotivoDecision.TOPE_DIARIO);
    }

    @Test
    void rechazaSinConsentimientoVigente() {
        Evento evento = crearEvento("sin-consentimiento", 15, 2);
        asistentes.save(Asistente.registrar(evento.getId(), "Ana", TELEFONO, null,
                reloj.instant()));

        Decision decision = gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(decision.motivo()).isEqualTo(MotivoDecision.SIN_CONSENTIMIENTO);
        assertThat(motivosAuditados()).contains(MotivoDecision.SIN_CONSENTIMIENTO.name());
    }

    @Test
    void rechazaLaPlantillaNoAprobada() {
        conConsentimiento();

        Decision decision = gate.evaluar(
                SolicitudEnvio.plantilla(TELEFONO, "plantilla_inventada", OrigenEnvio.AGENDA, null));

        assertThat(decision.motivo()).isEqualTo(MotivoDecision.PLANTILLA_NO_APROBADA);
    }

    @Test
    void rechazaATelefonosDesconocidos() {
        Decision decision = gate.evaluar(SolicitudEnvio.plantilla("+51999000111", PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(decision.motivo()).isEqualTo(MotivoDecision.ASISTENTE_DESCONOCIDO);
    }

    /**
     * Sacar la entrada por WhatsApp: la persona escribe con el enlace antes de ser asistente. Solo
     * la conversación de inscripción puede contestarle, y solo con texto dentro de su ventana.
     */
    @Test
    void laInscripcionPorChatLeContestaAQuienTodaviaNoEsAsistente() {
        nosEscribio();

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "¿Tu nombre?", OrigenEnvio.INSCRIPCION, null))
                .esAutorizado()).isTrue();
        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Hola", OrigenEnvio.AGENTE, null))
                .motivo()).isEqualTo(MotivoDecision.ASISTENTE_DESCONOCIDO);
        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.INSCRIPCION, null))
                .motivo()).isEqualTo(MotivoDecision.ASISTENTE_DESCONOCIDO);
    }

    @Test
    void laInscripcionPorChatRespetaLaBaja() {
        nosEscribio();
        supresiones.save(new SupresionGlobal(TELEFONO, "SOLICITUD_USUARIO", "WHATSAPP", reloj.instant()));

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "¿Tu nombre?", OrigenEnvio.INSCRIPCION, null))
                .resultado()).isEqualTo(Decision.Resultado.SUPRIMIDO);
    }

    /**
     * El menú del bot a quien todavía no es asistente: le escribió al número y se le contesta qué
     * puede pedir. Texto o botones sí; plantilla nunca (eso sería escribirle en frío).
     */
    @Test
    void elMenuLeContestaAQuienTodaviaNoEsAsistenteSoloSinPlantilla() {
        nosEscribio();

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "¡Hola! ¿En qué te ayudo?", OrigenEnvio.MENU, null))
                .esAutorizado()).isTrue();
        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.MENU, null))
                .motivo()).isEqualTo(MotivoDecision.ASISTENTE_DESCONOCIDO);
        assertThat(auditorias.findByAccionAndClaveOrderByOcurridoEnDesc(Acciones.RESPUESTA_AUTORIZADA, TELEFONO))
                .as("cuenta como respuesta, no como envío nuestro").hasSize(1);
    }

    @Test
    void elMenuRespetaLaBaja() {
        nosEscribio();
        supresiones.save(new SupresionGlobal(TELEFONO, "SOLICITUD_USUARIO", "WHATSAPP", reloj.instant()));

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Menú", OrigenEnvio.MENU, null))
                .resultado()).isEqualTo(Decision.Resultado.SUPRIMIDO);
    }

    /** A un asistente conocido el menú le aplica las reglas del agente: sin consentimiento, no. */
    @Test
    void elMenuAUnAsistenteSinConsentimientoNoSale() {
        Evento evento = crearEvento("sin-consentimiento-menu", 15, 2);
        asistentes.save(Asistente.registrar(evento.getId(), "Ana", TELEFONO, null, reloj.instant()));
        nosEscribio();

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Menú", OrigenEnvio.MENU, null))
                .motivo()).isEqualTo(MotivoDecision.SIN_CONSENTIMIENTO);
    }

    @Test
    void elMenuNoGastaElTopeDeLaAgendaYTieneElFrenoDeLasRespuestas() {
        conConsentimiento();  // tope_mensajes_dia = 2
        nosEscribio();
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Menú", OrigenEnvio.MENU, null))
                .esAutorizado()).isTrue();

        for (int i = 0; i < 29; i++) {
            gate.evaluar(SolicitudEnvio.texto(TELEFONO, "respuesta " + i, OrigenEnvio.AGENTE, null));
        }
        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "otro menú", OrigenEnvio.MENU, null))
                .motivo()).isEqualTo(MotivoDecision.TOPE_DIARIO);
    }

    /**
     * Alguien del equipo contesta desde /conversaciones: es una respuesta, no un envío nuestro.
     * Sale aunque la agenda haya gastado el tope y cuenta en el de respuestas.
     */
    @Test
    void laConsolaQueContestaEsUnaRespuestaYNoGastaElTope() {
        conConsentimiento();  // tope_mensajes_dia = 2
        nosEscribio();
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));
        gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.AGENDA, null));

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Te llamo en 5 minutos", OrigenEnvio.CONSOLA, null))
                .esAutorizado()).isTrue();
        assertThat(auditorias.findByAccionAndClaveOrderByOcurridoEnDesc(Acciones.RESPUESTA_AUTORIZADA, TELEFONO))
                .hasSize(1);
        // Una plantilla desde la consola sí es escribir en frío: sigue con el tope de siempre.
        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.CONSOLA, null))
                .motivo()).isEqualTo(MotivoDecision.TOPE_DIARIO);
    }

    @Test
    void laConsolaLeContestaAQuienTodaviaNoEsAsistenteSoloConTexto() {
        nosEscribio();

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "¡Hola! Soy Rosa del equipo", OrigenEnvio.CONSOLA, null))
                .esAutorizado()).isTrue();
        assertThat(gate.evaluar(SolicitudEnvio.plantilla(TELEFONO, PLANTILLA, OrigenEnvio.CONSOLA, null))
                .motivo()).isEqualTo(MotivoDecision.ASISTENTE_DESCONOCIDO);
    }

    @Test
    void laConsolaRespetaLaBaja() {
        nosEscribio();
        supresiones.save(new SupresionGlobal(TELEFONO, "SOLICITUD_USUARIO", "WHATSAPP", reloj.instant()));

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Hola", OrigenEnvio.CONSOLA, null))
                .resultado()).isEqualTo(Decision.Resultado.SUPRIMIDO);
    }

    /** Sin conversación no hay ventana: una persona tampoco puede escribirle texto en frío. */
    @Test
    void laConsolaSinVentanaNoSale() {
        conConsentimiento();

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "Hola", OrigenEnvio.CONSOLA, null))
                .motivo()).isEqualTo(MotivoDecision.VENTANA_CERRADA);
    }

    @Test
    void laConsolaTieneElFrenoDeLasRespuestas() {
        conConsentimiento();
        nosEscribio();
        for (int i = 0; i < 30; i++) {
            gate.evaluar(SolicitudEnvio.texto(TELEFONO, "respuesta " + i, OrigenEnvio.AGENTE, null));
        }

        assertThat(gate.evaluar(SolicitudEnvio.texto(TELEFONO, "una más", OrigenEnvio.CONSOLA, null))
                .motivo()).isEqualTo(MotivoDecision.TOPE_DIARIO);
    }

    private void conConsentimiento() {
        Evento evento = crearEvento("congreso", 15, 2);
        crearDiaFuturo(evento);
        Asistente ana = asistentes.save(Asistente.registrar(evento.getId(), "Ana Quispe", TELEFONO,
                null, reloj.instant()));
        consentimientos.save(new Consentimiento(ana.getId(), true, "v1", "Acepto", "190.0.0.1",
                CanalOrigen.LANDING, reloj.instant()));
    }

    /** Una respuesta solo sale si la persona nos escribió: hace falta su conversación. */
    private void nosEscribio() {
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, creado_en, actualizado_en)"
                + " values (?, ?, now(), now())").param(UUID.randomUUID()).param(TELEFONO).update();
    }

    private List<String> motivosAuditados() {
        return auditorias.findAll().stream()
                .filter(a -> Acciones.ENVIO_RECHAZADO.equals(a.getAccion())
                        || Acciones.ENVIO_DIFERIDO.equals(a.getAccion()))
                .map(Auditoria::getMotivo)
                .toList();
    }
}
