package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.InteresadoPage;
import com.renaser.crm.renaser_crm.api.dto.InteresadoResumen;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.attendee.Interesado;
import com.renaser.crm.renaser_crm.attendee.Interesados;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Los interesados, para la consola ({@code /interesados}): quién escribió o preguntó y todavía no
 * se inscribió, del contacto más reciente al más antiguo.
 *
 * <p>Mismas condiciones que {@link EventosAdminController}: detrás de la clave del panel
 * ({@code /api/admin*} en el {@code basic_auth} de Caddy) y apagado sin
 * {@code RENASER_GESTION_EVENTOS}.
 *
 * <p>El teléfono sale enmascarado, como en Conversaciones; para escribirle, el equipo abre su
 * conversación ({@code conversacionId}), que es donde además se ve si la ventana sigue abierta.
 */
@RestController
@RequestMapping("/api/admin/interesados")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class InteresadosAdminController {

    private final Interesados interesados;
    private final EventoRepository eventos;
    private final WhatsAppLector whatsapp;

    public InteresadosAdminController(Interesados interesados, EventoRepository eventos, WhatsAppLector whatsapp) {
        this.interesados = interesados;
        this.eventos = eventos;
        this.whatsapp = whatsapp;
    }

    /**
     * @param temperatura      FRIO, TIBIO o CALIENTE; sin ella, todas
     * @param soloSinConvertir por defecto true: los que ya se inscribieron dejan de ser trabajo
     */
    @GetMapping
    @Transactional(readOnly = true)
    public InteresadoPage listar(@RequestParam(required = false) UUID eventoId,
                                 @RequestParam(required = false) String temperatura,
                                 @RequestParam(defaultValue = "true") boolean soloSinConvertir) {
        List<Interesado> lista = interesados.listar(eventoId, temperatura(temperatura), soloSinConvertir);

        Map<UUID, String> nombreEvento = eventos.findAllById(lista.stream().map(Interesado::getEventoId)
                        .filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(Evento::getId, Evento::getNombre));
        // Una lectura para toda la lista, como en Conversaciones.
        Map<String, UUID> conversacion = lista.isEmpty() ? Map.of()
                : whatsapp.conversaciones().stream()
                        .filter(c -> c.telefonoNormalizado() != null)
                        .collect(Collectors.toMap(WhatsAppLector.Conversacion::telefonoNormalizado,
                                WhatsAppLector.Conversacion::id, (a, b) -> a));

        List<InteresadoResumen> items = lista.stream()
                .map(i -> new InteresadoResumen(i.getId(), Telefonos.enmascarar(i.getTelefonoNormalizado()),
                        i.getNombre(), i.getEventoId(),
                        i.getEventoId() == null ? null : nombreEvento.get(i.getEventoId()),
                        i.getOrigen(), i.getTemperatura().name(), i.getPrimerContacto(), i.getUltimoContacto(),
                        i.getConvertidoEn(), i.getAsistenteId(), conversacion.get(i.getTelefonoNormalizado())))
                .toList();

        Map<String, Long> conteos = interesados.conteos(eventoId, soloSinConvertir).entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().name(), Map.Entry::getValue, (a, b) -> a,
                        LinkedHashMap::new));
        return new InteresadoPage(items, items.size(), conteos);
    }

    private static Temperatura temperatura(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        try {
            return Temperatura.valueOf(valor.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Temperatura desconocida: " + valor + " (valen FRIO, TIBIO, CALIENTE)");
        }
    }
}
