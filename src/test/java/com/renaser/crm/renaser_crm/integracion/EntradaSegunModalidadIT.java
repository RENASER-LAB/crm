package com.renaser.crm.renaser_crm.integracion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.AsistenteService;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Spec 047, B4 / AC-04: en una campaña VIRTUAL no hay puerta, así que no se programa la entrada con QR
 * ({@code entrada_evento}), ni al inscribirse ni al reemitir el ticket. En una PRESENCIAL sale como siempre.
 * Con un evento gratuito y uno de pago (AC-06). Los recordatorios y lo demás de la agenda no cambian.
 */
class EntradaSegunModalidadIT extends PruebaDeIntegracion {

    @Autowired AsistenteRepository asistentes;
    @Autowired AsistenteService asistenteService;
    @Autowired TicketService tickets;
    @Autowired RegistroMessagingContext registro;
    @Autowired DominioMessagingContextSource dominio;

    @BeforeEach
    void preparar() {
        registro.leerDelDominio(dominio);
    }

    @AfterEach
    void soltar() {
        registro.leerDelDominio(null);
    }

    record Caso(UUID asistente, UUID dia, UUID evento) {
    }

    Caso inscrito(String slug, String modalidad, boolean pago, boolean atribuido) {
        Evento e = crearEvento(slug, 15, 4);
        var dia = crearDia(e, LocalDate.now(zona).plusDays(3), LocalTime.of(19, 0), LocalTime.of(21, 0));
        UUID campana = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en,
                  acceso, precio, moneda, enlace_pago, modalidad)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, ?, ?, ?, ?, ?)
                """).params(campana, e.getId(), "Campaña " + slug, "cod-" + slug, ahora, ahora, pago ? "PAGO" : "GRATIS",
                pago ? new BigDecimal("30.00") : null, pago ? "PEN" : null, pago ? "https://pago.prueba" : null, modalidad).update();
        UUID ana = asistentes.save(Asistente.registrar(e.getId(), "Ana", "+51999" + Math.abs(slug.hashCode() % 1000000), null,
                reloj.instant())).getId();
        if (atribuido) {
            jdbc.sql("insert into crm.campana_atribucion (id, asistente_id, campana_id, canal, primera, desde_archivada, utm, creado_en)"
                    + " values (?, ?, ?, 'WHATSAPP', true, false, '{}', ?)").params(UUID.randomUUID(), ana, campana, ahora).update();
        }
        asistenteService.asegurarInscripcion(ana, dia.getId());
        return new Caso(ana, dia.getId(), e.getId());
    }

    long entradas(UUID asistente) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and plantilla = 'entrada_evento'")
                .param(asistente).query(Long.class).single();
    }

    long recordatorios(UUID asistente) {
        return jdbc.sql("select count(*) from crm.envio_programado where asistente_id = ? and plantilla <> 'entrada_evento'")
                .param(asistente).query(Long.class).single();
    }

    @Test
    @DisplayName("AC-04: inscripción en una campaña VIRTUAL gratuita no programa ninguna entrada")
    void virtualGratisSinEntrada() {
        Caso c = inscrito("virtual-gratis", "VIRTUAL", false, true);

        tickets.emitir(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isZero();
    }

    @Test
    @DisplayName("AC-04 y AC-06: lo mismo en una VIRTUAL de pago, y al reemitir el ticket tampoco sale entrada")
    void virtualDePagoSinEntradaNiReemision() {
        Caso c = inscrito("virtual-pago", "VIRTUAL", true, true);

        tickets.emitir(c.asistente(), c.dia());
        tickets.reemitirVigentes(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isZero();
    }

    @Test
    @DisplayName("sin atribución, un evento cuyas campañas son todas virtuales tampoco manda entrada")
    void sinAtribucionTodasVirtuales() {
        Caso c = inscrito("virtual-sin-atribucion", "VIRTUAL", false, false);

        tickets.emitir(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isZero();
    }

    @Test
    @DisplayName("AC-04: en una PRESENCIAL la entrada se programa como hoy (gratuita y de pago)")
    void presencialConEntrada() {
        Caso gratis = inscrito("presencial-gratis", "PRESENCIAL", false, true);
        Caso pago = inscrito("presencial-pago", "PRESENCIAL", true, true);

        tickets.emitir(gratis.asistente(), gratis.dia());
        tickets.emitir(pago.asistente(), pago.dia());

        assertThat(entradas(gratis.asistente())).isEqualTo(1);
        assertThat(entradas(pago.asistente())).isEqualTo(1);
    }

    @Test
    @DisplayName("MIXTA conserva el QR: solo lo puramente virtual lo pierde")
    void mixtaConEntrada() {
        Caso c = inscrito("mixta", "MIXTA", false, true);

        tickets.emitir(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isEqualTo(1);
    }

    void campanaAdicional(UUID evento, String modalidad, String codigo) {
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en, acceso, modalidad)
                values (?, ?, ?, ?, 'ACTIVA', 'prueba', ?, ?, 'GRATIS', ?)
                """).params(UUID.randomUUID(), evento, "Otra " + codigo, codigo, ahora, ahora, modalidad).update();
    }

    @Test
    @DisplayName("un evento de pago con una campaña PRESENCIAL y otra VIRTUAL: manda la de la atribución (presencial → hay entrada)")
    void manda_la_atribuida_presencial() {
        Caso c = inscrito("mixto-presencial", "PRESENCIAL", true, true);
        campanaAdicional(c.evento(), "VIRTUAL", "otra-virtual");

        tickets.emitir(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isEqualTo(1);
    }

    @Test
    @DisplayName("lo mismo al revés: atribuida a la VIRTUAL aunque haya otra presencial, no hay entrada")
    void manda_la_atribuida_virtual() {
        Caso c = inscrito("mixto-virtual", "VIRTUAL", true, true);
        campanaAdicional(c.evento(), "PRESENCIAL", "otra-presencial");

        tickets.emitir(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isZero();
    }

    @Test
    @DisplayName("sin atribución y con una campaña presencial entre las vigentes, hay entrada (no se quita a quien venía por la presencial)")
    void sinAtribucionConUnaPresencial() {
        Caso c = inscrito("sin-atribucion-mixto", "VIRTUAL", true, false);
        campanaAdicional(c.evento(), "PRESENCIAL", "otra-presencial-2");

        tickets.emitir(c.asistente(), c.dia());

        assertThat(entradas(c.asistente())).isEqualTo(1);
    }
}
