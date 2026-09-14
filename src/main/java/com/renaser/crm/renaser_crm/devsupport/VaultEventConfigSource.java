package com.renaser.crm.renaser_crm.devsupport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.Yaml;

import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;

/**
 * STAND-IN DE P2 — lee {@code vault/eventos/&lt;slug&gt;.md} tal como lo define
 * {@code contracts/vault-schema.md}.
 *
 * <p>Existe para que la agenda pueda demostrarse con offsets reales (y con los de minutos de
 * {@code demo.md}) antes de que P2 escriba el suyo. En cuanto P2 registre un
 * {@code EventConfigSource}, este desaparece.
 *
 * <p><b>Hueco de contrato detectado:</b> el frontmatter del vault <i>no declara ids de día</i>,
 * pero los eventos de dominio viajan con {@code diaEventoId}. Aquí se derivan de forma
 * determinista con {@code UUIDv3(slug + fecha)}, de modo que el mismo día siempre produce el
 * mismo id entre reinicios. La implementación real de P2 tendrá que mapear estos días contra
 * su tabla {@code dia_evento}; el vault debería llevar el id, o P2 fijar esta misma derivación.
 */
public class VaultEventConfigSource implements EventConfigSource {

    private static final Logger log = LoggerFactory.getLogger(VaultEventConfigSource.class);

    private final Path raizVault;
    private final Map<UUID, String> slugPorDia = new ConcurrentHashMap<>();

    public VaultEventConfigSource(Path raizVault) {
        this.raizVault = raizVault;
    }

    @Override
    public Optional<EventConfig> load(String slug) {
        if (slug == null || slug.isBlank()) {
            return Optional.empty();
        }
        Path archivo = raizVault.resolve("eventos").resolve(slug + ".md");
        if (!Files.isRegularFile(archivo)) {
            log.warn("vault.evento_no_encontrado slug={} ruta={}", slug, archivo);
            return Optional.empty();
        }
        try {
            EventConfig config = parsear(slug, Files.readString(archivo, StandardCharsets.UTF_8));
            config.dias().forEach(d -> slugPorDia.put(d.id(), slug));
            return Optional.of(config);
        } catch (IOException | RuntimeException e) {
            log.error("vault.evento_ilegible slug={} detalle={}", slug, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Resuelve el evento a partir de uno de sus días. Si el id no está en caché, recorre el
     * vault una vez: en desarrollo son cuatro archivos, no hace falta más maquinaria.
     */
    @Override
    public Optional<EventConfig> porDiaEvento(UUID diaEventoId) {
        String slug = slugPorDia.get(diaEventoId);
        if (slug != null) {
            return load(slug);
        }
        for (String candidato : slugsDisponibles()) {
            Optional<EventConfig> config = load(candidato);
            if (config.isPresent() && config.get().dia(diaEventoId) != null) {
                return config;
            }
        }
        return Optional.empty();
    }

    /** Derivación determinista del id de día. Misma fórmula en el harness de demo. */
    public static UUID idDeDia(String slug, LocalDate fecha) {
        return UUID.nameUUIDFromBytes(("dia:" + slug + ":" + fecha).getBytes(StandardCharsets.UTF_8));
    }

    public static UUID idDeEvento(String slug) {
        return UUID.nameUUIDFromBytes(("evento:" + slug).getBytes(StandardCharsets.UTF_8));
    }

    private List<String> slugsDisponibles() {
        Path carpeta = raizVault.resolve("eventos");
        if (!Files.isDirectory(carpeta)) {
            return List.of();
        }
        try (var archivos = Files.list(carpeta)) {
            return archivos
                    .filter(p -> p.getFileName().toString().endsWith(".md"))
                    .map(p -> p.getFileName().toString().replaceFirst("\\.md$", ""))
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private EventConfig parsear(String slug, String contenido) {
        Map<String, Object> fm = frontmatter(contenido);
        Map<String, Object> plantillas = (Map<String, Object>) fm.getOrDefault("plantillas", Map.of());

        List<EventConfig.DiaEvento> dias = new ArrayList<>();
        for (Object crudo : (List<Object>) fm.getOrDefault("dias", List.of())) {
            Map<String, Object> dia = (Map<String, Object>) crudo;
            LocalDate fecha = aFecha(dia.get("fecha"));
            dias.add(new EventConfig.DiaEvento(
                    idDeDia(slug, fecha),
                    fecha,
                    LocalTime.parse(String.valueOf(dia.get("inicio"))),
                    LocalTime.parse(String.valueOf(dia.get("fin")))));
        }

        return new EventConfig(
                slug,
                texto(fm.get("nombre"), slug),
                texto(fm.get("sede"), null),
                decimal(fm.get("lat")),
                decimal(fm.get("lng")),
                List.copyOf(dias),
                entero(fm.get("cierre_registro_min"), 0),
                enteros(fm.get("recordatorios_min")),
                entero(fm.get("qr_min"), 30),
                entero(fm.get("encuesta_post_min"), 60),
                entero(fm.get("tope_mensajes_dia"), 4),
                new EventConfig.Plantillas(
                        texto(plantillas.get("confirmacion"), "confirmacion_registro"),
                        texto(plantillas.get("recordatorio"), "recordatorio_evento"),
                        texto(plantillas.get("ubicacion"), "ubicacion_evento"),
                        texto(plantillas.get("qr"), "qr_acceso"),
                        texto(plantillas.get("encuesta"), "encuesta_post_evento")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> frontmatter(String contenido) {
        String normalizado = contenido.replace("\r\n", "\n").stripLeading();
        if (!normalizado.startsWith("---")) {
            throw new IllegalArgumentException("el archivo no empieza con frontmatter ---");
        }
        int fin = normalizado.indexOf("\n---", 3);
        if (fin < 0) {
            throw new IllegalArgumentException("frontmatter sin cierre ---");
        }
        Object cargado = new Yaml().load(normalizado.substring(3, fin));
        return cargado instanceof Map ? (Map<String, Object>) cargado : new HashMap<>();
    }

    private static LocalDate aFecha(Object valor) {
        if (valor instanceof java.util.Date fecha) {
            return fecha.toInstant().atZone(java.time.ZoneOffset.UTC).toLocalDate();
        }
        return LocalDate.parse(String.valueOf(valor));
    }

    private static String texto(Object valor, String pordefecto) {
        return valor == null ? pordefecto : String.valueOf(valor);
    }

    private static Double decimal(Object valor) {
        return valor instanceof Number numero ? numero.doubleValue() : null;
    }

    private static int entero(Object valor, int pordefecto) {
        return valor instanceof Number numero ? numero.intValue() : pordefecto;
    }

    @SuppressWarnings("unchecked")
    private static List<Integer> enteros(Object valor) {
        if (!(valor instanceof List<?> lista)) {
            return List.of();
        }
        return ((List<Object>) lista).stream()
                .filter(Number.class::isInstance)
                .map(o -> ((Number) o).intValue())
                .toList();
    }
}
