package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContext;

/**
 * Quien está inscrito en varios eventos y escribe texto suelto habla del próximo, no del último en
 * que se apuntó. Regresión: el bot contestaba «¿dónde es?» con la sede del jueves a quien iba el
 * martes, porque se tomaba el registro más reciente.
 */
class InscritoEnVariosEventosIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999111222";

    @Autowired
    private DominioMessagingContextSource contextos;

    @Autowired
    private AsistenteRepository asistentes;

    @Test
    @DisplayName("el texto suelto va al evento mas proximo aunque se apuntara despues a otro")
    void elProximoEventoGana() {
        Evento martes = conDia("martes", 2);
        Evento jueves = conDia("jueves", 4);
        inscribir(martes, reloj.instant().minusSeconds(3600));
        inscribir(jueves, reloj.instant()); // el registro más reciente

        MessagingContext contexto = contextos.porTelefono(TELEFONO).orElseThrow();

        assertThat(contexto.evento().slug()).isEqualTo("martes");
    }

    @Test
    @DisplayName("si ya pasaron todos, el registro mas reciente, como antes")
    void sinEventosProximosElMasReciente() {
        Evento viejo = conDia("viejo", -10);
        Evento menosViejo = conDia("menos-viejo", -3);
        inscribir(viejo, reloj.instant().minusSeconds(3600));
        inscribir(menosViejo, reloj.instant());

        assertThat(contextos.porTelefono(TELEFONO).orElseThrow().evento().slug()).isEqualTo("menos-viejo");
    }

    private Evento conDia(String slug, int enDias) {
        Evento evento = crearEvento(slug, 15, 8);
        crearDia(evento, LocalDate.now(zona).plusDays(enDias), LocalTime.of(19, 0), LocalTime.of(21, 0));
        return evento;
    }

    private void inscribir(Evento evento, java.time.Instant cuando) {
        asistentes.save(Asistente.registrar(evento.getId(), "Ana", TELEFONO, null, cuando));
    }
}
