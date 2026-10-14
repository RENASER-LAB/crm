package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.aplicacion.EventosDeCampanas;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.campanas.revision.HuellaEvento;
import com.renaser.crm.renaser_crm.shared.FormatoParaPersonas;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las filas de datos que pinta el flyer —FECHA, HORA y SEDE, como mucho tres— calculadas desde los
 * días de la campaña en cada lectura (specs/003, R4, T013). La IA nunca escribe una fecha: el
 * contenido no las lleva, y estas filas salen de aquí con {@link FormatoParaPersonas}.
 *
 * <p>Reglas (entrevista de T013):
 * <ul>
 *   <li>FECHA: los días anunciados, cada uno con su nombre: «viernes 25 y sábado 26 de setiembre»;</li>
 *   <li>HORA: solo el inicio, «5:00 p. m.»;</li>
 *   <li>SEDE: una vez si es la misma;</li>
 *   <li>«todos los días» son los que aún no terminaron, para no anunciar un día pasado. Si ya
 *   terminaron todos, se muestran todos, con {@code campanaPasada}. Los elegidos a mano se respetan
 *   tal cual (entrevista de T032);</li>
 *   <li>con sedes u horas de inicio distintas, o si la fila no cabe en el ancho del flyer, los días
 *   <b>no caben</b>: las filas enseñan todo (las horas y sedes juntas, en el orden de los días) para
 *   que se vea el problema, la consola propone limitar los días y la descarga queda bloqueada hasta
 *   hacerlo.</li>
 * </ul>
 *
 * <p>La huella es el sha256 de lo que se pinta (las filas y los días anunciados), no la de
 * {@link HuellaEvento}, que no incluye la sede propia de cada día: si cambiara, el aviso de «los
 * datos cambiaron desde tu descarga» no saltaría.
 */
@Component
public class DatosDelFlyer {

    public enum Etiqueta { FECHA, HORA, SEDE }

    /** Lo que falta para poder generar (FR-004). */
    public enum Falta { FECHA, HORA_INICIO, SEDE }

    public record Fila(Etiqueta etiqueta, String valor) {
    }

    /**
     * @param dias          los días anunciados, por fecha y hora, con su sede ya resuelta
     * @param diasCampana   todos los días de la campaña, por fecha y hora: entre ellos se eligen los anunciados
     * @param faltan        vacío si se puede generar: algún día anunciado tiene fecha, hora de inicio y sede
     * @param campanaPasada todos los días anunciados ya terminaron
     */
    /**
     * @param huella   la de las filas y los días; para el aviso de datos cambiados, {@link #huellaDeLaImagen}
     * @param programa el nombre del evento, que pintan los diseños dorado y claro (R14)
     */
    public record Datos(List<Fila> filas, List<DatosEvento.Dia> dias, List<DatosEvento.Dia> diasCampana,
                        boolean diasNoCaben, List<Falta> faltan, boolean campanaPasada, String huella, ZoneId zona,
                        String programa, DeLaCampana deLaCampana) {

        public Datos(List<Fila> filas, List<DatosEvento.Dia> dias, List<DatosEvento.Dia> diasCampana,
                     boolean diasNoCaben, List<Falta> faltan, boolean campanaPasada, String huella, ZoneId zona,
                     String programa) {
            this(filas, dias, diasCampana, diasNoCaben, faltan, campanaPasada, huella, zona, programa,
                    DeLaCampana.NADA);
        }

        Datos con(DeLaCampana c) {
            return new Datos(filas, dias, diasCampana, diasNoCaben, faltan, campanaPasada, huella, zona, programa, c);
        }
    }

    /**
     * Lo que el flyer ya no pide porque se escribió una vez en el evento y la campaña (specs/011, FR-011): quién
     * dirige (el de la campaña si cambia, si no el del evento), su rol, los cupos y la modalidad. El flyer solo
     * guarda los suyos si alguien los cambió ahí; si no, valen estos ({@link #ponente}, {@link #rol}…).
     */
    public record DeLaCampana(String ponente, String rol, Integer cupos, Flyer.Modalidad modalidad) {
        static final DeLaCampana NADA = new DeLaCampana(null, null, null, null);
    }

    public static String ponente(Datos d, Flyer f) {
        return f != null && f.getNombrePonente() != null ? f.getNombrePonente() : d.deLaCampana().ponente();
    }

    public static String rol(Datos d, Flyer f) {
        return f != null && f.getRolPonente() != null ? f.getRolPonente() : d.deLaCampana().rol();
    }

    public static Integer cupos(Datos d, Flyer f) {
        return f != null && f.getCupos() != null ? f.getCupos() : d.deLaCampana().cupos();
    }

    public static Flyer.Modalidad modalidad(Datos d, Flyer f) {
        return f != null && f.getModalidad() != null ? f.getModalidad() : d.deLaCampana().modalidad();
    }

    // ---- la fila del flyer de UHGO: Geist semibold ≈ 0,56 em por carácter, la letra baja hasta 22 px
    // como mínimo, 56 px entre columnas y 76 px de margen a cada lado de los 1080 de ancho.
    static final int ANCHO_UTIL = 1080 - 76 * 2;
    static final double TALLA_MINIMA = 22;
    private static final double EM_VALOR = 0.56;
    private static final double ANCHO_ETIQUETA_POR_CARACTER = 18 * 0.85;
    private static final int HUECO = 56;

    private static final Comparator<DatosEvento.Dia> POR_FECHA =
            Comparator.comparing(DatosEvento.Dia::fecha).thenComparing(DatosEvento.Dia::inicio);

    private final CampanaRepository campanas;
    private final EventosDeCampanas eventos;
    private final Clock reloj;

    public DatosDelFlyer(CampanaRepository campanas, EventosDeCampanas eventos, Clock reloj) {
        this.campanas = campanas;
        this.eventos = eventos;
        this.reloj = reloj;
    }

    /**
     * Los datos del flyer de una campaña.
     *
     * @param diasAnunciados los del flyer; {@code null} son todos los días de la campaña que no han terminado
     */
    @Transactional(readOnly = true)
    public Datos de(UUID campanaId, List<UUID> diasAnunciados) {
        var campana = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        DatosEvento evento = eventos.datos(campana);
        return armar(diasDeLaCampana(evento), diasAnunciados, evento.zona(), reloj.instant(), evento.nombre())
                .con(deLaCampana(campana, eventos.evento(campana.getEventoId())));
    }

    /**
     * Quién dirige, rol, cupos y modalidad desde el evento y la campaña. La modalidad solo cuenta en una campaña
     * con los datos de la spec 011 (con ciudad): una de antes no tenía modalidad y su flyer no debe cambiar.
     */
    static DeLaCampana deLaCampana(Campana c, Evento e) {
        String ponente = c.getQuienDirige() != null ? c.getQuienDirige() : e.getQuienDirige();
        String rol = ponente == null ? null : e.getQuienDirigeRol() != null ? e.getQuienDirigeRol() : Evento.ROL_POR_DEFECTO;
        Flyer.Modalidad modalidad = c.getCiudad() == null ? null
                : c.getModalidad() == CondicionesCampana.Modalidad.VIRTUAL ? Flyer.Modalidad.VIRTUAL
                : Flyer.Modalidad.PRESENCIAL;
        return new DeLaCampana(ponente, rol, c.getCupos(), modalidad);
    }

    /** Los días de la campaña; una campaña sin días propios es de todo el evento. */
    static List<DatosEvento.Dia> diasDeLaCampana(DatosEvento evento) {
        Set<UUID> suyos = evento.diasCampana();
        return evento.dias().stream()
                .filter(d -> suyos.isEmpty() || suyos.contains(d.id()))
                .sorted(POR_FECHA)
                .toList();
    }

    /** El cálculo, sin base de datos ni nombre del programa. */
    static Datos armar(List<DatosEvento.Dia> diasCampana, List<UUID> anunciados, ZoneId zona, Instant ahora) {
        return armar(diasCampana, anunciados, zona, ahora, null);
    }

    /** El cálculo, sin base de datos. */
    static Datos armar(List<DatosEvento.Dia> diasCampana, List<UUID> anunciados, ZoneId zona, Instant ahora,
                       String programa) {
        List<DatosEvento.Dia> dias = anunciados(diasCampana, anunciados, zona, ahora);
        List<Falta> faltan = faltan(dias);

        List<Fila> filas = new ArrayList<>();
        Set<LocalTime> horas = new LinkedHashSet<>();
        Set<String> sedes = new LinkedHashSet<>();
        boolean algunoSinSede = false;
        for (DatosEvento.Dia d : dias) {
            horas.add(d.inicio());
            String sede = limpia(d.sede());
            if (sede == null) {
                algunoSinSede = true;
            } else {
                sedes.add(sede);
            }
        }
        if (!dias.isEmpty()) {
            filas.add(new Fila(Etiqueta.FECHA, FormatoParaPersonas.fechas(dias.stream().map(DatosEvento.Dia::fecha).toList())));
            filas.add(new Fila(Etiqueta.HORA, unir(horas.stream().map(FormatoParaPersonas::hora).toList())));
            if (!sedes.isEmpty()) {
                filas.add(new Fila(Etiqueta.SEDE, unir(List.copyOf(sedes))));
            }
        }

        // Un día sin sede junto a otro con sede tampoco cabe: la fila diría la sede de otro día.
        boolean sedesDistintas = sedes.size() > 1 || (algunoSinSede && !sedes.isEmpty());
        boolean diasNoCaben = horas.size() > 1 || sedesDistintas || !cabe(filas);
        boolean pasada = !dias.isEmpty() && dias.stream().allMatch(d -> termino(d, zona, ahora));
        return new Datos(List.copyOf(filas), dias, diasCampana.stream().sorted(POR_FECHA).toList(), diasNoCaben, faltan,
                pasada, huella(filas, dias), zona, programa == null || programa.isBlank() ? null : programa.strip());
    }

    /**
     * Los anunciados que siguen siendo de la campaña. Si ya no queda ninguno (los quitaron de la
     * campaña después de elegirlos), se vuelve a todos: un flyer nunca se queda sin días.
     *
     * <p>Sin elección ({@code null}), todos los que aún no terminaron; si terminaron todos, todos
     * (entrevista de T032).
     */
    private static List<DatosEvento.Dia> anunciados(List<DatosEvento.Dia> diasCampana, List<UUID> anunciados,
                                                    ZoneId zona, Instant ahora) {
        List<DatosEvento.Dia> todos = diasCampana.stream().sorted(POR_FECHA).toList();
        if (anunciados == null) {
            List<DatosEvento.Dia> porVenir = todos.stream().filter(d -> !termino(d, zona, ahora)).toList();
            return porVenir.isEmpty() ? todos : porVenir;
        }
        Set<UUID> elegidos = new HashSet<>(anunciados);
        List<DatosEvento.Dia> quedan = todos.stream().filter(d -> elegidos.contains(d.id())).toList();
        return quedan.isEmpty() ? todos : quedan;
    }

    /** El día ya terminó en la zona del evento: a su hora de fin, o a la de inicio si no tiene fin. */
    static boolean termino(DatosEvento.Dia d, ZoneId zona, Instant ahora) {
        return d.fecha().atTime(d.fin() == null ? d.inicio() : d.fin()).atZone(zona).toInstant().isBefore(ahora);
    }

    /** FR-004: basta con un día anunciado completo. Si ninguno lo está, se dice qué falta. */
    private static List<Falta> faltan(List<DatosEvento.Dia> dias) {
        boolean algunoCompleto = dias.stream()
                .anyMatch(d -> d.fecha() != null && d.inicio() != null && limpia(d.sede()) != null);
        if (algunoCompleto) {
            return List.of();
        }
        List<Falta> faltan = new ArrayList<>();
        if (dias.stream().noneMatch(d -> d.fecha() != null)) {
            faltan.add(Falta.FECHA);
        }
        if (dias.stream().noneMatch(d -> d.inicio() != null)) {
            faltan.add(Falta.HORA_INICIO);
        }
        if (dias.stream().noneMatch(d -> limpia(d.sede()) != null)) {
            faltan.add(Falta.SEDE);
        }
        return List.copyOf(faltan);
    }

    /**
     * ¿Cabe la fila en el flyer? La misma cuenta que la plantilla de UHGO, con la letra más pequeña
     * que llega a usar: si ni así cabe, la plantilla la saca de los márgenes.
     */
    static boolean cabe(List<Fila> filas) {
        if (filas.isEmpty()) {
            return true;
        }
        double ancho = filas.stream()
                .mapToDouble(f -> Math.max(f.valor().length() * TALLA_MINIMA * EM_VALOR,
                        f.etiqueta().name().length() * ANCHO_ETIQUETA_POR_CARACTER) + HUECO)
                .sum() - HUECO;
        return ancho <= ANCHO_UTIL;
    }

    private static String unir(List<String> partes) {
        if (partes.size() <= 1) {
            return partes.isEmpty() ? "" : partes.getFirst();
        }
        return String.join(", ", partes.subList(0, partes.size() - 1)) + " y " + partes.getLast();
    }

    /**
     * La huella de todo lo que pinta la imagen fuera del texto de la versión: las filas y los días,
     * el nombre del programa, y el ponente, su rol, los cupos y la modalidad del flyer (R16). Es la
     * que se guarda al descargar y la que se compara para el aviso de datos cambiados (FR-028).
     */
    public static String huellaDeLaImagen(Datos d, Flyer flyer) {
        StringBuilder sb = new StringBuilder(d.huella()).append('\n');
        sb.append("programa=").append(Objects.toString(d.programa(), "")).append('\n');
        if (flyer != null || d.deLaCampana() != DeLaCampana.NADA) {
            sb.append("ponente=").append(Objects.toString(ponente(d, flyer), "")).append('\n');
            sb.append("rol=").append(Objects.toString(rol(d, flyer), "")).append('\n');
            sb.append("cupos=").append(Objects.toString(cupos(d, flyer), "")).append('\n');
            sb.append("modalidad=").append(Objects.toString(modalidad(d, flyer), "")).append('\n');
        }
        return HuellaEvento.sha256(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String huella(List<Fila> filas, List<DatosEvento.Dia> dias) {
        StringBuilder sb = new StringBuilder();
        filas.forEach(f -> sb.append(f.etiqueta()).append('=').append(f.valor()).append('\n'));
        dias.stream().map(DatosEvento.Dia::id).filter(Objects::nonNull).map(UUID::toString).sorted()
                .forEach(id -> sb.append("dia=").append(id).append('\n'));
        return HuellaEvento.sha256(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String limpia(String texto) {
        return texto == null || texto.isBlank() ? null : texto.strip();
    }
}
