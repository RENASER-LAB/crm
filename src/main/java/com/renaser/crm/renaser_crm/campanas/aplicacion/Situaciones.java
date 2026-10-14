package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.aplicacion.CampanaBloqueadaException.Motivo;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.HallazgoRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Revision;
import com.renaser.crm.renaser_crm.campanas.dominio.RevisionRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Todo lo que hace falta para decir en qué punto está una variante, leído de una vez. De aquí salen
 * el estado derivado que ve la consola y los motivos por los que no se puede aprobar: un solo sitio
 * que decide, para que la etiqueta «Lista para aprobar» y el 409 nunca se contradigan.
 *
 * <p>Nada de esto se guarda: la «revisión desactualizada» depende de cómo está el evento
 * <b>ahora</b> (FR-013), y guardarlo obligaría a que editar un evento avisara a las campañas.
 */
@Component
public class Situaciones {

    private final VarianteRepository variantes;
    private final CampanaRepository campanas;
    private final VersionRepository versiones;
    private final RevisionRepository revisiones;
    private final HallazgoRepository hallazgos;
    private final EventosDeCampanas eventos;
    private final MapeoJson json;

    public Situaciones(VarianteRepository variantes, CampanaRepository campanas, VersionRepository versiones,
                       RevisionRepository revisiones, HallazgoRepository hallazgos, EventosDeCampanas eventos,
                       MapeoJson json) {
        this.variantes = variantes;
        this.campanas = campanas;
        this.versiones = versiones;
        this.revisiones = revisiones;
        this.hallazgos = hallazgos;
        this.eventos = eventos;
        this.json = json;
    }

    /**
     * @param vigente      la última versión subida, si hay
     * @param revision     la última revisión de la vigente, si hay
     * @param hallazgos    los de esa revisión
     * @param desactualizada la huella de la revisión ya no es la del evento
     */
    public record Situacion(Variante variante, Campana campana, DatosEvento evento, List<Version> versiones,
                            Optional<Version> vigente, Revision revision, List<Hallazgo> hallazgos,
                            boolean desactualizada, List<String> opciones, List<MapeoJson.Opcion> mapeo) {

        public boolean archivada() {
            return variante.archivada() || campana.archivada();
        }

        public boolean bloqueantesAbiertos() {
            return hallazgos.stream().anyMatch(Hallazgo::bloquea);
        }

        public long abiertos() {
            return hallazgos.stream().filter(h -> h.getEstado() == Hallazgo.Estado.ABIERTO).count();
        }

        /**
         * Cada opción del selector tiene un día confirmado que es de este evento. Sin selector, la
         * campaña tiene que tener día: si no, nadie sabría a qué día inscribir.
         */
        public boolean mapeoCompleto() {
            // Un sitio del generador manda el día elegido por su cuenta: no hay opciones que mapear.
            if (vigente.isPresent() && vigente.get().esSitio()) {
                return true;
            }
            if (opciones.isEmpty()) {
                return evento.diaDeLaCampana().isPresent();
            }
            Map<String, MapeoJson.Opcion> porEtiqueta = porEtiqueta(mapeo);
            return opciones.stream().allMatch(o -> {
                MapeoJson.Opcion m = porEtiqueta.get(o);
                return m != null && m.confirmado() && evento.dia(m.diaEventoId()).isPresent();
            });
        }

        /** Los motivos del 409 del contrato, en su orden. Vacío = se puede aprobar. */
        public List<Motivo> motivos(boolean confirmoRevisionManual) {
            List<Motivo> motivos = new ArrayList<>();
            if (archivada()) {
                motivos.add(Motivo.ARCHIVADA);
            }
            if (vigente.isEmpty()) {
                motivos.add(Motivo.SIN_VERSION);
                return motivos;
            }
            if (revision == null || revision.getEstado() == Revision.Estado.EN_CURSO) {
                motivos.add(Motivo.REVISION_EN_CURSO);
            } else if (desactualizada) {
                motivos.add(Motivo.REVISION_DESACTUALIZADA);
            }
            if (bloqueantesAbiertos()) {
                motivos.add(Motivo.HALLAZGOS_ABIERTOS);
            }
            if (!mapeoCompleto()) {
                motivos.add(Motivo.MAPEO_INCOMPLETO);
            }
            if (revision != null && revision.getEstado() == Revision.Estado.NO_DISPONIBLE && !confirmoRevisionManual) {
                motivos.add(Motivo.FALTA_CONFIRMACION_MANUAL);
            }
            return motivos;
        }

        /** El estado que ve la consola (tabla de data-model.md), ya en palabras de la consola. */
        public String etiqueta() {
            if (archivada()) {
                return "Archivada";
            }
            if (vigente.isEmpty()) {
                return "Sin página";
            }
            Integer aprobada = variante.getVersionAprobada();
            int vigenteN = vigente.get().getNumero();
            if (aprobada != null && aprobada == vigenteN) {
                return "Aprobada v" + aprobada;
            }
            if (aprobada != null) {
                return "Aprobada v" + aprobada + " · v" + vigenteN + " sin aprobar";
            }
            if (revision == null || revision.getEstado() == Revision.Estado.EN_CURSO) {
                return "En revisión";
            }
            if (desactualizada) {
                return "Revisión desactualizada";
            }
            if (bloqueantesAbiertos()) {
                return "Con hallazgos";
            }
            if (!mapeoCompleto()) {
                return "Faltan las fechas del formulario";
            }
            return "Lista para aprobar";
        }

        /** Estado de la revisión para la consola: el guardado, o {@code DESACTUALIZADA} si el evento cambió. */
        public String estadoRevision() {
            if (revision == null) {
                return null;
            }
            return desactualizada && revision.getEstado() != Revision.Estado.EN_CURSO
                    ? "DESACTUALIZADA" : revision.getEstado().name();
        }
    }

    @Transactional(readOnly = true)
    public Situacion de(UUID varianteId) {
        return de(variantes.findById(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId)));
    }

    @Transactional(readOnly = true)
    public Situacion de(Variante variante) {
        Campana campana = campanas.findById(variante.getCampanaId()).orElseThrow();
        return de(variante, campana, eventos.datos(campana));
    }

    /** Con el evento ya leído: el listado de un evento lo lee una vez para todas sus variantes. */
    @Transactional(readOnly = true)
    public Situacion de(Variante variante, Campana campana, DatosEvento evento) {
        List<Version> todas = versiones.findByVarianteIdOrderByNumeroDesc(variante.getId());
        Optional<Version> vigente = variante.getVersionVigente() == null ? Optional.empty()
                : todas.stream().filter(v -> v.getNumero() == variante.getVersionVigente()).findFirst();
        Revision revision = vigente
                .flatMap(v -> revisiones.findFirstByVersionIdOrderByIniciadaEnDesc(v.getId()))
                .orElse(null);
        List<Hallazgo> suyos = revision == null ? List.of()
                : hallazgos.findByRevisionIdOrderBySeveridadDescTipoAsc(revision.getId());
        boolean desactualizada = revision != null && !revision.getHuellaEvento().equals(HuellaEvento.de(evento));
        List<String> opciones = vigente.map(v -> json.textos(v.getOpciones())).orElse(List.of());
        return new Situacion(variante, campana, evento, todas, vigente, revision, suyos, desactualizada, opciones,
                json.mapeo(variante.getMapeo()));
    }

    static Map<String, MapeoJson.Opcion> porEtiqueta(List<MapeoJson.Opcion> mapeo) {
        return mapeo.stream().collect(Collectors.toMap(MapeoJson.Opcion::etiqueta, Function.identity(),
                (a, b) -> a));
    }
}
