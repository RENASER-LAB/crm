package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Los días que anuncia el flyer y el nombre de quien da la sesión (specs/003, FR-027, FR-029, T032).
 *
 * <p><b>Días.</b> Solo días de la campaña; {@code null} vuelve a «todos», que son los que aún no
 * terminaron (ver {@link DatosDelFlyer}). Al cambiarlos, <b>todas las versiones se vuelven a
 * revisar</b> contra los días nuevos (entrevista de T032): un texto que nombre un día que ya no se
 * anuncia gana un hallazgo, y los hallazgos que dejan de aplicar se cierran solos, firmados por
 * {@value #SISTEMA}. Los que descartó una persona se respetan. Si la versión en uso queda con
 * hallazgos, sigue en uso, pero no se puede descargar hasta resolverlos (FR-011).
 *
 * <p><b>Ponente.</b> Hasta 60 caracteres; en blanco se quita. Se pinta en la imagen, así que no
 * puede llevar teléfonos, enlaces, correos, @usuarios ni QR: sería una forma de saltarse FR-029.
 *
 * <p>Repetir el mismo cambio no hace nada ni deja otro rastro (FR-033).
 */
@Service
public class AjustesFlyer {

    /** Quien firma los hallazgos que se cierran solos. */
    public static final String SISTEMA = "sistema";

    static final String YA_NO_APLICA = "Ya no aplica: cambiaron los días anunciados";

    private static final Logger log = LoggerFactory.getLogger(AjustesFlyer.class);

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final DatosDelFlyer datos;
    private final RevisionFlyer revision;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public AjustesFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                        HallazgoFlyerRepository hallazgos, DatosDelFlyer datos, RevisionFlyer revision,
                        AuditoriaService auditoria, ObjectMapper json, Clock reloj) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.datos = datos;
        this.revision = revision;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    /**
     * @param diaEventoIds los días que anuncia; {@code null} vuelve a todos
     * @throws RecursoNoEncontradoException  404 si la campaña no existe
     * @throws OperacionNoPermitidaException 409 si está archivada
     * @throws DatoNoProcesableException     422 si la lista está vacía o algún día no es de la campaña
     */
    @Transactional
    public Flyer anunciarDias(UUID campanaId, List<UUID> diaEventoIds) {
        editable(campanaId);
        List<UUID> elegidos = null;
        if (diaEventoIds != null) {
            if (diaEventoIds.isEmpty() || diaEventoIds.stream().anyMatch(Objects::isNull)) {
                throw new DatoNoProcesableException(
                        "El flyer tiene que anunciar al menos un día; para volver a todos, manda null");
            }
            Set<UUID> suyos = datos.de(campanaId, null).diasCampana().stream()
                    .map(DatosEvento.Dia::id).collect(Collectors.toSet());
            List<UUID> ajenos = diaEventoIds.stream().filter(id -> !suyos.contains(id)).distinct().toList();
            if (!ajenos.isEmpty()) {
                throw new DatoNoProcesableException("Estos días no son de la campaña: " + ajenos);
            }
            elegidos = diaEventoIds.stream().distinct().toList();
        }

        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElseGet(() -> new Flyer(campanaId, ahora));
        if (mismosDias(flyer.getDiasAnunciados(), elegidos)) {
            return flyer;
        }
        flyer.anunciarDias(elegidos, ahora);
        flyers.save(flyer);

        Datos d = datos.de(campanaId, elegidos);
        String revisadas = revisarDeNuevo(campanaId, flyer, d, ahora);
        String dias = elegidos == null ? "todos"
                : d.dias().stream().map(dia -> FormatoParaPersonas.fecha(dia.fecha())).collect(Collectors.joining(", "));
        auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_DIAS, "FLYER", campanaId, null, dias + revisadas);
        return flyer;
    }

    /**
     * @param nombre en blanco o {@code null} lo quita
     * @throws DatoNoProcesableException 422 si pasa de 60 caracteres o lleva un dato de contacto
     */
    @Transactional
    public Flyer cambiarPonente(UUID campanaId, String nombre) {
        editable(campanaId);
        String limpio = nombre == null ? "" : nombre.strip();
        if (limpio.length() > Flyer.PONENTE_MAX) {
            throw new DatoNoProcesableException("El nombre admite hasta " + Flyer.PONENTE_MAX + " caracteres");
        }
        if (!RevisionFlyer.contactos("ponente", limpio).isEmpty()) {
            throw new DatoNoProcesableException(
                    "El nombre se pinta en la imagen: no puede llevar teléfonos, enlaces, correos, @usuarios ni QR");
        }
        String nuevo = limpio.isEmpty() ? null : limpio;
        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElseGet(() -> new Flyer(campanaId, ahora));
        if (Objects.equals(flyer.getNombrePonente(), nuevo)) {
            return flyer;
        }
        flyer.cambiarPonente(nuevo, ahora);
        flyers.save(flyer);
        auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_PONENTE, "FLYER", campanaId, null,
                nuevo == null ? "quitado" : nuevo);
        return flyer;
    }

    /**
     * Revisa cada versión contra los días nuevos. Devuelve el resumen para la auditoría, vacío si
     * no cambió ningún hallazgo.
     */
    private String revisarDeNuevo(UUID campanaId, Flyer flyer, Datos d, Instant ahora) {
        int nuevos = 0;
        int cerrados = 0;
        VersionFlyer primera = null;
        for (VersionFlyer v : versiones.findByCampanaIdOrderByNumeroDesc(campanaId)) {
            if (v.getNumero() == 1) {
                primera = v;
            }
            ContenidoFlyer contenido;
            try {
                contenido = json.readValue(v.getContenido(), ContenidoFlyer.class);
            } catch (RuntimeException e) {
                log.warn("v{} de la campaña {} no se pudo volver a revisar: {}", v.getNumero(), campanaId, e.toString());
                continue;
            }
            List<RevisionFlyer.Encontrado> vigentes = revision.revisar(contenido, d.dias(), d.zona());
            Set<String> claves = vigentes.stream().map(AjustesFlyer::clave).collect(Collectors.toSet());
            List<HallazgoFlyer> previos = hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(v.getId());

            // Ya está: abierto, o descartado por una persona. Lo que cerró el sistema puede volver.
            Set<String> yaEstan = new HashSet<>();
            for (HallazgoFlyer h : previos) {
                if (h.getEstado() == HallazgoFlyer.Estado.ABIERTO || !SISTEMA.equals(h.getDescartadoPor())) {
                    yaEstan.add(clave(h));
                }
            }
            for (RevisionFlyer.Encontrado e : vigentes) {
                if (yaEstan.add(clave(e))) {
                    hallazgos.save(new HallazgoFlyer(Uuid7.nuevo(reloj), v.getId(), e.tipo(), Hallazgo.Severidad.BLOQUEANTE,
                            Hallazgo.Origen.DETERMINISTA, e.campo(), e.fragmento(), e.esperado()));
                    nuevos++;
                }
            }
            for (HallazgoFlyer h : previos) {
                if (h.getEstado() == HallazgoFlyer.Estado.ABIERTO && h.getOrigen() == Hallazgo.Origen.DETERMINISTA
                        && !claves.contains(clave(h))) {
                    h.descartar(YA_NO_APLICA, SISTEMA, ahora);
                    hallazgos.save(h);
                    cerrados++;
                }
            }
        }
        // Como al generar o al descartar: la primera entra en uso sola si quedó libre (FR-013).
        if (primera != null && flyer.getVersionEnUsoId() == null && !hallazgos.bloqueada(primera.getId())) {
            flyer.ponerEnUso(primera.getId(), ahora);
            flyers.save(flyer);
        }
        if (nuevos == 0 && cerrados == 0) {
            return "";
        }
        return " · revisión: " + nuevos + " hallazgos nuevos, " + cerrados + " cerrados";
    }

    private static boolean mismosDias(List<UUID> antes, List<UUID> ahora) {
        if (antes == null || ahora == null) {
            return antes == ahora;
        }
        return new HashSet<>(antes).equals(new HashSet<>(ahora));
    }

    private static String clave(RevisionFlyer.Encontrado e) {
        return e.tipo() + "|" + e.campo() + "|" + e.fragmento();
    }

    private static String clave(HallazgoFlyer h) {
        return h.getTipo() + "|" + h.getCampo() + "|" + h.getFragmento();
    }

    private void editable(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
    }
}
