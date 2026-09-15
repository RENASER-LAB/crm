package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.RenaserProperties;
import com.renaser.crm.renaser_crm.shared.ports.DiaConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfig;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.PlantillasEvento;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

/**
 * Lee {@code vault/eventos/<slug>.md} y devuelve su frontmatter como {@link EventConfig}.
 *
 * <p>La nota es la fuente de verdad de los offsets: se cachea en memoria y la caché se invalida
 * sola por {@code lastModified}, así que editar el Markdown se refleja sin reiniciar (lo necesita
 * el script {@code demo-minutos} de P1 durante el ensayo).
 *
 * <p>Ruta configurable con {@code VAULT_PATH} (por defecto {@code ./vault}).
 */
@Component
public class VaultEventConfigSource implements EventConfigSource {

    private static final Logger log = LoggerFactory.getLogger(VaultEventConfigSource.class);
    private static final String SEPARADOR = "---";

    private final Path raizEventos;
    private final Map<String, Entrada> cache = new ConcurrentHashMap<>();

    public VaultEventConfigSource(RenaserProperties propiedades) {
        this.raizEventos = Path.of(propiedades.vault().path()).resolve("eventos");
    }

    @Override
    public EventConfig load(String slug) {
        Path nota = raizEventos.resolve(slug + ".md");
        if (!Files.isReadable(nota)) {
            throw new IllegalArgumentException("No existe la nota del evento: " + nota.toAbsolutePath());
        }
        long modificado = ultimaModificacion(nota);
        Entrada entrada = cache.get(slug);
        if (entrada != null && entrada.modificado() == modificado) {
            return entrada.config();
        }
        EventConfig config = parsear(slug, nota);
        cache.put(slug, new Entrada(config, modificado));
        log.debug("Config de evento '{}' releída desde {}", slug, nota);
        return config;
    }

    private long ultimaModificacion(Path nota) {
        try {
            return Files.getLastModifiedTime(nota).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private EventConfig parsear(String slug, Path nota) {
        String contenido;
        try {
            contenido = Files.readString(nota, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalArgumentException("No se pudo leer " + nota, e);
        }
        Map<String, Object> fm = frontmatter(contenido, nota);

        List<DiaConfig> dias = new ArrayList<>();
        Object crudoDias = fm.get("dias");
        if (crudoDias instanceof List<?> lista) {
            for (Object item : lista) {
                if (item instanceof Map<?, ?> dia) {
                    dias.add(new DiaConfig(aFecha(dia.get("fecha")), aHora(dia.get("inicio")),
                            aHora(dia.get("fin"))));
                }
            }
        }
        if (dias.isEmpty()) {
            throw new IllegalArgumentException("El evento " + slug + " no declara días en " + nota);
        }

        List<Integer> recordatorios = new ArrayList<>();
        if (fm.get("recordatorios_min") instanceof List<?> lista) {
            lista.forEach(v -> recordatorios.add(aEntero(v, 60)));
        }

        PlantillasEvento plantillas = PlantillasEvento.porDefecto();
        if (fm.get("plantillas") instanceof Map<?, ?> p) {
            plantillas = new PlantillasEvento(
                    texto(p.get("confirmacion"), plantillas.confirmacion()),
                    texto(p.get("recordatorio"), plantillas.recordatorio()),
                    texto(p.get("ubicacion"), plantillas.ubicacion()),
                    texto(p.get("qr"), plantillas.qr()),
                    texto(p.get("encuesta"), plantillas.encuesta()));
        }

        return new EventConfig(
                texto(fm.get("slug"), slug),
                texto(fm.get("nombre"), slug),
                texto(fm.get("sede"), null),
                aDecimal(fm.get("lat")),
                aDecimal(fm.get("lng")),
                dias,
                recordatorios,
                aEntero(fm.get("qr_min"), 30),
                aEntero(fm.get("encuesta_post_min"), 60),
                aEntero(fm.get("tope_mensajes_dia"), 4),
                aEntero(fm.get("cierre_registro_min"), 15),
                plantillas);
    }

    private Map<String, Object> frontmatter(String contenido, Path nota) {
        String normalizado = contenido.replace("\r\n", "\n").stripLeading();
        if (!normalizado.startsWith(SEPARADOR)) {
            throw new IllegalArgumentException("Falta el frontmatter en " + nota);
        }
        int fin = normalizado.indexOf("\n" + SEPARADOR, SEPARADOR.length());
        if (fin < 0) {
            throw new IllegalArgumentException("Frontmatter sin cerrar en " + nota);
        }
        String yaml = normalizado.substring(SEPARADOR.length(), fin);
        Object cargado = new Yaml().load(yaml);
        if (!(cargado instanceof Map<?, ?> mapa)) {
            throw new IllegalArgumentException("El frontmatter de " + nota + " no es un mapa YAML");
        }
        Map<String, Object> resultado = new java.util.LinkedHashMap<>();
        mapa.forEach((k, v) -> resultado.put(String.valueOf(k), v));
        return resultado;
    }

    private static LocalDate aFecha(Object valor) {
        return switch (valor) {
            case null -> throw new IllegalArgumentException("Día sin fecha en el vault");
            case LocalDate fecha -> fecha;
            case java.sql.Date fecha -> fecha.toLocalDate();
            case Date fecha -> fecha.toInstant().atZone(ZoneId.of("UTC")).toLocalDate();
            default -> LocalDate.parse(String.valueOf(valor).trim());
        };
    }

    /** Acepta {@code "10:00"} y también el entero sexagesimal de YAML 1.1 ({@code 10:00} → 600). */
    private static LocalTime aHora(Object valor) {
        return switch (valor) {
            case null -> throw new IllegalArgumentException("Día sin hora en el vault");
            case LocalTime hora -> hora;
            case Integer sexagesimal -> LocalTime.of(sexagesimal / 60, sexagesimal % 60);
            default -> LocalTime.parse(String.valueOf(valor).trim());
        };
    }

    private static Integer aEntero(Object valor, Integer porDefecto) {
        if (valor instanceof Number n) {
            return n.intValue();
        }
        if (valor == null) {
            return porDefecto;
        }
        try {
            return Integer.valueOf(String.valueOf(valor).trim());
        } catch (NumberFormatException e) {
            return porDefecto;
        }
    }

    private static Double aDecimal(Object valor) {
        if (valor instanceof Number n) {
            return n.doubleValue();
        }
        if (valor == null) {
            return null;
        }
        try {
            return Double.valueOf(String.valueOf(valor).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String texto(Object valor, String porDefecto) {
        return valor == null ? porDefecto : String.valueOf(valor);
    }

    private record Entrada(EventConfig config, long modificado) {
    }
}
