package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionVariantes;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.PropuestasDeArreglo;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo que lee la consola, con los nombres de {@code contracts/campanas-api.yaml}. Cada escritura
 * responde con esto ya releído de la base: la pantalla se pinta con lo que quedó, no con lo que
 * creyó mandar (igual que la gestión de eventos).
 */
@Service
public class ConsultasCampanas {

    /**
     * Desde V37 (specs/011) también cuándo, dónde y cuánto, y su {@code version} para guardar sin pisar a otra
     * persona. {@code quienDirige} es el propio de la campaña ({@code null} = el del evento).
     */
    public record CampanaVista(UUID id, UUID eventoId, UUID diaEventoId, String nombre, String codigo, String estado,
                               boolean rutaActiva, int rutaRespuestas, boolean inscripcionWhatsappDelEvento,
                               String saludoWa, List<VarianteResumen> variantes, List<DiaCampanaVista> dias,
                               long version, String ciudad, Integer cupos, String modalidad, String acceso,
                               java.math.BigDecimal precio, String moneda, String enlacePago, String comoLlegar,
                               String quienDirige,
                               @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime horaRegistro,
                               String modoCobro, List<String> avisos) {

        /** Los avisos de R3 al guardar la frase de entrada (no bloquean). */
        public CampanaVista conAvisos(List<String> avisos) {
            return new CampanaVista(id, eventoId, diaEventoId, nombre, codigo, estado, rutaActiva, rutaRespuestas,
                    inscripcionWhatsappDelEvento, saludoWa, variantes, dias, version, ciudad, cupos, modalidad, acceso,
                    precio, moneda, enlacePago, comoLlegar, quienDirige, horaRegistro, modoCobro, avisos);
        }
    }

    /**
     * Un día de la campaña (V18). {@code sede}, {@code direccion} y {@code mapsUrl} son los propios
     * del día tal como se cargaron: {@code null} si es en el lugar del evento.
     */
    public record DiaCampanaVista(UUID id, LocalDate fecha,
                                  @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime inicio,
                                  @com.fasterxml.jackson.annotation.JsonFormat(pattern = "HH:mm") LocalTime fin,
                                  String sede, String direccion, String mapsUrl, long inscritos,
                                  String enlaceVirtual) {
    }

    /**
     * @param rutaUrl      su «Ruta URL» ({@link DominioLandings}), o {@code null}
     * @param enlacePropio {@code https://<su dominio de landings>/<ruta>}: el link de los anuncios cuando hay ruta y
     *                     subdominio; {@code null} si no, y vale {@code /l/<código>/} en el dominio del CRM
     */
    public record VarianteResumen(UUID id, String nombre, String codigo, String estado, String etiqueta,
                                  Integer versionVigente, Integer versionAprobada, long hallazgosAbiertos,
                                  String saludoWa, String rutaUrl, String enlacePropio, CuentaDeVariante cuenta) {
    }

    /**
     * La cuenta de Meta desde la que se anuncia una variante (spec 029, regla 15) y la marca a la que esa cuenta
     * pertenece, que puede ser otra que la del evento.
     */
    public record CuentaDeVariante(UUID id, String red, String usuario, UUID marcaId, String marca) {
    }

    /**
     * @param dominioLandings  el dominio donde se abre su ruta, para mostrarla entera; {@code null} sin configurar
     * @param dominiosLandings los dominios conectados que puede elegir, el principal primero
     * @param medicion        la sección «Medición en Meta y en el CRM» (specs/025)
     */
    public record VarianteDetalle(UUID id, String nombre, String codigo, String estado, String etiqueta,
                                  Integer versionVigente, Integer versionAprobada, long hallazgosAbiertos,
                                  String saludoWa, String rutaUrl, String enlacePropio, String dominioLandings,
                                  List<String> dominiosLandings, UUID campanaId, boolean sinCambios, String endpointRegistro,
                                  List<VersionVista> versiones, RevisionVista revision, List<String> opciones,
                                  List<MapeoJson.Opcion> mapeo, List<DiaVista> diasEvento,
                                  MedicionVariantes.Vista medicion, CuentaDeVariante cuenta, List<String> avisos) {

        /** Su enlace propio, el que va en el anuncio y mide de dónde vino cada inscripción (specs/011, FR-023). */
        @com.fasterxml.jackson.annotation.JsonProperty("enlace")
        public String enlace() {
            return "/l/" + codigo + "/";
        }

        public VarianteDetalle conSinCambios(boolean sinCambios) {
            return new VarianteDetalle(id, nombre, codigo, estado, etiqueta, versionVigente, versionAprobada,
                    hallazgosAbiertos, saludoWa, rutaUrl, enlacePropio, dominioLandings, dominiosLandings, campanaId, sinCambios,
                    endpointRegistro, versiones, revision, opciones, mapeo, diasEvento, medicion, cuenta, avisos);
        }

        /** Los avisos de R3 al guardar la frase de entrada (no bloquean). */
        public VarianteDetalle conAvisos(List<String> avisos) {
            return new VarianteDetalle(id, nombre, codigo, estado, etiqueta, versionVigente, versionAprobada,
                    hallazgosAbiertos, saludoWa, rutaUrl, enlacePropio, dominioLandings, dominiosLandings, campanaId, sinCambios,
                    endpointRegistro, versiones, revision, opciones, mapeo, diasEvento, medicion, cuenta, avisos);
        }
    }

    /** @param sitio la versión es un sitio del generador (specs/010); {@code url} es donde se ve, sin registrar */
    public record VersionVista(int numero, int bytes, String sha256, String subidoPor, Instant subidoEn,
                               boolean sitio, String url) {

        public VersionVista(int numero, int bytes, String sha256, String subidoPor, Instant subidoEn) {
            this(numero, bytes, sha256, subidoPor, subidoEn, false, null);
        }
    }

    public record RevisionVista(String estado, int version, String motor, String error, List<HallazgoVista> hallazgos) {
    }

    /**
     * @param arreglable  se arregla cambiando el texto del fragmento (botón «Arreglar»)
     * @param propuestas  textos listos para ese cambio; vacío si hay que escribirlo a mano
     */
    public record HallazgoVista(UUID id, String tipo, String severidad, String origen, String fragmento,
                                String esperado, String sugerencia, String estado, String motivoDescarte,
                                boolean arreglable, List<PropuestasDeArreglo.Propuesta> propuestas) {
    }

    public record DiaVista(UUID id, LocalDate fecha, String inicio) {
    }

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final Situaciones situaciones;
    private final EventosDeCampanas eventos;
    private final ConfigDelRegistro registro;
    private final JdbcClient jdbc;
    private final PropuestasDeArreglo propuestas;
    private final DiasDeCampana diasDeCampana;
    private final MedicionVariantes medicion;
    private final DominioLandings dominioLandings;
    private final PasosDeLanding pasos;

    public ConsultasCampanas(CampanaRepository campanas, VarianteRepository variantes, Situaciones situaciones,
                             EventosDeCampanas eventos, ConfigDelRegistro registro, JdbcClient jdbc,
                             PropuestasDeArreglo propuestas, DiasDeCampana diasDeCampana, MedicionVariantes medicion,
                             DominioLandings dominioLandings,
                              PasosDeLanding pasos) {
        this.pasos = pasos;
        this.diasDeCampana = diasDeCampana;
        this.medicion = medicion;
        this.dominioLandings = dominioLandings;
        this.campanas = campanas;
        this.variantes = variantes;
        this.situaciones = situaciones;
        this.eventos = eventos;
        this.registro = registro;
        this.jdbc = jdbc;
        this.propuestas = propuestas;
    }

    @Transactional(readOnly = true)
    public List<CampanaVista> delEvento(UUID eventoId) {
        boolean inscripcionWa = eventos.evento(eventoId).isInscripcionWhatsapp();
        DatosEvento evento = eventos.datos(eventoId);
        return campanas.findByEventoIdOrderByCreadoEnAsc(eventoId).stream()
                .map(c -> vista(c, evento, inscripcionWa))
                .toList();
    }

    @Transactional(readOnly = true)
    public CampanaVista campana(UUID campanaId) {
        Campana c = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        return vista(c, eventos.datos(c.getEventoId()), eventos.evento(c.getEventoId()).isInscripcionWhatsapp());
    }

    @Transactional(readOnly = true)
    public VarianteDetalle variante(UUID varianteId) {
        Situaciones.Situacion s = situaciones.de(varianteId);
        Variante v = s.variante();
        return new VarianteDetalle(v.getId(), v.getNombre(), v.getCodigo(), v.getEstado().name(), pasos.etiquetaConPasos(s),
                v.getVersionVigente(), v.getVersionAprobada(), s.abiertos(), v.getSaludoWa(), v.getRutaUrl(),
                dominioLandings.enlace(v.getDominioUrl(), v.getRutaUrl()), dominioLandings.conectado(v.getDominioUrl()),
                dominioLandings.dominios(), v.getCampanaId(), false,
                registro.endpointRegistro(),
                s.versiones().stream()
                        .map(x -> new VersionVista(x.getNumero(), x.getBytes(), x.getSha256(), x.getSubidoPor(),
                                x.getSubidoEn(), x.esSitio(),
                                x.esSitio() ? "/l/" + v.getCodigo() + "/v" + x.getNumero() + "/?rn_vista=1" : null))
                        .toList(),
                s.revision() == null ? null : new RevisionVista(s.estadoRevision(), s.vigente().orElseThrow().getNumero(),
                        s.revision().getMotor(), s.revision().getError(),
                        s.hallazgos().stream().map(h -> hallazgo(h, s.evento())).toList()),
                s.opciones(), s.mapeo(),
                // Solo las fechas de su campaña (FR-012): una landing no ofrece otros días del evento.
                s.evento().dias().stream()
                        .filter(d -> Aprobacion.deLaCampana(s.evento(), d.id()))
                        .map(d -> new DiaVista(d.id(), d.fecha(), d.inicio() == null ? null : d.inicio().toString()))
                        .toList(),
                medicion.vista(v, s.campana(), s.evento().nombre(), s.vigente()), cuentaDe(v.getRedCuentaId()), List.of());
    }

    /** La cuenta que anuncia, con su marca; {@code null} si la variante no tiene cuenta. */
    private CuentaDeVariante cuentaDe(UUID redCuentaId) {
        if (redCuentaId == null) {
            return null;
        }
        return jdbc.sql("""
                        select c.id, c.red, c.usuario, c.marca_id, m.nombre as marca
                        from crm.red_cuenta c left join crm.marca m on m.id = c.marca_id where c.id = :id""")
                .param("id", redCuentaId)
                .query((rs, n) -> new CuentaDeVariante(rs.getObject("id", UUID.class), rs.getString("red"),
                        rs.getString("usuario"), rs.getObject("marca_id", UUID.class), rs.getString("marca")))
                .optional().orElse(null);
    }

    private CampanaVista vista(Campana c, DatosEvento evento, boolean inscripcionWa) {
        DatosEvento suyo = evento.conDiasCampana(c.getDiaEventoId(), eventos.diasDe(c));
        List<VarianteResumen> suyas = variantes.findByCampanaIdOrderByCreadoEnAsc(c.getId()).stream()
                .map(v -> {
                    Situaciones.Situacion s = situaciones.de(v, c, suyo);
                    return new VarianteResumen(v.getId(), v.getNombre(), v.getCodigo(), v.getEstado().name(),
                            pasos.etiquetaConPasos(s), v.getVersionVigente(), v.getVersionAprobada(), s.abiertos(), v.getSaludoWa(),
                            v.getRutaUrl(), dominioLandings.enlace(v.getDominioUrl(), v.getRutaUrl()),
                            cuentaDe(v.getRedCuentaId()));
                })
                .toList();
        return new CampanaVista(c.getId(), c.getEventoId(), c.getDiaEventoId(), c.getNombre(), c.getCodigo(),
                c.getEstado().name(), c.isRutaActiva(), rutaRespuestas(c.getId()), inscripcionWa, c.getSaludoWa(),
                suyas, dias(c.getId()), c.getVersion(), c.getCiudad(), c.getCupos(), c.getModalidad().name(),
                c.getAcceso().name(), c.getPrecio(), c.getMoneda(), c.getEnlacePago(), c.getComoLlegar(),
                c.getQuienDirige(), c.getHoraRegistro(), c.getModoCobro().name(), List.of());
    }

    private List<DiaCampanaVista> dias(UUID campanaId) {
        return diasDeCampana.de(campanaId).stream()
                .map(d -> new DiaCampanaVista(d.getId(), d.getFecha(), d.getInicio(), d.getFin(), d.getSede(),
                        d.getDireccion(), d.getMapsUrl(),
                        jdbc.sql("select count(*) from crm.inscripcion_dia where dia_evento_id = :d")
                                .param("d", d.getId()).query(Long.class).single(), d.getEnlaceVirtual()))
                .toList();
    }

    /**
     * Las respuestas del bot de su ruta (V17: {@code bot_respuesta.campana_id}). Ya nadie las escribe:
     * eran del bot de Spring, que se quitó; se cuentan las que quedaron.
     */
    private int rutaRespuestas(UUID campanaId) {
        return jdbc.sql("select count(*) from crm.bot_respuesta where campana_id = :c")
                .param("c", campanaId).query(Integer.class).single();
    }

    private HallazgoVista hallazgo(Hallazgo h, DatosEvento evento) {
        boolean abierto = h.getEstado() == Hallazgo.Estado.ABIERTO;
        boolean arreglable = abierto && PropuestasDeArreglo.arreglable(h.getTipo());
        return new HallazgoVista(h.getId(), h.getTipo().name(), h.getSeveridad().name(), h.getOrigen().name(),
                h.getFragmento(), h.getEsperado(), h.getSugerencia(), h.getEstado().name(), h.getMotivoDescarte(),
                arreglable, arreglable ? propuestas.de(h.getTipo(), h.getFragmento(), h.getSugerencia(), evento)
                        : List.of());
    }
}
