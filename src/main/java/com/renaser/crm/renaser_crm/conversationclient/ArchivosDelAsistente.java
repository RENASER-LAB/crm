package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.ArchivosPermitidos;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * La foto y las notas de voz del asistente de un número (spec 038, C3). Los archivos viven en el almacén del CRM; el bot
 * solo guarda la referencia ({@code clave, nombre, mime, bytes}) en el número y no los envía todavía.
 *
 * <p>Cada cambio lee el número vigente del bot, arma la lista nueva y la manda con {@code If-Match}. Si otra persona cambió
 * el número en medio ({@code revision_desactualizada}), se vuelve a leer y se reintenta una sola vez. El archivo se guarda
 * primero: si el almacén falla no se toca el bot, y si el bot rechaza el cambio el archivo queda huérfano pero inofensivo
 * (como en las bienvenidas y el logo).
 */
@Component
public class ArchivosDelAsistente {

    public static final long FOTO_MAXIMO = 5 * ArchivosPermitidos.MB;
    public static final long NOTA_MAXIMO = 16 * ArchivosPermitidos.MB;
    public static final int NOTAS_MAXIMO = 5;
    public static final int ETIQUETA_MAXIMA = 60;
    public static final Set<String> AUDIOS = Set.of("audio/ogg", "audio/mpeg", "audio/mp4", "audio/aac", "audio/amr");

    /** Lo que sale al escuchar o ver un archivo. */
    public record Archivo(byte[] contenido, String mime, String nombre) {
    }

    private final NumerosConversacion numeros;
    private final AlmacenDeArchivos almacen;
    private final ObjectMapper json;

    public ArchivosDelAsistente(NumerosConversacion numeros, AlmacenDeArchivos almacen, ObjectMapper json) {
        this.numeros = numeros;
        this.almacen = almacen;
        this.json = json;
    }

    // ------------------------------------------------------------------ foto

    public Respuesta subirFoto(UUID cuenta, String nombre, String contentType, byte[] contenido) {
        String mime = ArchivosPermitidos.exigir(contentType, contenido, ArchivosPermitidos.IMAGENES, FOTO_MAXIMO,
                "la foto del asistente");
        leerVigente(cuenta); // 404 antes de guardar nada si el número no existe
        ObjectNode ref = guardar(cuenta, "foto", nombre, mime, contenido);
        return cambiar(cuenta, n -> {
            ObjectNode c = json.createObjectNode();
            c.set("asistente_foto", ref);
            return c;
        });
    }

    public Respuesta quitarFoto(UUID cuenta) {
        return cambiar(cuenta, n -> {
            ObjectNode c = json.createObjectNode();
            c.putNull("asistente_foto");
            return c;
        });
    }

    public Archivo foto(UUID cuenta) {
        JsonNode f = leerVigente(cuenta).path("asistente_foto");
        if (!f.isObject()) throw new RecursoNoEncontradoException("El asistente no tiene foto.");
        return archivo(f);
    }

    // ------------------------------------------------------------------ notas de voz

    public Respuesta subirNota(UUID cuenta, String etiqueta, String nombre, String contentType, byte[] contenido) {
        String mime = ArchivosPermitidos.exigir(contentType, contenido, AUDIOS, NOTA_MAXIMO, "la nota de voz");
        String rotulo = etiqueta == null ? "" : etiqueta.strip();
        if (rotulo.codePointCount(0, rotulo.length()) > ETIQUETA_MAXIMA) {
            throw new RechazoConCodigoException(400, "archivo_invalido", "La etiqueta puede tener hasta " + ETIQUETA_MAXIMA + " caracteres.");
        }
        exigirLugar(leerVigente(cuenta));
        ObjectNode ref = guardar(cuenta, "notas", nombre, mime, contenido);
        ref.put("id", UUID.randomUUID().toString());
        if (rotulo.isEmpty()) ref.putNull("etiqueta"); else ref.put("etiqueta", rotulo);
        return cambiar(cuenta, n -> {
            exigirLugar(n); // otra persona pudo llenar la lista mientras tanto
            ArrayNode notas = json.createArrayNode();
            n.path("asistente_notas_voz").forEach(notas::add);
            notas.add(ref);
            ObjectNode c = json.createObjectNode();
            c.set("asistente_notas_voz", notas);
            return c;
        });
    }

    public Respuesta quitarNota(UUID cuenta, String notaId) {
        exigirNota(leerVigente(cuenta), notaId);
        return cambiar(cuenta, n -> {
            ArrayNode notas = json.createArrayNode();
            n.path("asistente_notas_voz").forEach(x -> {
                if (!notaId.equals(x.path("id").asString(""))) notas.add(x);
            });
            ObjectNode c = json.createObjectNode();
            c.set("asistente_notas_voz", notas);
            return c;
        });
    }

    public Archivo nota(UUID cuenta, String notaId) {
        return archivo(exigirNota(leerVigente(cuenta), notaId));
    }

    // ------------------------------------------------------------------ apoyo

    private void exigirLugar(JsonNode numero) {
        if (numero.path("asistente_notas_voz").size() >= NOTAS_MAXIMO) {
            throw new RechazoConCodigoException(409, "demasiadas_notas",
                    "Cada número admite hasta " + NOTAS_MAXIMO + " notas de voz. Quita una para subir otra.");
        }
    }

    private JsonNode exigirNota(JsonNode numero, String notaId) {
        for (JsonNode x : numero.path("asistente_notas_voz")) {
            if (notaId != null && notaId.equals(x.path("id").asString(""))) return x;
        }
        throw new RecursoNoEncontradoException("Esa nota de voz no existe.");
    }

    private ObjectNode guardar(UUID cuenta, String carpeta, String nombre, String mime, byte[] contenido) {
        String limpio = nombre == null || nombre.isBlank() ? "archivo" : nombre.strip().replaceAll("[^A-Za-z0-9._-]", "_");
        String clave = "asistentes/" + cuenta + "/" + carpeta + "/" + UUID.randomUUID() + "-" + limpio.toLowerCase(Locale.ROOT);
        almacen.guardar(clave, contenido, mime);
        ObjectNode ref = json.createObjectNode();
        ref.put("clave", clave).put("nombre", limpio).put("mime", mime).put("bytes", contenido.length);
        return ref;
    }

    private Archivo archivo(JsonNode ref) {
        return new Archivo(almacen.leer(ref.path("clave").asString("")), ref.path("mime").asString("application/octet-stream"),
                ref.path("nombre").asString("archivo"));
    }

    /** Un cambio sobre el número vigente, con un reintento si la revisión quedó vieja. */
    private Respuesta cambiar(UUID cuenta, java.util.function.Function<JsonNode, ObjectNode> armar) {
        Respuesta ultima = null;
        for (int intento = 0; intento < 2; intento++) {
            JsonNode n = leerVigente(cuenta);
            ultima = numeros.cambiar(cuenta, n.path("revision").asLong(0), armar.apply(n));
            if (ultima.ok() || !"revision_desactualizada".equals(ultima.codigo())) return ultima;
        }
        return ultima;
    }

    private JsonNode leerVigente(UUID cuenta) {
        Respuesta r = numeros.listar();
        if (!r.ok()) {
            throw new RechazoConCodigoException(r.status() == 403 ? 502 : r.status(),
                    r.codigo() != null ? r.codigo() : "numeros_error", "El bot no entregó los números.");
        }
        for (JsonNode n : r.cuerpo().path("items")) {
            if (cuenta.toString().equals(n.path("id").asString(""))) return n;
        }
        throw new RecursoNoEncontradoException("Ese número no existe.");
    }
}
