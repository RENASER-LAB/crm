package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.OrigenOportunidad;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.EventoRepository;
import com.renaser.crm.renaser_crm.contactos.EtapasManuales;
import com.renaser.crm.renaser_crm.contactos.EtiquetasYNotas;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Junta en memoria, por teléfono, todo lo que el CRM sabe de cada persona: sus inscripciones, su
 * interés, su conversación, sus etiquetas, si pidió la baja y en qué etapa está en cada evento.
 *
 * <p><b>Una persona es un teléfono.</b> Hoy asistente e interesado son filas distintas por evento;
 * el teléfono normalizado (E.164) es lo único que las une, y es también la clave de la supresión.
 *
 * <p><b>El id público del contacto</b> es {@link #idDe(String)}: un UUID v3 calculado del teléfono.
 * Es estable (no cambia al inscribirse en otro evento ni hay que guardarlo en ninguna tabla) y no
 * pone el número en la URL, el historial del navegador ni los logs de Caddy. La ficha acepta además
 * el id de un asistente, de un interesado o de una conversación y lo traduce al teléfono, para que
 * cualquier lista pueda enlazar con lo que ya tiene.
 *
 * <p><b>En memoria a propósito</b>, como la lista de conversaciones: con cientos de personas son
 * seis lecturas y un recorrido. Si algún día son decenas de miles, esto pide SQL con filtros.
 */
@Component
public class IndiceContactos {

    /** Una persona en un evento. */
    public record Oportunidad(UUID eventoId, String evento, ContactoLector.AsistenteFila asistente,
                              ContactoLector.InteresadoFila interes, EtapaOportunidad.Derivada etapa,
                              EtapasManuales.Manual manual, OrigenOportunidad origen) {
    }

    /** Todo lo que se sabe de un teléfono. */
    public record Persona(UUID id, String telefono, String nombre,
                          List<ContactoLector.AsistenteFila> asistentes,
                          List<ContactoLector.InteresadoFila> interes,
                          WhatsAppLector.Conversacion conversacion, List<String> etiquetas,
                          Instant suprimidoEn, List<Oportunidad> oportunidades) {

        public boolean baja() {
            return suprimidoEn != null || asistentes.stream().anyMatch(a -> Estado.BAJA.name().equals(a.estado()));
        }

        /** La temperatura más alta del interés; con evento, solo la de ese evento. */
        public Temperatura temperatura(UUID eventoId) {
            return interes.stream()
                    .filter(i -> eventoId == null || eventoId.equals(i.eventoId()))
                    .map(i -> temperaturaDe(i.temperatura()))
                    .filter(Objects::nonNull)
                    .max(Comparator.naturalOrder()).orElse(null);
        }

        public boolean estaEnEvento(UUID eventoId) {
            return oportunidades.stream().anyMatch(o -> o.eventoId().equals(eventoId));
        }

        /** De qué campaña llegó: la del evento pedido o, sin evento, el primer origen que se conozca. */
        public OrigenOportunidad origen(UUID eventoId) {
            return oportunidades.stream()
                    .filter(o -> eventoId == null || eventoId.equals(o.eventoId()))
                    .map(Oportunidad::origen).filter(Objects::nonNull).findFirst().orElse(null);
        }

        /** ¿Alguna de las oportunidades (o la del evento pedido) viene de esa campaña? */
        public boolean vieneDeCampana(UUID eventoId, UUID campanaId) {
            return oportunidades.stream()
                    .filter(o -> eventoId == null || eventoId.equals(o.eventoId()))
                    .anyMatch(o -> o.origen() != null && campanaId.equals(o.origen().campanaId()));
        }

        public Optional<Oportunidad> en(UUID eventoId) {
            return oportunidades.stream().filter(o -> o.eventoId().equals(eventoId)).findFirst();
        }

        /**
         * Una sola etapa para la lista: la del evento pedido; sin evento, la más avanzada que siga
         * viva, y «Perdido» solo si todas se perdieron. Quien no tiene evento (escribió «hola» y
         * nada más) está en «Nuevo».
         */
        public EtapaOportunidad etapa(UUID eventoId) {
            if (eventoId != null) {
                return en(eventoId).map(o -> o.etapa().etapa()).orElse(null);
            }
            return oportunidades.stream().map(o -> o.etapa().etapa())
                    .filter(e -> e != EtapaOportunidad.PERDIDO)
                    .max(Comparator.naturalOrder())
                    .orElse(oportunidades.isEmpty() ? EtapaOportunidad.NUEVO : EtapaOportunidad.PERDIDO);
        }

        /** Lo último que pasó con esta persona, venga de donde venga. */
        public Instant ultimaActividad() {
            Stream<Instant> conv = conversacion == null ? Stream.empty()
                    : Stream.of(conversacion.ultimoEntranteEn(), conversacion.ultimoSalienteEn(),
                            conversacion.creadoEn());
            return Stream.of(conv,
                            asistentes.stream().map(ContactoLector.AsistenteFila::actualizadoEn),
                            interes.stream().map(ContactoLector.InteresadoFila::ultimoContacto))
                    .flatMap(Function.identity())
                    .filter(Objects::nonNull)
                    .max(Comparator.naturalOrder()).orElse(null);
        }
    }

    /** El índice completo, más los nombres de evento. */
    public record Indice(Map<String, Persona> porTelefono, Map<UUID, String> eventos) {

        public Collection<Persona> personas() {
            return porTelefono.values();
        }

        public Optional<Persona> de(String telefono) {
            return Optional.ofNullable(telefono == null ? null : porTelefono.get(telefono));
        }
    }

    private final ContactoLector lector;
    private final WhatsAppLector whatsapp;
    private final EtiquetasYNotas etiquetas;
    private final EtapasManuales manuales;
    private final EventoRepository eventos;
    private final OrigenesDeOportunidades origenes;

    public IndiceContactos(ContactoLector lector, WhatsAppLector whatsapp, EtiquetasYNotas etiquetas,
                           EtapasManuales manuales, EventoRepository eventos, OrigenesDeOportunidades origenes) {
        this.origenes = origenes;
        this.lector = lector;
        this.whatsapp = whatsapp;
        this.etiquetas = etiquetas;
        this.manuales = manuales;
        this.eventos = eventos;
    }

    /** El id público de un contacto: UUID v3 del teléfono normalizado. */
    public static UUID idDe(String telefono) {
        return UUID.nameUUIDFromBytes(("renaser-contacto:" + telefono).getBytes(StandardCharsets.UTF_8));
    }

    @Transactional(readOnly = true)
    public Indice construir() {
        Map<UUID, String> nombres = eventos.findAll().stream()
                .collect(Collectors.toMap(Evento::getId, Evento::getNombre, (a, b) -> a));
        Map<String, List<ContactoLector.AsistenteFila>> asistentes = lector.asistentes().stream()
                .collect(Collectors.groupingBy(ContactoLector.AsistenteFila::telefono));
        Map<String, List<ContactoLector.InteresadoFila>> interes = lector.interesados().stream()
                .collect(Collectors.groupingBy(ContactoLector.InteresadoFila::telefono));
        Map<String, WhatsAppLector.Conversacion> conversaciones = whatsapp.conversaciones().stream()
                .filter(c -> c.telefonoNormalizado() != null)
                .collect(Collectors.toMap(WhatsAppLector.Conversacion::telefonoNormalizado, Function.identity(),
                        (a, b) -> a));
        Map<String, List<String>> etiquetasDe = etiquetas.etiquetasPorTelefono();
        Map<String, Instant> suprimidos = lector.suprimidos();
        Map<String, EtapasManuales.Manual> marcas = manuales.todas().stream()
                .collect(Collectors.toMap(p -> clave(p.telefono(), p.eventoId()), Function.identity(), (a, b) -> a));
        Map<String, OrigenOportunidad> origen = origenes.todos();

        Set<String> telefonos = new LinkedHashSet<>();
        telefonos.addAll(asistentes.keySet());
        telefonos.addAll(interes.keySet());
        telefonos.addAll(conversaciones.keySet());

        Map<String, Persona> personas = new TreeMap<>();
        for (String tel : telefonos) {
            if (tel == null || tel.isBlank()) {
                continue;
            }
            List<ContactoLector.AsistenteFila> suyos = asistentes.getOrDefault(tel, List.of());
            List<ContactoLector.InteresadoFila> suInteres = interes.getOrDefault(tel, List.of());
            Instant suprimido = suprimidos.get(tel);
            personas.put(tel, new Persona(idDe(tel), tel, nombre(suyos, suInteres), suyos, suInteres,
                    conversaciones.get(tel), etiquetasDe.getOrDefault(tel, List.of()), suprimido,
                    oportunidades(tel, suyos, suInteres, suprimido != null, marcas, origen, nombres)));
        }
        return new Indice(personas, nombres);
    }

    /**
     * El teléfono de un contacto a partir de cualquier id que la consola tenga a mano: el del
     * contacto, el de un asistente, el de un interesado o el de una conversación.
     */
    public Optional<String> resolver(Indice indice, UUID clave) {
        if (clave == null) {
            return Optional.empty();
        }
        for (Persona p : indice.personas()) {
            if (p.id().equals(clave)
                    || p.asistentes().stream().anyMatch(a -> clave.equals(a.id()))
                    || p.interes().stream().anyMatch(i -> clave.equals(i.id()))
                    || (p.conversacion() != null && clave.equals(p.conversacion().id()))) {
                return Optional.of(p.telefono());
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ interno

    private static List<Oportunidad> oportunidades(String tel, List<ContactoLector.AsistenteFila> asistentes,
                                                   List<ContactoLector.InteresadoFila> interes,
                                                   boolean suprimido, Map<String, EtapasManuales.Manual> marcas,
                                                   Map<String, OrigenOportunidad> origenes,
                                                   Map<UUID, String> nombres) {
        Set<UUID> eventos = new LinkedHashSet<>();
        asistentes.stream().map(ContactoLector.AsistenteFila::eventoId).filter(Objects::nonNull).forEach(eventos::add);
        interes.stream().map(ContactoLector.InteresadoFila::eventoId).filter(Objects::nonNull).forEach(eventos::add);

        List<Oportunidad> lista = new ArrayList<>();
        for (UUID evento : eventos) {
            ContactoLector.AsistenteFila asistente = asistentes.stream()
                    .filter(a -> evento.equals(a.eventoId())).findFirst().orElse(null);
            ContactoLector.InteresadoFila suInteres = interes.stream()
                    .filter(i -> evento.equals(i.eventoId())).findFirst().orElse(null);
            EtapasManuales.Manual manual = marcas.get(clave(tel, evento));
            boolean perdidaAMano = manual != null && EtapasManuales.PERDIDO.equals(manual.etapa());
            EtapaOportunidad marca = manual == null || perdidaAMano ? null : EtapaOportunidad.valueOf(manual.etapa());
            EtapaOportunidad.Derivada etapa = EtapaOportunidad.derivar(
                    asistente == null ? null : estadoDe(asistente.estado()),
                    suInteres == null ? null : temperaturaDe(suInteres.temperatura()),
                    suprimido, perdidaAMano, marca);
            lista.add(new Oportunidad(evento, nombres.get(evento), asistente, suInteres, etapa, manual,
                    origenes.get(OrigenesDeOportunidades.clave(tel, evento))));
        }
        return List.copyOf(lista);
    }

    /** El nombre que dio en su inscripción más reciente; si nunca se inscribió, el que dio al bot. */
    private static String nombre(List<ContactoLector.AsistenteFila> asistentes,
                                 List<ContactoLector.InteresadoFila> interes) {
        return asistentes.stream()
                .filter(a -> a.nombre() != null && !a.nombre().isBlank())
                .max(Comparator.comparing(ContactoLector.AsistenteFila::creadoEn,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(ContactoLector.AsistenteFila::nombre)
                .or(() -> interes.stream()
                        .filter(i -> i.nombre() != null && !i.nombre().isBlank())
                        .max(Comparator.comparing(ContactoLector.InteresadoFila::ultimoContacto,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                        .map(ContactoLector.InteresadoFila::nombre))
                .orElse(null);
    }

    private static String clave(String tel, UUID evento) {
        return tel + "|" + evento;
    }

    static Estado estadoDe(String valor) {
        try {
            return valor == null ? null : Estado.valueOf(valor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Temperatura temperaturaDe(String valor) {
        try {
            return valor == null ? null : Temperatura.valueOf(valor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
