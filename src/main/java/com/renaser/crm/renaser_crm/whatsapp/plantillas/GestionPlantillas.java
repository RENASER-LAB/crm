package com.renaser.crm.renaser_crm.whatsapp.plantillas;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.CatalogoPlantillas;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaProperties;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaRepository;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Plantillas de WhatsApp desde la consola, como en ManyChat: se escriben aquí, se mandan a Meta, la
 * revisión automática de Meta decide (las de utilidad suelen tardar minutos) y el estado vuelve por
 * el webhook {@code message_template_status_update} o por la sincronización.
 *
 * <p><b>El gate se entera a la vez.</b> Cada cambio de estado se copia también a la tabla
 * {@code plantilla} de V1, que es la que lee {@code PersistentChannelPolicy} antes de cada envío. Sin
 * eso, una plantilla aprobada hace un minuto seguiría {@code DESCONOCIDA} hasta la siguiente pasada
 * de {@code SincronizadorPlantillas} (cada 15 min) y sus envíos saldrían suprimidos.
 */
@Service
public class GestionPlantillas implements CatalogoPlantillas {

    private static final Logger log = LoggerFactory.getLogger(GestionPlantillas.class);
    private static final TypeReference<List<String>> LISTA = new TypeReference<>() {
    };
    private static final String ENTIDAD = "PLANTILLA_WHATSAPP";
    private static final String ACTOR_META = "meta";

    private final PlantillaWhatsAppRepository plantillas;
    private final PlantillaRepository gate;
    private final ObjectProvider<PlantillasMeta> meta;
    private final MetaProperties propiedades;
    private final AuditoriaService auditoria;
    private final ObjectMapper json;
    private final Clock reloj;

    public GestionPlantillas(PlantillaWhatsAppRepository plantillas, PlantillaRepository gate, ObjectProvider<PlantillasMeta> meta,
                             MetaProperties propiedades, AuditoriaService auditoria, ObjectMapper json, Clock reloj) {
        this.plantillas = plantillas;
        this.gate = gate;
        this.meta = meta;
        this.propiedades = propiedades;
        this.auditoria = auditoria;
        this.json = json;
        this.reloj = reloj;
    }

    /** Lo que se pide desde la consola. {@code idioma} ausente: el de los envíos ({@code META_IDIOMA_PLANTILLAS}). */
    public record Nueva(String nombre, String categoria, String idioma, String cuerpo, List<String> ejemplos,
                        List<String> botones) {
    }

    /** Una plantilla tal como la enseña la consola. */
    public record Vista(String nombre, String idioma, String categoria, String estado, String motivoRechazo,
                        String cuerpo, int variables, List<String> botones, Instant actualizadoEn, String origen) {
    }

    // ------------------------------------------------------------------ consola

    /**
     * Con el Meta de mentira, leer también resuelve lo que estaba en revisión: la consola pregunta
     * cada 5 s por esta lista y así ve pasar la plantilla a {@code APROBADA} sin esperar al
     * seguimiento. Con el Meta real, leer nunca llama a Graph API.
     */
    @Transactional
    public List<Vista> listar() {
        PlantillasMeta proveedor = meta.getIfAvailable();
        if (proveedor != null && proveedor.lecturaLocal()
                && (plantillas.count() == 0 || plantillas.existsByEstado(EstadoRevision.EN_REVISION))) {
            return sincronizar();
        }
        return plantillas.findAllByOrderByActualizadoEnDesc().stream().map(this::vista).toList();
    }

    /**
     * Valida con las reglas de Meta, la manda a revisión y la guarda {@code EN_REVISION} (o como
     * diga Meta, que a veces aprueba una de utilidad en el acto).
     *
     * <p>Sin transacción alrededor de la llamada a Meta: una conexión a la base no se queda
     * esperando a Graph API.
     */
    public Vista crear(Nueva nueva, String actor) {
        String idioma = nueva.idioma() == null || nueva.idioma().isBlank()
                ? propiedades.idiomaPlantillas() : nueva.idioma().trim();
        String nombre = nueva.nombre() == null ? null : nueva.nombre().trim();
        String cuerpo = nueva.cuerpo() == null ? null : nueva.cuerpo().strip();
        List<String> ejemplos = nueva.ejemplos() == null ? List.of()
                : nueva.ejemplos().stream().map(e -> e == null ? null : e.strip()).toList();
        List<String> botones = nueva.botones() == null ? List.of()
                : nueva.botones().stream().map(b -> b == null ? null : b.strip()).toList();
        String categoriaMeta = ValidadorPlantilla.validar(nombre, nueva.categoria(), idioma, cuerpo, ejemplos, botones);

        if (plantillas.findByNombreAndIdioma(nombre, idioma).isPresent()) {
            throw new OperacionNoPermitidaException("Ya existe la plantilla " + nombre + " (" + idioma
                    + "). Meta no deja repetir un nombre: elige otro.");
        }

        PlantillasMeta.Creada creada = proveedor().crear(new PlantillasMeta.Solicitud(nombre, idioma, categoriaMeta, cuerpo,
                ejemplos, botones));
        EstadoRevision estado = EstadoRevision.deMeta(creada.estado());
        Instant ahora = reloj.instant();
        PlantillaWhatsApp guardada = plantillas.save(new PlantillaWhatsApp(Uuid7.nuevo(reloj), nombre, idioma,
                categoriaConsola(categoriaMeta), estado, cuerpo, aJson(ejemplos), aJson(botones), null,
                PlantillaWhatsApp.Origen.CRM, creada.metaId(), actorDe(actor), ahora));
        reflejarEnGate(guardada);
        auditoria.registrar(actorDe(actor), Acciones.PLANTILLA_CREADA, ENTIDAD, guardada.getId(), estado.name(),
                "{\"nombre\":\"" + nombre + "\",\"idioma\":\"" + idioma + "\"}");
        log.info("plantillas.creada nombre={} idioma={} estado={} metaId={}", nombre, idioma, estado, creada.metaId());
        return vista(guardada);
    }

    /**
     * Trae todas las plantillas de la cuenta y deja la tabla igual que Meta. Las que no se crearon
     * aquí entran con origen {@code META}.
     */
    @Transactional
    public List<Vista> sincronizar() {
        List<PlantillasMeta.Remota> remotas = proveedor().listar();
        Instant ahora = reloj.instant();
        int cambiadas = 0;
        for (PlantillasMeta.Remota r : remotas) {
            if (r == null || r.nombre() == null || r.idioma() == null) {
                continue;
            }
            EstadoRevision estado = EstadoRevision.deMeta(r.estado());
            String botones = r.botones() == null ? null : aJson(r.botones());
            Optional<PlantillaWhatsApp> existente = plantillas.findByNombreAndIdioma(r.nombre(), r.idioma());
            PlantillaWhatsApp p;
            if (existente.isPresent()) {
                p = existente.get();
                p.copiarDeMeta(categoriaConsola(r.categoria()), r.cuerpo(), botones, r.cabecera(), r.metaId());
                if (p.cambiarEstado(estado, r.motivo(), ahora)) {
                    cambiadas++;
                    auditarCambio(p);
                }
            } else {
                p = plantillas.save(new PlantillaWhatsApp(Uuid7.nuevo(reloj), r.nombre(), r.idioma(),
                        categoriaConsola(r.categoria()), estado, r.cuerpo(), "[]", botones, r.cabecera(),
                        PlantillaWhatsApp.Origen.META, r.metaId(), ACTOR_META, ahora));
                p.cambiarEstado(estado, r.motivo(), ahora);
                cambiadas++;
            }
            reflejarEnGate(p);
        }
        log.info("plantillas.sincronizadas vistas={} cambiadas={}", remotas.size(), cambiadas);
        return plantillas.findAllByOrderByActualizadoEnDesc().stream().map(this::vista).toList();
    }

    /** ¿Queda alguna esperando a Meta? Mientras sí, el seguimiento pregunta cada poco. */
    @Transactional(readOnly = true)
    public boolean hayEnRevision() {
        return plantillas.existsByEstado(EstadoRevision.EN_REVISION);
    }

    // ------------------------------------------------------------------ webhook

    /**
     * {@code message_template_status_update}: Meta avisa de que aprobó, rechazó, pausó o desactivó una
     * plantilla. Se busca por su id de Meta y, si no, por nombre e idioma. Una que no conocemos se deja
     * para la próxima sincronización, que la traerá con su cuerpo.
     */
    @Transactional
    public void aplicarEstado(String metaId, String nombre, String idioma, String evento, String motivo) {
        Optional<PlantillaWhatsApp> encontrada = Optional.empty();
        if (metaId != null && !metaId.isBlank()) {
            encontrada = plantillas.findFirstByMetaId(metaId);
        }
        if (encontrada.isEmpty() && nombre != null && idioma != null) {
            encontrada = plantillas.findByNombreAndIdioma(nombre, idioma);
        }
        if (encontrada.isEmpty()) {
            log.info("plantillas.webhook.desconocida nombre={} idioma={} evento={}", nombre, idioma, evento);
            return;
        }
        PlantillaWhatsApp p = encontrada.get();
        EstadoRevision estado = EstadoRevision.deMeta(evento);
        if (p.cambiarEstado(estado, motivo, reloj.instant())) {
            auditarCambio(p);
        }
        reflejarEnGate(p);
        log.info("plantillas.webhook.estado nombre={} idioma={} estado={} motivo={}", p.getNombre(), p.getIdioma(),
                estado, p.getMotivoRechazo());
    }

    // ------------------------------------------------------------------ CatalogoPlantillas

    @Override
    @Transactional(readOnly = true)
    public Optional<Plantilla> buscar(String nombre) {
        if (nombre == null || nombre.isBlank()) {
            return Optional.empty();
        }
        return plantillas.findByNombreAndIdioma(nombre.trim(), propiedades.idiomaPlantillas())
                .map(p -> new Plantilla(p.getNombre(), p.getIdioma(), p.getEstado().name(),
                        ValidadorPlantilla.contarVariables(p.getCuerpo()), p.getCabecera()));
    }

    // ------------------------------------------------------------------ interno

    /**
     * Copia el estado a la tabla del gate. Solo en el idioma de los envíos: la clave de esa tabla es
     * el nombre, y una traducción no puede pisar a la que de verdad se manda.
     */
    private void reflejarEnGate(PlantillaWhatsApp p) {
        if (!p.getIdioma().equals(propiedades.idiomaPlantillas())) {
            return;
        }
        int variables = ValidadorPlantilla.contarVariables(p.getCuerpo());
        Integer comoEntero = variables == 0 ? null : variables;
        String categoria = categoriaMeta(p.getCategoria());
        Optional<PlantillaEntity> fila = gate.findByNombreAndIdioma(p.getNombre(), p.getIdioma());
        if (fila.isPresent()) {
            fila.get().actualizar(p.getEstado().paraElGate(), categoria, comoEntero);
            gate.save(fila.get());
        } else {
            gate.save(new PlantillaEntity(p.getNombre(), p.getIdioma(), categoria, p.getEstado().paraElGate(),
                    comoEntero));
        }
    }

    private void auditarCambio(PlantillaWhatsApp p) {
        auditoria.registrar(ACTOR_META, Acciones.PLANTILLA_ESTADO_CAMBIADO, ENTIDAD, p.getId(), p.getEstado().name(),
                "{\"nombre\":\"" + p.getNombre() + "\",\"idioma\":\"" + p.getIdioma() + "\"}");
    }

    private Vista vista(PlantillaWhatsApp p) {
        return new Vista(p.getNombre(), p.getIdioma(), p.getCategoria(), p.getEstado().name(), p.getMotivoRechazo(),
                p.getCuerpo(), ValidadorPlantilla.contarVariables(p.getCuerpo()), deJson(p.getBotones()),
                p.getActualizadoEn(), p.getOrigen().name());
    }

    /** UTILITY → UTILIDAD; lo demás (MARKETING, AUTHENTICATION…) tal cual, salvo autenticación. */
    static String categoriaConsola(String categoriaMeta) {
        if (categoriaMeta == null) {
            return "UTILIDAD";
        }
        return switch (categoriaMeta.toUpperCase()) {
            case "UTILITY", "UTILIDAD" -> "UTILIDAD";
            case "AUTHENTICATION", "AUTENTICACION" -> "AUTENTICACION";
            default -> categoriaMeta.toUpperCase();
        };
    }

    private static String categoriaMeta(String categoriaConsola) {
        return switch (categoriaConsola) {
            case "UTILIDAD" -> "UTILITY";
            case "AUTENTICACION" -> "AUTHENTICATION";
            default -> categoriaConsola;
        };
    }

    private String aJson(List<String> lista) {
        try {
            return json.writeValueAsString(lista == null ? List.of() : lista);
        } catch (JacksonException e) {
            throw new IllegalStateException("No se pudo serializar una lista de textos", e);
        }
    }

    private List<String> deJson(String texto) {
        if (texto == null || texto.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(texto, LISTA);
        } catch (JacksonException e) {
            log.warn("plantillas.json_ilegible valor={}", texto);
            return List.of();
        }
    }

    /** Sin canal configurado ({@code renaser.canal.proveedor} ni fake ni meta) no hay a quién preguntar. */
    private PlantillasMeta proveedor() {
        PlantillasMeta p = meta.getIfAvailable();
        if (p == null) {
            throw new PlantillasMeta.MetaNoDisponibleException("No hay canal de WhatsApp configurado "
                    + "(RENASER_CANAL_PROVEEDOR): no se pueden crear ni leer plantillas", null);
        }
        return p;
    }

    private static String actorDe(String actor) {
        return actor == null || actor.isBlank() ? "consola" : actor.trim();
    }
}
