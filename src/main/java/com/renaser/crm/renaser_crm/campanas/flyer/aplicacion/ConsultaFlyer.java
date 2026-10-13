package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Falta;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Fila;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.HallazgoFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MaquetacionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.MensajeFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Todo lo que la pantalla del flyer necesita para componer y avisar ({@code FlyerVista} de
 * {@code contracts/flyers-api.yaml}, specs/003, T014). Solo lectura: abrir el flyer no crea nada;
 * el flyer de la campaña nace la primera vez que se cambia algo de él.
 *
 * <p>El contenido de cada versión viaja tal como se guardó, sin volver a validarlo: si un límite de
 * FR-002 cambiara mañana, las versiones de ayer se seguirían pudiendo abrir.
 */
@Component
public class ConsultaFlyer {

    /**
     * @param programa el nombre del evento en el CRM, que pintan el dorado y el claro (R14)
     * @param rolPonente, cupos, modalidad los datos del dorado (FR-039, T057)
     * @param imagen la que usa el flyer de verdad (specs/005, FR-130): la elegida, o sin elección la foto
     *               si la hay y si no el fondo; {@code null} si no hay ninguna
     */
    public record FlyerVista(UUID campanaId, boolean archivada, boolean campanaPasada, Marca marca,
                             String nombrePonente, String programa, String rolPonente, Integer cupos,
                             Flyer.Modalidad modalidad, List<Fila> datos, List<DiaDeLaCampana> diasDeLaCampana,
                             List<UUID> diasAnunciados, boolean diasNoCaben, List<Falta> faltan,
                             VersionVista versionEnUso, List<VersionResumen> versiones, Foto foto, Fondo fondo,
                             Flyer.Imagen imagen, boolean fondosDisponibles, boolean datosCambiados, Costo costo) {
    }

    public record Marca(String nombre, String firma) {
    }

    /**
     * Para elegir los días anunciados: «sábado 26 de setiembre · Auditorio». {@code terminado}: ya
     * pasó, así que «todos los días» no lo anuncia, aunque se puede elegir a mano (análisis del 07/10).
     */
    public record DiaDeLaCampana(UUID id, String etiqueta, boolean terminado) {
    }

    /**
     * Desde specs/005 (T019) trae también sus maquetaciones, una por formato con fila, y los formatos
     * cuya maquetación cambió después de su última descarga (FR-123, research R5).
     */
    public record VersionVista(UUID id, int numero, VersionFlyer.Angulo angulo, VersionFlyer.Origen origen,
                               VersionFlyer.Diseno diseno, boolean desdeChat,
                               UUID versionBaseId, JsonNode contenido, String fotoIdeal, boolean sinCaso,
                               Integer titularSobra, VersionFlyer.Veredicto veredicto, String motivoValoracion,
                               List<HallazgoVista> hallazgos, boolean bloqueada, BigDecimal costo, Instant creadoEn,
                               List<MaquetacionVista> maquetaciones, List<MaquetacionFlyer.Formato> maquetacionCambiada) {
    }

    /**
     * La maquetación de una versión en un formato ({@code Maquetacion} del contrato, specs/005): solo
     * lo cambiado respecto del diseño, y la revisión que la consola devuelve al guardar (research R4).
     * Sin fila, la del diseño: revisión 0, sin ajustes y sin quién.
     */
    public record MaquetacionVista(MaquetacionFlyer.Formato formato, JsonNode bloques, String fondo, int revision,
                                   Instant actualizadoEn, String actualizadoPor) {
    }

    public record HallazgoVista(UUID id, Hallazgo.Tipo tipo, Hallazgo.Severidad severidad, String campo,
                                String fragmento, String esperado, HallazgoFlyer.Estado estado,
                                String motivoDescarte, String descartadoPor, Instant descartadoEn) {
    }

    /**
     * Una fila del historial (T039), con lo que se valora y lo que costó. Desde specs/005 (T011) trae
     * también el contenido, para que la tira pinte la miniatura de cada versión sin pedirlas una a una
     * (FR-103); sin los hallazgos, que solo trae {@link VersionVista}. Y sus maquetaciones (T019), para
     * pintar cada miniatura con la suya.
     */
    public record VersionResumen(UUID id, int numero, VersionFlyer.Angulo angulo, VersionFlyer.Origen origen,
                                 VersionFlyer.Diseno diseno, boolean desdeChat, String titular, String titularAcento, VersionFlyer.Veredicto veredicto,
                                 String motivoValoracion, boolean bloqueada, boolean enUso, BigDecimal costo,
                                 Instant creadoEn, JsonNode contenido, List<MaquetacionVista> maquetaciones,
                                 List<MaquetacionFlyer.Formato> maquetacionCambiada) {
    }

    public record Foto(String tipo, Flyer.Foco foco, Integer bytes) {
    }

    public record Fondo(String escena) {
    }

    /** {@code conocido} es {@code null} si ningún uso tiene costo: nunca un 0 inventado (FR-031, FR-032). */
    public record Costo(BigDecimal conocido, String moneda, long usosSinCosto) {
    }

    private final CampanaRepository campanas;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versiones;
    private final HallazgoFlyerRepository hallazgos;
    private final MaquetacionFlyerRepository maquetaciones;
    private final UsoIaRepository usos;
    private final DatosDelFlyer datos;
    private final CampanasProperties propiedades;
    private final ObjectMapper json;
    private final GeneradorFondos fondos;
    private final Clock reloj;

    public ConsultaFlyer(CampanaRepository campanas, FlyerRepository flyers, VersionFlyerRepository versiones,
                         HallazgoFlyerRepository hallazgos, MaquetacionFlyerRepository maquetaciones,
                         UsoIaRepository usos, DatosDelFlyer datos,
                         CampanasProperties propiedades, ObjectMapper json, GeneradorFondos fondos,
                         Clock reloj) {
        this.campanas = campanas;
        this.flyers = flyers;
        this.versiones = versiones;
        this.hallazgos = hallazgos;
        this.maquetaciones = maquetaciones;
        this.usos = usos;
        this.datos = datos;
        this.propiedades = propiedades;
        this.json = json;
        this.fondos = fondos;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public FlyerVista de(UUID campanaId) {
        Campana campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        List<UUID> anunciados = flyer == null ? null : flyer.getDiasAnunciados();
        Datos d = datos.de(campanaId, anunciados);

        List<VersionFlyer> todas = versiones.findByCampanaIdOrderByNumeroDesc(campanaId);
        Map<UUID, List<HallazgoFlyer>> porVersion = todas.isEmpty() ? Map.of()
                : hallazgos.findByVersionIdIn(todas.stream().map(VersionFlyer::getId).toList()).stream()
                        .collect(Collectors.groupingBy(HallazgoFlyer::getVersionId));
        // Una sola consulta para las maquetaciones de todas las versiones (T019).
        Map<UUID, List<MaquetacionFlyer>> maquetadas = maquetadas(todas.stream().map(VersionFlyer::getId).toList());

        VersionVista enUso = flyer == null || flyer.getVersionEnUsoId() == null ? null
                : todas.stream().filter(v -> v.getId().equals(flyer.getVersionEnUsoId())).findFirst()
                        .map(v -> vista(v, porVersion.getOrDefault(v.getId(), List.of()),
                                maquetadas.getOrDefault(v.getId(), List.of())))
                        .orElse(null);
        Map<UUID, BigDecimal> costos = todas.isEmpty() ? Map.of()
                : usos.costosPorVersion(campanaId).stream().collect(Collectors.toMap(
                        UsoIaRepository.CostoDeVersion::versionId, UsoIaRepository.CostoDeVersion::costo));

        var marca = propiedades.flyers().marca();
        return new FlyerVista(
                campanaId,
                campana.getEstado() == Campana.Estado.ARCHIVADA,
                d.campanaPasada(),
                new Marca(marca.nombre(), marca.firma()),
                flyer == null ? null : flyer.getNombrePonente(),
                d.programa(),
                flyer == null ? null : flyer.getRolPonente(),
                flyer == null ? null : flyer.getCupos(),
                flyer == null ? null : flyer.getModalidad(),
                d.filas(),
                d.diasCampana().stream().map(dia -> dia(dia, d.zona(), reloj.instant())).toList(),
                anunciados,
                d.diasNoCaben(),
                d.faltan(),
                enUso,
                todas.stream().map(v -> resumen(v, porVersion.getOrDefault(v.getId(), List.of()),
                        maquetadas.getOrDefault(v.getId(), List.of()),
                        enUso != null && v.getId().equals(enUso.id()), costos.get(v.getId()))).toList(),
                flyer != null && flyer.tieneFoto()
                        ? new Foto(flyer.getFotoTipo(), flyer.getFotoFoco(), flyer.getFotoBytes()) : null,
                flyer != null && flyer.tieneFondo() ? new Fondo(flyer.getFondoEscena()) : null,
                flyer == null ? null : flyer.imagenEfectiva(),
                // Apagado o sin clave, la pantalla lo dice (FR-022, T043).
                fondos.disponible(),
                // Todo lo que pinta la imagen fuera del texto: datos, programa y detalles del flyer (R16).
                flyer != null && flyer.getUltimaDescargaHuella() != null
                        && !flyer.getUltimaDescargaHuella().equals(DatosDelFlyer.huellaDeLaImagen(d, flyer)),
                new Costo(usos.costoConocido(campanaId), UsoIa.MONEDA, usos.countByCampanaIdAndCostoIsNull(campanaId)));
    }

    /**
     * Un mensaje del chat (contrato {@code MensajeFlyer}, T065), con el número de la versión que se
     * veía y, si hubo cambio, el de la que creó.
     */
    public record MensajeVista(UUID id, MensajeFlyer.Autor autor, String texto, MensajeFlyer.Tipo tipo,
                               UUID versionBaseId, Integer versionBaseNumero, UUID versionCreadaId,
                               Integer versionCreadaNumero, String actor, Instant creadoEn) {
    }

    /** Los mensajes, en el orden dado, con los números de sus versiones. */
    @Transactional(readOnly = true)
    public List<MensajeVista> mensajes(UUID campanaId, List<MensajeFlyer> lista) {
        Map<UUID, Integer> numeros = versiones.findByCampanaIdOrderByNumeroDesc(campanaId).stream()
                .collect(Collectors.toMap(VersionFlyer::getId, VersionFlyer::getNumero));
        return lista.stream()
                .map(m -> new MensajeVista(m.getId(), m.getAutor(), m.getTexto(), m.getTipo(), m.getVersionBaseId(),
                        numeros.get(m.getVersionBaseId()), m.getVersionCreadaId(),
                        m.getVersionCreadaId() == null ? null : numeros.get(m.getVersionCreadaId()), m.getActor(),
                        m.getCreadoEn()))
                .toList();
    }

    /** Una versión entera, con sus hallazgos (los bloqueantes primero) y lo que costó. */
    @Transactional(readOnly = true)
    public VersionVista version(UUID campanaId, UUID versionId) {
        VersionFlyer v = versiones.findByIdAndCampanaId(versionId, campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la versión " + versionId));
        return vista(v, hallazgos.findByVersionIdOrderBySeveridadDescTipoAsc(versionId),
                maquetadas(List.of(versionId)).getOrDefault(versionId, List.of()));
    }

    /** La maquetación de una fila, tal como la ve la consola. */
    public static MaquetacionVista maquetacion(MaquetacionFlyer m, ObjectMapper json) {
        return new MaquetacionVista(m.getFormato(), json.readTree(m.getBloques()), m.getFondo(), m.getRevision(),
                m.getActualizadoEn(), m.getActualizadoPor());
    }

    /** La de un formato sin fila: la del diseño, con la revisión 0 que la consola manda en su primer guardado. */
    public static MaquetacionVista delDiseno(MaquetacionFlyer.Formato formato) {
        return new MaquetacionVista(formato, JsonNodeFactory.instance.objectNode(), null, 0, null, null);
    }

    private Map<UUID, List<MaquetacionFlyer>> maquetadas(List<UUID> versionIds) {
        return versionIds.isEmpty() ? Map.of()
                : maquetaciones.findByVersionIdIn(versionIds).stream()
                        .sorted(Comparator.comparing(MaquetacionFlyer::getFormato))
                        .collect(Collectors.groupingBy(MaquetacionFlyer::getVersionId));
    }

    private List<MaquetacionVista> vistasDe(List<MaquetacionFlyer> suyas) {
        return suyas.stream().map(m -> maquetacion(m, json)).toList();
    }

    /** Los formatos cuya maquetación cambió después de su última descarga (FR-123). */
    private static List<MaquetacionFlyer.Formato> cambiadas(List<MaquetacionFlyer> suyas) {
        return suyas.stream().filter(MaquetacionFlyer::cambiadaTrasDescargar).map(MaquetacionFlyer::getFormato).toList();
    }

    private VersionVista vista(VersionFlyer v, List<HallazgoFlyer> suyos, List<MaquetacionFlyer> suyas) {
        List<HallazgoFlyer> ordenados = suyos.stream()
                .sorted(Comparator.comparing(HallazgoFlyer::getSeveridad).reversed()
                        .thenComparing(HallazgoFlyer::getTipo))
                .toList();
        return new VersionVista(v.getId(), v.getNumero(), v.getAngulo(), v.getOrigen(), v.getDiseno(),
                v.isDesdeChat(), v.getVersionBaseId(),
                contenido(v), v.getFotoIdeal(), v.isSinCaso(), v.getTitularSobra(), v.getVeredicto(),
                v.getMotivoValoracion(), ordenados.stream().map(ConsultaFlyer::hallazgo).toList(),
                ordenados.stream().anyMatch(HallazgoFlyer::bloquea), usos.costoDeVersion(v.getId()), v.getCreadoEn(),
                vistasDe(suyas), cambiadas(suyas));
    }

    private VersionResumen resumen(VersionFlyer v, List<HallazgoFlyer> suyos, List<MaquetacionFlyer> suyas,
                                   boolean enUso, BigDecimal costo) {
        JsonNode c = contenido(v);
        return new VersionResumen(v.getId(), v.getNumero(), v.getAngulo(), v.getOrigen(), v.getDiseno(),
                v.isDesdeChat(), c.path("titular").asString(""), c.path("titularAcento").asString(""), v.getVeredicto(),
                v.getMotivoValoracion(), suyos.stream().anyMatch(HallazgoFlyer::bloquea), enUso, costo,
                v.getCreadoEn(), c, vistasDe(suyas), cambiadas(suyas));
    }

    private JsonNode contenido(VersionFlyer v) {
        return json.readTree(v.getContenido());
    }

    private static HallazgoVista hallazgo(HallazgoFlyer h) {
        return new HallazgoVista(h.getId(), h.getTipo(), h.getSeveridad(), h.getCampo(), h.getFragmento(),
                h.getEsperado(), h.getEstado(), h.getMotivoDescarte(), h.getDescartadoPor(), h.getDescartadoEn());
    }

    private static DiaDeLaCampana dia(DatosEvento.Dia d, ZoneId zona, Instant ahora) {
        String fecha = FormatoParaPersonas.fecha(d.fecha());
        return new DiaDeLaCampana(d.id(), d.sede() == null || d.sede().isBlank() ? fecha : fecha + " · " + d.sede().strip(),
                DatosDelFlyer.termino(d, zona, ahora));
    }
}
