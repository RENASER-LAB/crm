package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.RecordatorioInscripcion;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * El «¿seguimos?» de una inscripción por WhatsApp a medias, de punta a punta: sale una vez, por
 * el camino de salida de siempre, y no sale cuando no toca.
 *
 * <p>El paso del tiempo se simula moviendo hacia atrás {@code actualizado_en} de la inscripción y
 * el último entrante de la conversación: el reloj de la aplicación es el del sistema.
 */
class RecordatorioInscripcionIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51911222333";
    private static final String ENLACE = "Hola, quiero mi entrada (alto-rendimiento-26)";

    @Autowired
    private InscripcionPorChat inscripcion;

    @Autowired
    private RecordatorioInscripcion recordatorio;

    private Evento evento;

    @BeforeEach
    void evento() {
        evento = crearEvento("alto-rendimiento-26", 15, 4);
        evento.permitirInscripcionPorWhatsApp(true);
        evento = eventos.save(evento);
        crearDiaFuturo(evento);
    }

    @Test
    @DisplayName("tras 2 h callada, con la ventana abierta, sale un solo recordatorio")
    void saleUnaSolaVez() {
        empezarHace(Duration.ofHours(3));

        assertThat(recordatorio.ejecutar()).isEqualTo(1);
        assertThat(recordatorio.ejecutar()).isZero();

        assertThat(salientes()).singleElement().asString()
                .contains("¿Seguimos con tu inscripción a *Evento alto-rendimiento-26*?")
                .contains("nombre y apellido");
        assertThat(jdbc.sql("select recordado_en from crm.inscripcion_chat").query(Timestamp.class).single())
                .isNotNull();
    }

    @Test
    @DisplayName("en el paso del consentimiento la llama por su nombre y le pide el SI, ACEPTO")
    void enElConsentimiento() {
        inscripcion.atender(TELEFONO, ENLACE);
        inscripcion.atender(TELEFONO, "María Pérez");
        retroceder(Duration.ofHours(3));

        assertThat(recordatorio.ejecutar()).isEqualTo(1);
        assertThat(salientes()).singleElement().asString().contains("¡Hola, María!").contains("SÍ, ACEPTO");
    }

    @Test
    @DisplayName("no sale antes de las 2 h")
    void noAntesDeTiempo() {
        empezarHace(Duration.ofMinutes(90));

        assertThat(recordatorio.ejecutar()).isZero();
        assertThat(salientes()).isEmpty();
    }

    @Test
    @DisplayName("no sale para una inscripcion caducada")
    void noSiCaducó() {
        empezarHace(Duration.ofHours(25));

        assertThat(recordatorio.ejecutar()).isZero();
        assertThat(salientes()).isEmpty();
    }

    @Test
    @DisplayName("no sale si a la ventana le queda menos de 1 h")
    void noConLaVentanaPorCerrar() {
        inscripcion.atender(TELEFONO, ENLACE);
        conversacion(Duration.ofMinutes(23 * 60 + 30));
        jdbc.sql("update crm.inscripcion_chat set actualizado_en = ?")
                .param(Timestamp.from(reloj.instant().minus(Duration.ofHours(3)))).update();

        assertThat(recordatorio.ejecutar()).isZero();
        assertThat(salientes()).isEmpty();
    }

    @Test
    @DisplayName("no sale si la persona escribio hace poco, aunque el paso sea viejo")
    void noSiSigueEscribiendo() {
        inscripcion.atender(TELEFONO, ENLACE);
        conversacion(Duration.ofMinutes(10));
        jdbc.sql("update crm.inscripcion_chat set actualizado_en = ?")
                .param(Timestamp.from(reloj.instant().minus(Duration.ofHours(3)))).update();

        assertThat(recordatorio.ejecutar()).isZero();
    }

    @Test
    @DisplayName("a un numero que pidio la baja no le sale, y no se vuelve a intentar")
    void respetaLaBaja() {
        empezarHace(Duration.ofHours(3));
        jdbc.sql("insert into crm.supresion_global (id, telefono_normalizado, motivo, origen, creado_en)"
                        + " values (?, ?, 'SOLICITUD_USUARIO', 'WHATSAPP', ?)")
                .param(UUID.randomUUID()).param(TELEFONO).param(Timestamp.from(reloj.instant())).update();

        assertThat(recordatorio.ejecutar()).isZero();
        assertThat(recordatorio.ejecutar()).isZero();
        assertThat(salientes()).isEmpty();
        // Lo frenó el gate (una vez: el segundo pase ya no lo intenta).
        assertThat(jdbc.sql("select count(*) from crm.auditoria where motivo = 'SUPRIMIDO'")
                .query(Long.class).single()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ apoyo

    /** Empezó la inscripción (y escribió por última vez) hace {@code hace}. */
    private void empezarHace(Duration hace) {
        inscripcion.atender(TELEFONO, ENLACE);
        retroceder(hace);
    }

    private void retroceder(Duration hace) {
        jdbc.sql("update crm.inscripcion_chat set actualizado_en = ?")
                .param(Timestamp.from(reloj.instant().minus(hace))).update();
        conversacion(hace);
    }

    private void conversacion(Duration desdeUltimoEntrante) {
        Timestamp ultimo = Timestamp.from(reloj.instant().minus(desdeUltimoEntrante));
        jdbc.sql("delete from crm.conversacion").update();
        jdbc.sql("insert into crm.conversacion (id, telefono_normalizado, ultimo_entrante_en, creado_en, actualizado_en)"
                        + " values (?, ?, ?, ?, ?)")
                .param(UUID.randomUUID()).param(TELEFONO).param(ultimo).param(ultimo).param(ultimo).update();
    }

    private List<String> salientes() {
        // Lo que de verdad salió: un envío frenado por el gate también queda en el historial.
        return jdbc.sql("select texto from crm.mensaje where direccion = 'SALIENTE' and texto is not null"
                        + " and (estado is null or estado not in ('RECHAZADO', 'SUPRIMIDO', 'DIFERIDO', 'FAILED'))")
                .query(String.class).list();
    }
}
