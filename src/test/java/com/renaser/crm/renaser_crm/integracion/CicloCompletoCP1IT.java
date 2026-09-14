package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.devsupport.demo.DemoHarness;
import com.renaser.crm.renaser_crm.scheduling.application.EnvioWorker;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoRepository;
import com.renaser.crm.renaser_crm.shared.events.EstadoAsistente;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * CP1 — el esqueleto andante, verificado en vez de mirado en el log.
 *
 * <pre>
 *   registro -> AsistenteRegistrado -> confirmacion
 *   confirmacion (P2) -> AsistenteConfirmado + TicketEmitido
 *        -> recordatorio -> ubicacion -> qr -> encuesta
 * </pre>
 *
 * <p><b>Nota sobre la inconsistencia de CP1</b> ({@code docs/13-plan-integracion.md}): el plan
 * pide ver las cuatro líneas a partir de un solo {@code POST /api/intake}, pero por contrato el
 * recordatorio depende de {@code AsistenteConfirmado} y el QR de {@code TicketEmitido}, que
 * publica P2. Aquí se disparan esos eventos desde el harness —no se autoconfirma nada en
 * producción— y se comprueba el orden real.
 */
class CicloCompletoCP1IT extends BaseIntegracion {

    /** Evento que empieza dentro de 2 h: nada vence todavía salvo la confirmación. */
    private static final int MINUTOS_HASTA_INICIO = 120;

    @Autowired
    private DemoHarness harness;

    @Autowired
    private EnvioWorker worker;

    @Autowired
    private EnvioProgramadoRepository agenda;

    @Autowired
    private WhatsAppGateway gateway;

    private GatewayGrabador grabador;
    private EventConfig config;

    @BeforeEach
    void preparar() {
        grabador = (GatewayGrabador) gateway;
        grabador.limpiar();
        config = harness.prepararEventoInminente(MINUTOS_HASTA_INICIO, 2);
    }

    @Test
    @DisplayName("el registro programa la confirmacion y el worker la envia")
    void registroProduceConfirmacion() {
        UUID asistenteId = harness.registrar("María", telefonoUnico(), config);

        assertThat(plantillasDe(asistenteId)).containsExactly("confirmacion_registro");

        worker.despachar();

        assertThat(grabador.plantillasEnOrden()).contains("confirmacion_registro");
        assertThat(estadoDe(asistenteId, "confirmacion_registro")).isEqualTo(EstadoEnvio.ENVIADO);
    }

    @Test
    @DisplayName("confirmar programa recordatorios, ubicacion, encuesta y QR en el orden del contrato")
    void confirmarProgramaElRestoDelCiclo() {
        UUID asistenteId = harness.registrar("María", telefonoUnico(), config);

        harness.confirmar(asistenteId, config);

        // El orden es el de send_at: primero los recordatorios, luego el QR, al final la encuesta.
        assertThat(plantillasDe(asistenteId)).containsExactly(
                "confirmacion_registro",
                "recordatorio_evento",
                "recordatorio_evento",
                "ubicacion_evento",
                "qr_acceso",
                "encuesta_post_evento");
    }

    @Test
    @DisplayName("procesar el mismo evento dos veces no duplica la agenda")
    void eventoRepetidoNoDuplicaEnvios() {
        UUID asistenteId = harness.registrar("María", telefonoUnico(), config);
        int antes = plantillasDe(asistenteId).size();

        harness.confirmar(asistenteId, config);
        int trasPrimera = plantillasDe(asistenteId).size();
        harness.confirmar(asistenteId, config);

        assertThat(trasPrimera).isGreaterThan(antes);
        assertThat(plantillasDe(asistenteId)).hasSize(trasPrimera);
    }

    @Test
    @DisplayName("NO_PODRE: los pendientes de esa persona pasan a CANCELADO y no salen")
    void cancelarVaciaLaAgenda() {
        UUID asistenteId = harness.registrar("María", telefonoUnico(), config);
        harness.confirmar(asistenteId, config);
        worker.despachar();
        grabador.limpiar();

        harness.cambiarEstado(asistenteId, EstadoAsistente.CONFIRMADO, EstadoAsistente.CANCELADO);

        assertThat(agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId))
                .filteredOn(fila -> fila.getEstado() != EstadoEnvio.ENVIADO)
                .isNotEmpty()
                .allMatch(fila -> fila.getEstado() == EstadoEnvio.CANCELADO);

        worker.despachar();
        assertThat(grabador.envios()).isEmpty();
    }

    @Test
    @DisplayName("BAJA cancela igual que CANCELADO, y lo ya enviado no se toca")
    void bajaCancelaPendientesSinTocarLoEnviado() {
        UUID asistenteId = harness.registrar("María", telefonoUnico(), config);
        worker.despachar();
        harness.confirmar(asistenteId, config);

        harness.cambiarEstado(asistenteId, EstadoAsistente.CONFIRMADO, EstadoAsistente.BAJA);

        List<EnvioProgramadoEntity> filas = agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId);
        assertThat(filas).anyMatch(f -> f.getEstado() == EstadoEnvio.ENVIADO);
        assertThat(filas).filteredOn(f -> f.getEstado() != EstadoEnvio.ENVIADO)
                .allMatch(f -> f.getEstado() == EstadoEnvio.CANCELADO);
    }

    /**
     * Quien se registra despues de la hora del QR no se puede quedar sin el: el envio
     * calculado ya paso, asi que se manda ahora. Es la diferencia entre entrar al evento y
     * quedarse en la puerta.
     */
    @Test
    @DisplayName("registro tardio: el QR se reprograma a ahora en vez de perderse")
    void registroTardioNoPierdeElQr() {
        // El evento arranca antes de que toque el QR: qr_min sale del vault, no de una constante.
        EventConfig inminente = harness.prepararEventoInminente(Math.max(1, config.qrMin() - 1), 2);
        UUID asistenteId = harness.registrar("Tardio", telefonoUnico(), inminente);

        harness.confirmar(asistenteId, inminente);

        EnvioProgramadoEntity qr = agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId).stream()
                .filter(f -> f.getPlantilla().equals("qr_acceso"))
                .findFirst()
                .orElseThrow();
        assertThat(qr.isTarde()).isTrue();

        worker.despachar();
        assertThat(grabador.plantillasEnOrden()).contains("qr_acceso");
    }

    private List<String> plantillasDe(UUID asistenteId) {
        return agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId).stream()
                .map(EnvioProgramadoEntity::getPlantilla)
                .toList();
    }

    private EstadoEnvio estadoDe(UUID asistenteId, String plantilla) {
        return agenda.findByAsistenteIdOrderBySendAtAsc(asistenteId).stream()
                .filter(f -> f.getPlantilla().equals(plantilla))
                .map(EnvioProgramadoEntity::getEstado)
                .findFirst()
                .orElseThrow();
    }

    /** Cada prueba usa un número distinto: la conversación es única por teléfono. */
    private static String telefonoUnico() {
        return "+5198" + String.format("%07d", Math.abs(UUID.randomUUID().hashCode() % 10_000_000));
    }
}
