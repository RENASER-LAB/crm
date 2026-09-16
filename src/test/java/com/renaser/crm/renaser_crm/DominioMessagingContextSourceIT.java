package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.InscripcionDia;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * La implementación real del puerto que P1 necesita para poder mandar un mensaje.
 *
 * <p>Se instancia a mano en vez de inyectarla: bajo el perfil {@code test} manda el
 * {@code RegistroMessagingContext} en memoria, que es {@code @Primary} para no romper los IT de
 * P1. Esta clase existe justamente para que la que corre en producción tenga cobertura propia.
 */
class DominioMessagingContextSourceIT extends PruebaDeIntegracion {

    @Autowired
    private DominioMessagingContextSource fuente;

    @Autowired
    private com.renaser.crm.renaser_crm.attendee.AsistenteRepository asistentes;

    @Autowired
    private com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository inscripciones;

    @Test
    @DisplayName("devuelve nombre, teléfono, evento, días e inscripción")
    void devuelveElContextoCompleto() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = inscribir(evento, dia, "Ana Quispe", "+51999888777");

        MessagingContext contexto = fuente.loadForMessaging(ana.getId()).orElseThrow();

        assertThat(contexto.nombre()).isEqualTo("Ana Quispe");
        assertThat(contexto.telefonoE164()).isEqualTo("+51999888777");
        assertThat(contexto.evento().slug()).isEqualTo("congreso");
        assertThat(contexto.dias()).extracting(MessagingContext.Dia::id).containsExactly(dia.getId());
        assertThat(contexto.inscripcion().estado()).isEqualTo(Estado.REGISTRADO);
        assertThat(contexto.inscripcion().dias()).containsExactly(dia.getId());
    }

    @Test
    @DisplayName("los días del contexto son los del evento, no sólo los inscritos")
    void llevaTodosLosDiasDelEvento() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento lunes = crearDia(evento, LocalDate.now(zona).plusDays(2),
                LocalTime.of(9, 0), LocalTime.of(18, 0));
        DiaEvento martes = crearDia(evento, LocalDate.now(zona).plusDays(3),
                LocalTime.of(9, 0), LocalTime.of(18, 0));
        Asistente ana = inscribir(evento, lunes, "Ana Quispe", "+51999888777");

        MessagingContext contexto = fuente.loadForMessaging(ana.getId()).orElseThrow();

        // Todos los días: las plantillas de horario hablan del evento entero.
        assertThat(contexto.dias()).extracting(MessagingContext.Dia::id)
                .containsExactly(lunes.getId(), martes.getId());
        // La inscripción, sólo el suyo.
        assertThat(contexto.inscripcion().dias()).containsExactly(lunes.getId());
    }

    @Test
    @DisplayName("resuelve por teléfono, que es lo único que trae el webhook de Meta")
    void resuelvePorTelefono() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = inscribir(evento, dia, "Ana Quispe", "+51999888777");

        assertThat(fuente.porTelefono("+51999888777").map(MessagingContext::asistenteId))
                .contains(ana.getId());
    }

    @Test
    @DisplayName("normaliza el número antes de buscar: del webhook llega sin el +")
    void normalizaAntesDeBuscar() {
        Evento evento = crearEvento("congreso", 15, 4);
        DiaEvento dia = crearDiaFuturo(evento);
        Asistente ana = inscribir(evento, dia, "Ana Quispe", "+51999888777");

        assertThat(fuente.porTelefono("51999888777").map(MessagingContext::asistenteId))
                .contains(ana.getId());
        assertThat(fuente.porTelefono("999 888 777").map(MessagingContext::asistenteId))
                .contains(ana.getId());
    }

    @Test
    @DisplayName("un número que no existe o no se puede leer devuelve vacío, no revienta")
    void loDesconocidoDevuelveVacio() {
        assertThat(fuente.porTelefono("+51900000000")).isEmpty();
        assertThat(fuente.porTelefono("no-es-un-telefono")).isEmpty();
        assertThat(fuente.porTelefono(null)).isEmpty();
        assertThat(fuente.loadForMessaging(UUID.randomUUID())).isEmpty();
        assertThat(fuente.loadForMessaging(null)).isEmpty();
    }

    @Test
    @DisplayName("con el mismo número en dos eventos gana el registro más reciente")
    void ganaElRegistroMasReciente() {
        Evento viejo = crearEvento("congreso", 15, 4);
        inscribir(viejo, crearDiaFuturo(viejo), "Ana Quispe", "+51999888777");

        Evento nuevo = crearEvento("taller", 15, 4);
        Asistente enNuevo = inscribir(nuevo, crearDiaFuturo(nuevo), "Ana Quispe", "+51999888777");

        Optional<MessagingContext> contexto = fuente.porTelefono("+51999888777");

        assertThat(contexto.map(c -> c.evento().slug())).contains("taller");
        assertThat(contexto.map(MessagingContext::asistenteId)).contains(enNuevo.getId());
    }

    private Asistente inscribir(Evento evento, DiaEvento dia, String nombre, String telefono) {
        Asistente asistente = asistentes.save(
                Asistente.registrar(evento.getId(), nombre, telefono, null, reloj.instant()));
        inscripciones.save(new InscripcionDia(asistente.getId(), dia.getId(), reloj.instant()));
        return asistente;
    }
}
