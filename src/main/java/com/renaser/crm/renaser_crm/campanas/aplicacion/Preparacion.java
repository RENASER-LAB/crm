package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.NumeroDelEvento;
import com.renaser.crm.renaser_crm.campanas.aplicacion.CampanaBloqueadaException.Motivo;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * La «Lista para publicar» de una campaña (specs/011, historia 3, FR-016): cada pieza con su estado, por qué
 * está pendiente en llano y la acción que lo resuelve. Se calcula en cada lectura, sin tabla: depende de cómo
 * están ahora las landings, el flyer, el evento y lo que el bot ya leyó.
 *
 * <p>Piezas: una por landing activa ({@code landing:<id>}), el flyer, el enlace de WhatsApp con su QR, el
 * evento publicado con su inscripción y «el bot lo reconoce». Solo el enlace de WhatsApp decide si está
 * {@code lista}: la landing y el flyer son opcionales y no bloquean (hay campañas solo por WhatsApp). El evento
 * y el bot los resuelve «Aprobar y publicar» y solo se informan.
 */
@Service
public class Preparacion {

    public enum Estado { LISTO, PENDIENTE, EN_CURSO, FALLIDO }

    public enum Accion { ARREGLAR, DESCARTAR, REINTENTAR, SUBIR, APROBAR, GENERAR_ENLACE, ESPERAR, ELEGIR_GRUPO }

    /** {@code Pieza} del contrato. {@code varianteId} solo en las de landing, para enlazar su detalle. */
    public record Pieza(String clave, String titulo, Estado estado, String motivo, Accion accion,
                        BorradorVista borrador, UUID varianteId) {
    }

    /** {@code Preparacion} del contrato. */
    public record Vista(UUID campanaId, boolean lista, boolean publicada, boolean dePago, List<Pieza> piezas) {

        public List<String> pendientes() {
            return piezas.stream().filter(p -> Preparacion.decide(p) && p.estado() != Estado.LISTO)
                    .map(Pieza::clave).toList();
        }
    }

    private static final Set<String> SOLO_INFORMAN = Set.of("evento", "bot", "grupo");

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final Situaciones situaciones;
    private final EventosDeCampanas eventos;
    private final FlyerRepository flyers;
    private final VersionFlyerRepository versionesFlyer;
    private final BorradoresIA borradores;
    private final CampanasProperties propiedades;
    private final JdbcClient jdbc;
    private final NumeroDelEvento numeros;

    private final PasosDeLanding pasos;

    public Preparacion(CampanaRepository campanas, VarianteRepository variantes, Situaciones situaciones,
                       EventosDeCampanas eventos, FlyerRepository flyers, VersionFlyerRepository versionesFlyer,
                       BorradoresIA borradores, CampanasProperties propiedades, JdbcClient jdbc, NumeroDelEvento numeros,
                       PasosDeLanding pasos) {
        this.pasos = pasos;
        this.numeros = numeros;
        this.campanas = campanas;
        this.variantes = variantes;
        this.situaciones = situaciones;
        this.eventos = eventos;
        this.flyers = flyers;
        this.versionesFlyer = versionesFlyer;
        this.borradores = borradores;
        this.propiedades = propiedades;
        this.jdbc = jdbc;
    }

    /** La landing y el flyer son opcionales: hay campañas que van solo por WhatsApp (se ven, pero no bloquean). */
    static boolean esOpcional(Pieza p) {
        return p.clave().startsWith("landing") || "flyer".equals(p.clave());
    }

    static boolean decide(Pieza p) {
        return !SOLO_INFORMAN.contains(p.clave()) && !esOpcional(p);
    }

    @Transactional
    public Vista de(UUID campanaId) {
        Campana c = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        Evento evento = eventos.evento(c.getEventoId());
        DatosEvento datos = eventos.datos(c);
        List<BorradorVista> suyos = borradores.de(campanaId);
        Map<UUID, BorradorVista> porLanding = suyos.stream().filter(b -> "LANDING".equals(b.tipo()))
                .collect(Collectors.toMap(BorradorVista::varianteId, b -> b, (a, b) -> b));
        BorradorVista delFlyer = suyos.stream().filter(b -> "FLYER".equals(b.tipo())).reduce((a, b) -> b).orElse(null);

        List<Pieza> piezas = new ArrayList<>();
        List<Variante> activas = variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId).stream()
                .filter(v -> !v.archivada()).toList();
        for (Variante v : activas) {
            piezas.add(landing(v, c, datos, porLanding.get(v.getId())));
        }
        if (activas.isEmpty()) {
            piezas.add(new Pieza("landing", "Landing", Estado.PENDIENTE,
                    "Esta campaña todavía no tiene landing: crea una o sube una hecha afuera.", Accion.SUBIR, null, null));
        }
        piezas.add(flyer(campanaId, delFlyer));
        piezas.add(enlace(c.getEventoId()));
        piezas.add(grupo(campanaId));
        piezas.add(evento(c, evento));
        piezas.add(bot(evento));

        boolean lista = piezas.stream().filter(Preparacion::decide).allMatch(p -> p.estado() == Estado.LISTO)
                && !c.archivada();
        return new Vista(campanaId, lista, evento.isPublicado(), c.dePago(), List.copyOf(piezas));
    }

    // ------------------------------------------------------------------ piezas

    private Pieza landing(Variante v, Campana c, DatosEvento datos, BorradorVista borrador) {
        String clave = "landing:" + v.getId();
        String titulo = v.getNombre();
        if (borrador != null && ("EN_COLA".equals(borrador.estado()) || "PREPARANDO".equals(borrador.estado()))) {
            return new Pieza(clave, titulo, Estado.EN_CURSO, borrador.etapa() == null ? "La IA la está preparando."
                    : borrador.etapa(), Accion.ESPERAR, borrador, v.getId());
        }
        Situaciones.Situacion s = situaciones.de(v, c, datos);
        if (s.vigente().isEmpty()) {
            if (borrador != null && "FALLIDO".equals(borrador.estado())) {
                return new Pieza(clave, titulo, Estado.FALLIDO, borrador.motivo(), Accion.REINTENTAR, borrador, v.getId());
            }
            return new Pieza(clave, titulo, Estado.PENDIENTE,
                    "Todavía no tiene página: pídela a la IA o sube una hecha afuera.", Accion.SUBIR, borrador, v.getId());
        }
        Integer aprobada = v.getVersionAprobada();
        boolean publicada = pasos.publicada(v.getId());
        if (aprobada != null && aprobada == s.vigente().get().getNumero()) {
            // specs/033: «Lista» solo cuando está Publicada (se comprobó en su dirección), no al aprobarla.
            return publicada ? new Pieza(clave, titulo, Estado.LISTO, null, null, borrador, v.getId())
                    : new Pieza(clave, titulo, Estado.PENDIENTE, "Aprobada · falta comprobar que funciona en su "
                    + "dirección (paso 6).", Accion.APROBAR, borrador, v.getId());
        }
        List<Motivo> motivos = s.motivos(false);
        if (motivos.contains(Motivo.REVISION_EN_CURSO)) {
            return new Pieza(clave, titulo, Estado.EN_CURSO, "Revisando que las fechas, horas y sede cuadren con la "
                    + "campaña.", Accion.ESPERAR, borrador, v.getId());
        }
        if (motivos.contains(Motivo.REVISION_DESACTUALIZADA)) {
            return new Pieza(clave, titulo, Estado.PENDIENTE, "Cambiaron las fechas o la sede después de revisarla: "
                    + "vuelve a revisarla.", Accion.ARREGLAR, borrador, v.getId());
        }
        if (motivos.contains(Motivo.HALLAZGOS_ABIERTOS)) {
            List<Hallazgo> bloquean = s.hallazgos().stream().filter(Hallazgo::bloquea).toList();
            String primero = bloquean.isEmpty() ? "" : " " + bloquean.getFirst().getSugerencia();
            return new Pieza(clave, titulo, Estado.PENDIENTE, (bloquean.size() == 1 ? "Tiene 1 problema que impide "
                    + "publicarla." : "Tiene " + bloquean.size() + " problemas que impiden publicarla.") + primero,
                    Accion.ARREGLAR, borrador, v.getId());
        }
        if (motivos.contains(Motivo.MAPEO_INCOMPLETO)) {
            return new Pieza(clave, titulo, Estado.PENDIENTE, "Falta confirmar a qué fecha va cada opción del "
                    + "formulario.", Accion.APROBAR, borrador, v.getId());
        }
        if (motivos.contains(Motivo.FALTA_CONFIRMACION_MANUAL)) {
            return new Pieza(clave, titulo, Estado.PENDIENTE, "La revisión automática no estuvo disponible: mira las "
                    + "fechas a mano y apruébala.", Accion.APROBAR, borrador, v.getId());
        }
        if (!publicada) {
            List<Motivo> faltan = pasos.motivosParaAprobar(s);
            if (faltan.contains(Motivo.MEDICION_PENDIENTE)) {
                return new Pieza(clave, titulo, Estado.PENDIENTE, "Paso 3 de 6: falta elegir el Pixel y las etapas.",
                        Accion.APROBAR, borrador, v.getId());
            }
            if (faltan.contains(Motivo.DIRECCION_PENDIENTE)) {
                return new Pieza(clave, titulo, Estado.PENDIENTE, "Paso 4 de 6: falta decir dónde vivirá la página.",
                        Accion.APROBAR, borrador, v.getId());
            }
            if (faltan.contains(Motivo.DOMINIO_NO_HABILITADO)) {
                return new Pieza(clave, titulo, Estado.PENDIENTE, "Paso 4 de 6: su dominio todavía no puede inscribir; "
                        + "pide al equipo técnico que lo habilite.", Accion.APROBAR, borrador, v.getId());
            }
        }
        String motivo = aprobada != null ? "Hay una página nueva sin aprobar; la anterior sigue publicada."
                : "Revisada y sin problemas: apruébala.";
        return new Pieza(clave, titulo, Estado.PENDIENTE, motivo, Accion.APROBAR, borrador, v.getId());
    }

    private Pieza flyer(UUID campanaId, BorradorVista borrador) {
        if (borrador != null && ("EN_COLA".equals(borrador.estado()) || "PREPARANDO".equals(borrador.estado()))) {
            return new Pieza("flyer", "Flyer", Estado.EN_CURSO, borrador.etapa() == null ? "La IA lo está preparando."
                    : borrador.etapa(), Accion.ESPERAR, borrador, null);
        }
        Flyer flyer = flyers.findById(campanaId).orElse(null);
        if (flyer != null && flyer.getVersionEnUsoId() != null) {
            String motivo = borrador != null && "LISTO".equals(borrador.estado())
                    ? "La IA dejó en uso una de sus versiones: revísala o elige otra en el flyer." : null;
            return new Pieza("flyer", "Flyer", Estado.LISTO, motivo, null, borrador, null);
        }
        if (!versionesFlyer.findByCampanaIdOrderByNumeroDesc(campanaId).isEmpty()) {
            return new Pieza("flyer", "Flyer", Estado.PENDIENTE, "Hay versiones listas: elige la que se usa.",
                    Accion.APROBAR, borrador, null);
        }
        if (borrador != null && "FALLIDO".equals(borrador.estado())) {
            return new Pieza("flyer", "Flyer", Estado.FALLIDO, borrador.motivo(), Accion.REINTENTAR, borrador, null);
        }
        return new Pieza("flyer", "Flyer", Estado.PENDIENTE, "Todavía no tiene flyer: hazlo en la pantalla del flyer.",
                Accion.ARREGLAR, borrador, null);
    }

    private Pieza enlace(UUID eventoId) {
        // El primer número del evento (spec 025) y, si no eligió ninguno, el de siempre.
        String numero = numeros.de(eventoId);
        if (numero == null || numero.isBlank()) {
            return new Pieza("enlace", "Enlace de WhatsApp y QR", Estado.PENDIENTE, "Falta el número de WhatsApp del "
                    + "bot en la configuración del CRM: pídeselo al equipo técnico.", null, null, null);
        }
        return new Pieza("enlace", "Enlace de WhatsApp y QR", Estado.LISTO, null, null, null, null);
    }

    /**
     * El grupo de WhatsApp que el bot le da a quien llega por esta campaña (specs/013). Solo informa: sin grupo el
     * bot usa el general, así que no impide publicar. El grupo efectivo es el de la campaña o, si no, el del evento,
     * siempre que esté encendido.
     */
    private Pieza grupo(UUID campanaId) {
        String titulo = "Grupo de WhatsApp";
        List<String> nombre = jdbc.sql("""
                select coalesce(gc.nombre, ge.nombre) from crm.campana c join crm.evento ev on ev.id = c.evento_id
                left join crm.grupo_whatsapp gc on gc.id = c.grupo_whatsapp_id and gc.activo = true
                left join crm.grupo_whatsapp ge on ge.id = ev.grupo_whatsapp_id and ge.activo = true
                where c.id = :c""").param("c", campanaId).query(String.class).list();
        if (nombre.isEmpty() || nombre.getFirst() == null) {
            return new Pieza("grupo", titulo, Estado.PENDIENTE, "Esta campaña no tiene grupo de WhatsApp: el bot dará "
                    + "el grupo general. Elige el de su zona.", Accion.ELEGIR_GRUPO, null, null);
        }
        return new Pieza("grupo", titulo, Estado.LISTO, "El bot da el grupo «" + nombre.getFirst() + "» a quien sea "
                + "de esa zona.", null, null, null);
    }

    private Pieza evento(Campana c, Evento e) {
        // Con cobro del CRM (specs/018) el bot inscribe y entrega el código: como una gratuita, necesita la inscripción.
        boolean porEnlace = c.dePago() && c.getModoCobro() != CondicionesCampana.ModoCobro.CRM;
        String titulo = porEnlace ? "Evento publicado" : "Evento publicado e inscripción por WhatsApp";
        if (!e.isPublicado()) {
            return new Pieza("evento", titulo, Estado.PENDIENTE, "Se publica al pulsar «Aprobar y publicar».", null,
                    null, null);
        }
        if (!porEnlace && !e.isInscripcionWhatsapp()) {
            return new Pieza("evento", titulo, Estado.PENDIENTE, "El evento está publicado, pero la inscripción por "
                    + "WhatsApp está apagada: «Aprobar y publicar» la enciende.", Accion.APROBAR, null, null);
        }
        String listo = porEnlace ? "Publicado. Se inscriben pagando por su enlace."
                : c.dePago() ? "Publicado, con inscripción por WhatsApp: cada persona recibe su código de pago."
                : "Publicado, con inscripción por WhatsApp.";
        return new Pieza("evento", titulo, Estado.LISTO, listo, null, null, null);
    }

    private Pieza bot(Evento e) {
        String titulo = "El bot reconoce el evento";
        if (!e.isPublicado()) {
            return new Pieza("bot", titulo, Estado.PENDIENTE, "El bot lo reconoce cuando el evento esté publicado.",
                    null, null, null);
        }
        List<Boolean> ultima = jdbc.sql("select retirada from crm.conversacion_publicacion where entidad_externa = :e"
                        + " order by revision desc limit 1")
                .param("e", "evento:" + e.getId()).query(Boolean.class).list();
        if (!ultima.isEmpty() && !ultima.getFirst()) {
            return new Pieza("bot", titulo, Estado.LISTO, "El bot ya lo reconoce.", null, null, null);
        }
        return new Pieza("bot", titulo, Estado.EN_CURSO, "El bot lo verá en menos de un minuto.", Accion.ESPERAR,
                null, null);
    }
}
