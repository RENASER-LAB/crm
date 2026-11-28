package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.citas.dominio.Bloqueo;
import com.renaser.crm.renaser_crm.citas.dominio.ModoDeCobro;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import com.renaser.crm.renaser_crm.citas.dominio.Tramo;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Agendas de citas uno a uno (spec 040, C7, FR-15, FR-16, FR-28 y FR-29): alta, edición, archivar, tramos semanales, bloqueos y activar.
 * Una agenda nace inactiva; no se activa si le falta el número o alguna de sus cinco plantillas ({@link PlantillasDeAgenda}).
 */
@Service
public class GestionAgendas {

    /** Lo que la consola manda de una agenda. {@code null} en lo opcional = el valor por defecto. */
    public record Datos(String nombre, String responsable, Integer duracionMin, String enlaceVideollamada, UUID eventoId, UUID cuentaId,
                        String zona, Integer anticipacionHoras, Integer diasAdelante, Integer avisoLargoMin, Integer avisoCortoMin,
                        String textoPreparacion, Integer preparacionMinAntes, List<String> frases, Map<String, String> plantillas,
                        Map<String, String> textos, ModoDeCobro cobro, BigDecimal precio, UUID cobroCampanaId, Boolean agenteSoloTrasEvento) {

        /** Sin el ajuste del agente: al crear vale el valor por defecto (sí) y al editar no cambia. */
        public Datos(String nombre, String responsable, Integer duracionMin, String enlaceVideollamada, UUID eventoId, UUID cuentaId, String zona,
                     Integer anticipacionHoras, Integer diasAdelante, Integer avisoLargoMin, Integer avisoCortoMin, String textoPreparacion,
                     Integer preparacionMinAntes, List<String> frases, Map<String, String> plantillas, Map<String, String> textos,
                     ModoDeCobro cobro, BigDecimal precio, UUID cobroCampanaId) {
            this(nombre, responsable, duracionMin, enlaceVideollamada, eventoId, cuentaId, zona, anticipacionHoras, diasAdelante, avisoLargoMin,
                    avisoCortoMin, textoPreparacion, preparacionMinAntes, frases, plantillas, textos, cobro, precio, cobroCampanaId, null);
        }
    }

    /** La agenda con lo que cuelga de ella. */
    public record Detalle(Agenda agenda, List<Tramo> tramos, List<Bloqueo> bloqueos, boolean googleConectado) {
    }

    private final RepositorioDeCitas repositorio;
    private final ConsultaDeMarcas marcas;
    private final PlantillasDeAgenda plantillas;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public GestionAgendas(RepositorioDeCitas repositorio, ConsultaDeMarcas marcas, PlantillasDeAgenda plantillas,
                          AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.plantillas = plantillas;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public List<Agenda> listar(UUID marcaId, boolean conArchivadas) {
        marca(marcaId);
        return repositorio.agendasDeMarca(marcaId, conArchivadas);
    }

    @Transactional(readOnly = true)
    public Detalle detalle(UUID id) {
        Agenda a = agenda(id);
        return new Detalle(a, repositorio.tramos(id), repositorio.bloqueos(id), a.conGoogle());
    }

    @Transactional
    public Detalle crear(UUID marcaId, Datos d, String actor) {
        if (marca(marcaId).archivada()) throw marcaArchivada();
        Instant ahora = reloj.instant();
        Agenda nueva = armar(Uuid7.nuevo(), marcaId, d, null, null, false, null, ahora, ahora, true);
        repositorio.insertarAgenda(nueva);
        auditoria.registrar(actor, Acciones.AGENDA_CREADA, "agenda", nueva.id(), null, "marca=" + marcaId + "; nombre=" + nueva.nombre());
        return detalle(nueva.id());
    }

    @Transactional
    public Detalle editar(UUID id, Datos d, String actor) {
        Agenda actual = modificable(id);
        Agenda editada = armar(id, actual.marcaId(), d, actual.googleCalendarioId(), null, actual.activa(), actual.archivadaEn(),
                actual.creadaEn(), reloj.instant(), actual.agenteSoloTrasEvento());
        repositorio.actualizarAgenda(editada);
        auditoria.registrar(actor, Acciones.AGENDA_ACTUALIZADA, "agenda", id, null, "nombre=" + editada.nombre());
        return detalle(id);
    }

    /** Activa solo con número y las cinco plantillas aprobadas; si falta algo, 409 {@code agenda_incompleta} diciendo qué. */
    @Transactional
    public Detalle activar(UUID id, String actor) {
        Agenda a = modificable(id);
        if (!a.activa()) {
            plantillas.exigirCompletas(a);
            repositorio.actualizarAgenda(a.activada(true, reloj.instant()));
            auditoria.registrar(actor, Acciones.AGENDA_ACTIVADA, "agenda", id, null, "nombre=" + a.nombre());
        }
        return detalle(id);
    }

    @Transactional
    public Detalle archivar(UUID id, String actor) {
        Agenda a = agenda(id);
        if (!a.archivada()) {
            repositorio.actualizarAgenda(a.archivadaEl(reloj.instant()));
            auditoria.registrar(actor, Acciones.AGENDA_ARCHIVADA, "agenda", id, null, "nombre=" + a.nombre());
        }
        return detalle(id);
    }

    @Transactional
    public Detalle reemplazarTramos(UUID id, List<Tramo> nuevos, String actor) {
        modificable(id);
        List<Tramo> limpios = new ArrayList<>();
        for (Tramo t : nuevos) {
            if (t.diaSemana() < 1 || t.diaSemana() > 7 || t.desde() == null || t.hasta() == null || !t.hasta().isAfter(t.desde())
                    || t.hasta().equals(LocalTime.MIN)) {
                throw new RechazoConCodigoException(422, "tramo_invalido", "Cada tramo va de lunes (1) a domingo (7) y termina después de empezar.");
            }
            limpios.add(new Tramo(Uuid7.nuevo(), t.diaSemana(), t.desde(), t.hasta()));
        }
        repositorio.reemplazarTramos(id, limpios);
        auditoria.registrar(actor, Acciones.AGENDA_HORARIOS_CAMBIADOS, "agenda", id, null, "tramos=" + limpios.size());
        return detalle(id);
    }

    @Transactional
    public Detalle agregarBloqueo(UUID id, Instant desde, Instant hasta, String motivo, String actor) {
        modificable(id);
        if (desde == null || hasta == null || !hasta.isAfter(desde)) {
            throw new RechazoConCodigoException(422, "bloqueo_invalido", "El bloqueo termina después de empezar.");
        }
        String limpio = motivo == null || motivo.isBlank() ? null : motivo.strip();
        if (limpio != null && limpio.length() > 200) {
            throw new RechazoConCodigoException(422, "bloqueo_invalido", "El motivo tiene hasta 200 caracteres.");
        }
        repositorio.insertarBloqueo(id, new Bloqueo(Uuid7.nuevo(), desde, hasta, limpio));
        auditoria.registrar(actor, Acciones.AGENDA_BLOQUEO_AGREGADO, "agenda", id, null, "desde=" + desde + "; hasta=" + hasta);
        return detalle(id);
    }

    @Transactional
    public void quitarBloqueo(UUID id, UUID bloqueoId, String actor) {
        agenda(id);
        if (!repositorio.quitarBloqueo(id, bloqueoId)) throw new RecursoNoEncontradoException("Ese bloqueo no existe en esa agenda.");
        auditoria.registrar(actor, Acciones.AGENDA_BLOQUEO_QUITADO, "agenda", id, null, "bloqueo=" + bloqueoId);
    }

    // ------------------------------------------------------------------ reglas

    private Agenda armar(UUID id, UUID marcaId, Datos d, String google, UUID noUsado, boolean activa, Instant archivadaEn, Instant creada,
                         Instant ahora, boolean soloTrasEventoActual) {
        String nombre = d.nombre() == null ? "" : d.nombre().strip();
        String responsable = d.responsable() == null ? "" : d.responsable().strip();
        if (nombre.isEmpty() || nombre.length() > 80) throw invalida("El nombre es obligatorio y tiene hasta 80 caracteres.");
        if (responsable.isEmpty() || responsable.length() > 80) throw invalida("El responsable es obligatorio y tiene hasta 80 caracteres.");
        int duracion = d.duracionMin() == null ? 0 : d.duracionMin();
        if (duracion < 5 || duracion > 480) throw invalida("La duración de la cita va de 5 a 480 minutos.");
        String enlace = vacioANulo(d.enlaceVideollamada());
        if (enlace != null && (!enlace.matches("https://[^\\s]{4,}") || enlace.length() > 500)) {
            throw invalida("El enlace de la videollamada empieza con https:// y tiene hasta 500 caracteres.");
        }
        String zona = vacioANulo(d.zona()) == null ? Agenda.ZONA_POR_DEFECTO : d.zona().strip();
        try {
            ZoneId.of(zona);
        } catch (RuntimeException e) {
            throw invalida("La zona horaria no existe: usa por ejemplo America/Lima.");
        }
        int anticipacion = d.anticipacionHoras() == null ? 0 : d.anticipacionHoras();
        int dias = d.diasAdelante() == null ? 14 : d.diasAdelante();
        if (anticipacion < 0 || anticipacion > 720) throw invalida("La anticipación va de 0 a 720 horas.");
        if (dias < 1 || dias > 90) throw invalida("Los días que se ofrecen van de 1 a 90.");
        int largo = d.avisoLargoMin() == null ? Agenda.AVISO_LARGO_POR_DEFECTO : d.avisoLargoMin();
        int corto = d.avisoCortoMin() == null ? Agenda.AVISO_CORTO_POR_DEFECTO : d.avisoCortoMin();
        if (largo < 1 || corto < 1 || corto >= largo) throw invalida("Los avisos van en minutos antes de la cita y el corto es menor que el largo.");
        String preparacion = vacioANulo(d.textoPreparacion());
        if (preparacion != null && preparacion.length() > 1000) throw invalida("El texto de preparación tiene hasta 1000 caracteres.");
        if (d.preparacionMinAntes() != null && d.preparacionMinAntes() < 1) throw invalida("La preparación sale 1 minuto o más antes de la cita.");
        List<String> frases = d.frases() == null ? List.of() : d.frases().stream().filter(f -> f != null && !f.isBlank())
                .map(String::strip).distinct().toList();
        if (frases.size() > 20 || frases.stream().anyMatch(f -> f.length() < 2 || f.length() > 60)) {
            throw invalida("Hasta 20 frases, de 2 a 60 caracteres cada una.");
        }
        if (d.cuentaId() != null && !marcas.cuentasDe(marcaId).contains(d.cuentaId())) {
            throw invalida("Ese número no es de esta marca.");
        }
        ModoDeCobro cobro = d.cobro() == null ? ModoDeCobro.SIN_COBRO : d.cobro();
        BigDecimal precio = cobro == ModoDeCobro.SIN_COBRO ? null : d.precio();
        if (cobro != ModoDeCobro.SIN_COBRO && (precio == null || precio.signum() <= 0)) {
            throw invalida("Una agenda con cobro lleva el precio de la cita, en soles y mayor que cero.");
        }
        return new Agenda(id, marcaId, d.eventoId(), nombre, responsable, duracion, enlace, d.cuentaId(), zona, anticipacion, dias, largo,
                corto, preparacion, d.preparacionMinAntes(), frases, claves(d.plantillas(), 120), claves(d.textos(), 1000), cobro, precio,
                d.cobroCampanaId(), google, activa, archivadaEn, creada, ahora,
                d.agenteSoloTrasEvento() == null ? soloTrasEventoActual : d.agenteSoloTrasEvento());
    }

    /** Solo las claves de los cinco avisos; lo demás se descarta. */
    private static Map<String, String> claves(Map<String, String> crudo, int maximo) {
        Map<String, String> limpio = new LinkedHashMap<>();
        if (crudo == null) return limpio;
        for (TipoDeAviso t : TipoDeAviso.values()) {
            String v = vacioANulo(crudo.get(t.clave()));
            if (v == null) continue;
            if (v.length() > maximo) throw invalida("Un nombre o texto de la agenda pasa de " + maximo + " caracteres.");
            limpio.put(t.clave(), v);
        }
        return limpio;
    }

    private static String vacioANulo(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private ConsultaDeMarcas.Datos marca(UUID marcaId) {
        return marcas.marca(marcaId).orElseThrow(() -> new RecursoNoEncontradoException("No existe la marca."));
    }

    private Agenda agenda(UUID id) {
        return repositorio.agenda(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa agenda."));
    }

    private Agenda modificable(UUID id) {
        Agenda a = agenda(id);
        if (a.archivada()) throw new RechazoConCodigoException(409, "agenda_archivada", "La agenda está archivada.");
        if (marca(a.marcaId()).archivada()) throw marcaArchivada();
        return a;
    }

    private static RechazoConCodigoException marcaArchivada() {
        return new RechazoConCodigoException(409, "marca_archivada", "La marca está archivada: restáurala para cambiar sus agendas.");
    }

    private static RechazoConCodigoException invalida(String mensaje) {
        return new RechazoConCodigoException(422, "agenda_invalida", mensaje);
    }
}
