package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.PanelIndicadores;
import com.renaser.crm.renaser_crm.api.dto.PanelIndicadores.Clave;
import com.renaser.crm.renaser_crm.api.dto.PanelIndicadores.Indicador;
import com.renaser.crm.renaser_crm.api.dto.PanelPeriodo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Las cifras de Inicio (specs/004). Los días son de Lima ({@code renaser.zona-horaria}) y «hoy»
 * sale del {@link Clock} de la aplicación.
 */
@Service
public class PanelService {

    private final PanelLector lector;
    private final ConversacionConsultaService conversaciones;
    private final Clock reloj;
    private final ZoneId zona;

    public PanelService(PanelLector lector, ConversacionConsultaService conversaciones, Clock reloj, ZoneId zona) {
        this.lector = lector;
        this.conversaciones = conversaciones;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** Las 4 tarjetas de arriba (T018). */
    public PanelIndicadores indicadores(PanelPeriodo periodo) {
        LocalDate hoy = LocalDate.now(reloj.withZone(zona));
        PanelPeriodo.Rango actual = periodo.actual(hoy);
        PanelPeriodo.Rango anterior = periodo.anterior(hoy);

        // Una sola lectura para los dos bloques: el primer contacto de cada teléfono no depende del corte.
        Instant corte = actual.inicio(zona);
        List<Instant> primeros = lector.primerosContactos(anterior.inicio(zona), actual.fin(zona));
        long leads = primeros.stream().filter(t -> !t.isBefore(corte)).count();

        // El mismo criterio que el contador de la bandeja y la campana: lo decide la bandeja.
        long necesitan = conversaciones.filtrar(FiltroConversaciones.soloTexto(null, true), 0, 1).total();

        Indicador asistencia = lector.ultimoEventoEmpezado(hoy)
                .map(e -> new Indicador(Clave.ASISTENCIA_ULTIMO_EVENTO, lector.escaneados(e.id()), null, null,
                        lector.registrados(e.id()), e.id(), e.nombre()))
                .orElse(Indicador.sinAnterior(Clave.ASISTENCIA_ULTIMO_EVENTO, 0));

        return new PanelIndicadores(actual.desde(), actual.hasta(), List.of(
                Indicador.conAnterior(Clave.LEADS_NUEVOS, leads, primeros.size() - leads),
                Indicador.sinAnterior(Clave.NECESITAN_PERSONA, necesitan),
                Indicador.conAnterior(Clave.INSCRITOS,
                        lector.inscritos(actual.inicio(zona), actual.fin(zona)),
                        lector.inscritos(anterior.inicio(zona), anterior.fin(zona))),
                asistencia));
    }
}
