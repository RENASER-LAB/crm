package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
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
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los días que anuncia el flyer y el nombre de quien da la sesión (specs/003, FR-027, FR-029, T032).
 *
 * <p><b>Días.</b> Solo días de la campaña; {@code null} vuelve a «todos», que son los que aún no
 * terminaron (ver {@link DatosDelFlyer}). Al cambiarlos, <b>todas las versiones se vuelven a
 * revisar</b> contra los días nuevos (entrevista de T032), con {@link RevisionDeNuevo}. Si la
 * versión en uso queda con hallazgos, sigue en uso, pero no se puede descargar hasta resolverlos
 * (FR-011).
 *
 * <p><b>Ponente.</b> Hasta 60 caracteres; en blanco se quita. Se pinta en la imagen, así que no
 * puede llevar teléfonos, enlaces, correos, @usuarios ni QR: sería una forma de saltarse FR-029.
 *
 * <p><b>Imagen.</b> La que usa el flyer, la foto subida o la imagen con IA (specs/005, FR-130). Las dos
 * se conservan; subir una foto o generar un fondo ya la elige sola ({@link FotoFlyer}, {@link FondoFlyer}).
 *
 * <p>Repetir el mismo cambio no hace nada ni deja otro rastro (FR-033).
 */
@Service
public class AjustesFlyer {

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final DatosDelFlyer datos;
    private final RevisionDeNuevo revisionDeNuevo;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AjustesFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                        DatosDelFlyer datos, RevisionDeNuevo revisionDeNuevo, AuditoriaService auditoria, Clock reloj) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.datos = datos;
        this.revisionDeNuevo = revisionDeNuevo;
        this.auditoria = auditoria;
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
     * Los datos del diseño dorado (FR-039, T057): cada uno opcional; {@code null}, o un rol en blanco,
     * lo quita. No revisa las versiones, porque no son fechas, horas ni sedes; sí cambian la huella de
     * la imagen (R16).
     *
     * @throws DatoNoProcesableException 422 si el rol pasa de 60 caracteres o lleva un dato de contacto, o
     *                                   si los cupos son menos de 1
     */
    @Transactional
    public Flyer cambiarDetalles(UUID campanaId, String rol, Integer cupos, Flyer.Modalidad modalidad) {
        editable(campanaId);
        String limpio = rol == null ? "" : rol.strip();
        if (limpio.length() > Flyer.ROL_MAX) {
            throw new DatoNoProcesableException("El rol admite hasta " + Flyer.ROL_MAX + " caracteres");
        }
        if (!RevisionFlyer.contactos("rol", limpio).isEmpty()) {
            throw new DatoNoProcesableException(
                    "El rol se pinta en la imagen: no puede llevar teléfonos, enlaces, correos, @usuarios ni QR");
        }
        if (cupos != null && cupos < 1) {
            throw new DatoNoProcesableException("Los cupos tienen que ser al menos 1");
        }
        String nuevo = limpio.isEmpty() ? null : limpio;
        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElseGet(() -> new Flyer(campanaId, ahora));
        if (Objects.equals(flyer.getRolPonente(), nuevo) && Objects.equals(flyer.getCupos(), cupos)
                && flyer.getModalidad() == modalidad) {
            return flyer;
        }
        flyer.cambiarDetalles(nuevo, cupos, modalidad, ahora);
        flyers.save(flyer);
        String detalle = Stream.of(nuevo, cupos == null ? null : cupos + " cupos",
                        modalidad == null ? null : modalidad.name())
                .filter(Objects::nonNull).collect(Collectors.joining(" · "));
        auditoria.registrar(GeneracionFlyer.ACTOR, Acciones.FLYER_DETALLES, "FLYER", campanaId, null,
                detalle.isEmpty() ? "quitados" : detalle);
        return flyer;
    }

    /**
     * Elegir la imagen que usa el flyer (FR-130). Elegir la que ya usa no cambia nada ni deja otro rastro.
     *
     * @param actor el nombre de Ajustes; en blanco, «consola»
     * @throws DatoNoProcesableException     422 sin imagen, si se elige la foto sin foto o la imagen con IA
     *                                       sin ella, o si el actor pasa de 60 caracteres
     * @throws OperacionNoPermitidaException 409 si la campaña está archivada
     */
    @Transactional
    public Flyer elegirImagen(UUID campanaId, Flyer.Imagen imagen, String actor) {
        if (imagen == null) {
            throw new DatoNoProcesableException("Falta la imagen: FOTO o FONDO");
        }
        String firma = CorreccionFlyer.firma(actor);
        editable(campanaId);
        Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campanaId).orElseGet(() -> new Flyer(campanaId, ahora));
        if (imagen == Flyer.Imagen.FOTO && !flyer.tieneFoto()) {
            throw new DatoNoProcesableException("El flyer no tiene foto subida: súbela primero");
        }
        if (imagen == Flyer.Imagen.FONDO && !flyer.tieneFondo()) {
            throw new DatoNoProcesableException("El flyer no tiene imagen con IA: genérala primero");
        }
        if (flyer.getImagen() == imagen) {
            return flyer;
        }
        flyer.elegirImagen(imagen, ahora);
        flyers.save(flyer);
        auditoria.registrar(firma, Acciones.FLYER_IMAGEN, "FLYER", campanaId, null, nombre(imagen));
        return flyer;
    }

    /** Cómo se llama cada imagen en la pantalla y en la auditoría. */
    static String nombre(Flyer.Imagen imagen) {
        return imagen == Flyer.Imagen.FOTO ? "Foto subida" : "Imagen con IA";
    }

    /** Revisa cada versión contra los días nuevos y devuelve el resumen para la auditoría. */
    private String revisarDeNuevo(UUID campanaId, Flyer flyer, Datos d, Instant ahora) {
        RevisionDeNuevo.Cambios cambios = RevisionDeNuevo.Cambios.NINGUNO;
        // De la más antigua a la más nueva: si la v1 queda libre, entra en uso antes de mirar las demás.
        List<VersionFlyer> todas = versiones.findByCampanaIdOrderByNumeroDesc(campanaId).reversed();
        for (VersionFlyer v : todas) {
            cambios = cambios.mas(revisionDeNuevo.revisar(v, flyer, d, ahora));
        }
        return cambios.resumen();
    }

    private static boolean mismosDias(List<UUID> antes, List<UUID> ahora) {
        if (antes == null || ahora == null) {
            return antes == ahora;
        }
        return new HashSet<>(antes).equals(new HashSet<>(ahora));
    }

    private void editable(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        if (campana.getEstado() == Campana.Estado.ARCHIVADA) {
            throw new OperacionNoPermitidaException("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar");
        }
    }
}
