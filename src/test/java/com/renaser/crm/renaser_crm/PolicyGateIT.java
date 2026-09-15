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

    private void conConsentimiento() {
        Evento evento = crearEvento("congreso", 15, 2);
        crearDiaFuturo(evento);
        Asistente ana = asistentes.save(Asistente.registrar(evento.getId(), "Ana Quispe", TELEFONO,
                null, reloj.instant()));
        consentimientos.save(new Consentimiento(ana.getId(), true, "v1", "Acepto", "190.0.0.1",
                CanalOrigen.LANDING, reloj.instant()));
    }

    private List<String> motivosAuditados() {
        return auditorias.findAll().stream()
                .filter(a -> Acciones.ENVIO_RECHAZADO.equals(a.getAccion())
                        || Acciones.ENVIO_DIFERIDO.equals(a.getAccion()))
                .map(Auditoria::getMotivo)
                .toList();
    }
}
