package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.AsistenteDetalle;
import com.renaser.crm.renaser_crm.api.dto.AsistentePage;
import com.renaser.crm.renaser_crm.api.dto.AsistenteResumen;
import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.InscripcionDia;
import com.renaser.crm.renaser_crm.attendee.InscripcionDiaRepository;
import com.renaser.crm.renaser_crm.attendee.PoliticaEntrada;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.ticketing.Escaneo;
import com.renaser.crm.renaser_crm.ticketing.EscaneoRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lecturas de la consola (P3): lista con filtros y detalle con historial. */
@Service
public class AsistenteConsultaService {

    private static final int TAMANO_MAXIMO = 200;

    private final AsistenteRepository asistentes;
    private final InscripcionDiaRepository inscripciones;
    private final DiaEventoRepository dias;
    private final EscaneoRepository escaneos;
    private final EnviosLookup envios;
    private final PoliticaEntrada politica;

    public AsistenteConsultaService(AsistenteRepository asistentes,
                                    InscripcionDiaRepository inscripciones,
                                    DiaEventoRepository dias, EscaneoRepository escaneos,
                                    EnviosLookup envios,
                                    PoliticaEntrada politica) {
        this.asistentes = asistentes;
        this.inscripciones = inscripciones;
        this.dias = dias;
        this.escaneos = escaneos;
        this.envios = envios;
        this.politica = politica;
    }

    @Transactional(readOnly = true)
    public AsistentePage listar(UUID eventoId, String q, Estado estado, int page, int size) {
        int tamano = Math.clamp(size, 1, TAMANO_MAXIMO);
        Page<Asistente> pagina = asistentes.findAll(filtro(eventoId, q, estado),
                PageRequest.of(Math.max(page, 0), tamano, Sort.by("creadoEn").descending()));

        Map<UUID, List<LocalDate>> fechas = fechasPorAsistente(
                pagina.getContent().stream().map(Asistente::getId).toList());

        List<AsistenteResumen> items = pagina.getContent().stream()
                .map(a -> new AsistenteResumen(a.getId(), a.getNombre(),
                        a.getTelefonoNormalizado(),
                        Telefonos.enmascarar(a.getTelefonoNormalizado()), a.getEstado(),
                        fechas.getOrDefault(a.getId(), List.of()), a.getUltimoContacto(),
                        a.isRequierePago() && !politica.puedeTenerEntrada(a.getId())))
                .toList();
        return new AsistentePage(items, pagina.getTotalElements());
    }

    @Transactional(readOnly = true)
    public AsistenteDetalle detalle(UUID asistenteId) {
        Asistente asistente = asistentes.findById(asistenteId).orElseThrow(
                () -> new RecursoNoEncontradoException("No existe el asistente " + asistenteId));

        List<LocalDate> fechas = fechasPorAsistente(List.of(asistenteId))
                .getOrDefault(asistenteId, List.of());
        List<AsistenteDetalle.EscaneoResumen> resumenEscaneos =
                escaneos.findByAsistenteIdOrderByEscaneadoEnAsc(asistenteId).stream()
                        .map(e -> new AsistenteDetalle.EscaneoResumen(e.getDiaEventoId(),
                                e.getEscaneadoEn(), e.getModo()))
                        .toList();

        return new AsistenteDetalle(asistente.getId(), asistente.getNombre(),
                asistente.getTelefonoNormalizado(),
                Telefonos.enmascarar(asistente.getTelefonoNormalizado()), asistente.getEstado(),
                fechas, asistente.getUltimoContacto(), envios.deAsistente(asistenteId),
                resumenEscaneos);
    }

    private Specification<Asistente> filtro(UUID eventoId, String q, Estado estado) {
        return (root, consulta, cb) -> {
            List<Predicate> predicados = new ArrayList<>();
            if (eventoId != null) {
                predicados.add(cb.equal(root.get("eventoId"), eventoId));
            }
            if (estado != null) {
                predicados.add(cb.equal(root.get("estado"), estado));
            }
            if (q != null && !q.isBlank()) {
                String texto = q.trim();
                predicados.add(cb.or(
                        cb.like(cb.lower(root.get("nombre")), "%" + texto.toLowerCase() + "%"),
                        cb.like(root.get("telefonoNormalizado"), "%" + texto + "%"),
                        cb.like(cb.lower(root.get("email")), "%" + texto.toLowerCase() + "%")));
            }
            return cb.and(predicados.toArray(new Predicate[0]));
        };
    }

    private Map<UUID, List<LocalDate>> fechasPorAsistente(List<UUID> asistenteIds) {
        if (asistenteIds.isEmpty()) {
            return Map.of();
        }
        List<InscripcionDia> filas = inscripciones.findByAsistenteIdIn(asistenteIds);
        Map<UUID, LocalDate> fechaDeDia = new HashMap<>();
        dias.findByIdIn(filas.stream().map(InscripcionDia::getDiaEventoId).distinct().toList())
                .forEach(d -> fechaDeDia.put(d.getId(), d.getFecha()));

        Map<UUID, List<LocalDate>> resultado = new HashMap<>();
        for (InscripcionDia fila : filas) {
            LocalDate fecha = fechaDeDia.get(fila.getDiaEventoId());
            if (fecha != null) {
                resultado.computeIfAbsent(fila.getAsistenteId(), k -> new ArrayList<>()).add(fecha);
            }
        }
        resultado.values().forEach(java.util.Collections::sort);
        return resultado;
    }

    /** Días a los que está inscrito, para validar un reenvío de QR. */
    @Transactional(readOnly = true)
    public List<DiaEvento> diasDe(UUID asistenteId) {
        List<UUID> ids = inscripciones.findByAsistenteId(asistenteId).stream()
                .map(InscripcionDia::getDiaEventoId)
                .toList();
        return ids.isEmpty() ? List.of() : dias.findByIdIn(ids);
    }

    /** Escaneos de un asistente, para el detalle. */
    @Transactional(readOnly = true)
    public List<Escaneo> escaneosDe(UUID asistenteId) {
        return escaneos.findByAsistenteIdOrderByEscaneadoEnAsc(asistenteId);
    }
}
