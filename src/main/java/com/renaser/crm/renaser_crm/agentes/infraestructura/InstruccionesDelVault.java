package com.renaser.crm.renaser_crm.agentes.infraestructura;

import com.renaser.crm.renaser_crm.agentes.aplicacion.FuenteDeInstrucciones;
import com.renaser.crm.renaser_crm.agentes.dominio.Huella;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lee {@code vault/agentes/analista-proyecto.md}. Si el archivo no existe o no se puede leer, usa un texto genérico corto:
 * el reporte sale igual. La versión es la huella corta del texto, así un cambio de instrucciones cambia la huella del
 * contexto y obliga a redactar de nuevo.
 */
@Component
class InstruccionesDelVault implements FuenteDeInstrucciones {

    private static final Logger log = LoggerFactory.getLogger(InstruccionesDelVault.class);
    static final String RUTA = "agentes/analista-proyecto.md";

    static final String GENERICAS = """
            Eres el Analista de Proyecto de Renaser. Redacta un reporte semanal corto en español de Perú, en markdown, de \
            máximo 1200 caracteres, con tres partes: lo que pasó, lo que preocupa y una acción sugerida. \
            Nombra el evento y la semana. Usa solo las cifras que recibes y no inventes ningún número. \
            No incluyas teléfonos ni correos. Si el evento es gratuito, no hables de ingresos; si es de pago, \
            incluye los ingresos y los pagos pendientes.""";

    private static final java.util.regex.Pattern SLUG_SEGURO = java.util.regex.Pattern.compile("[a-z0-9][a-z0-9-]{0,59}");
    private static final java.util.regex.Pattern ESTADO_BORRADOR = java.util.regex.Pattern.compile(
            "(?im)^\\s*estado\\s*:\\s*borrador\\s*$");

    private final Path vault;

    InstruccionesDelVault(@Value("${renaser.vault.path:./vault}") String vault) {
        this.vault = Path.of(vault);
    }

    @Override
    public Instrucciones actuales() {
        Path archivo = vault.resolve(RUTA);
        String texto = GENERICAS;
        if (Files.isRegularFile(archivo)) {
            try {
                String leido = Files.readString(archivo, StandardCharsets.UTF_8).strip();
                if (!leido.isEmpty()) {
                    texto = leido;
                }
            } catch (IOException e) {
                log.warn("agentes.instrucciones.ilegibles archivo={} tipo={}: se usan las genéricas", RUTA,
                        e.getClass().getSimpleName());
            }
        }
        return new Instrucciones(texto, Huella.sha256(texto).substring(0, 16));
    }

    /**
     * Las genéricas más {@code vault/marcas/<slug>.md} (spec 032, FR-011). El archivo de la marca se ignora si no existe, está
     * vacío, si su encabezado dice {@code estado: borrador} (Ricardo todavía no lo aprobó, D-05) o si el slug no es un nombre
     * de archivo seguro.
     */
    @Override
    public Instrucciones deMarca(String slug) {
        Instrucciones base = actuales();
        String propias = leerDeMarca(slug);
        if (propias == null) {
            return base;
        }
        String texto = base.texto() + "\n\n## Instrucciones de esta marca\n\n" + propias;
        return new Instrucciones(texto, Huella.sha256(texto).substring(0, 16));
    }

    private String leerDeMarca(String slug) {
        if (slug == null || !SLUG_SEGURO.matcher(slug).matches()) {
            return null;
        }
        Path archivo = vault.resolve("marcas").resolve(slug + ".md");
        if (!Files.isRegularFile(archivo)) {
            return null;
        }
        try {
            String leido = Files.readString(archivo, StandardCharsets.UTF_8).strip();
            return sinEncabezado(leido);
        } catch (IOException e) {
            log.warn("agentes.instrucciones.marca.ilegibles marca={} tipo={}: se usan las genéricas", slug,
                    e.getClass().getSimpleName());
            return null;
        }
    }

    /** El contenido sin el encabezado {@code ---…---}; {@code null} si está vacío o el encabezado dice {@code estado: borrador}. */
    static String sinEncabezado(String texto) {
        String cuerpo = texto;
        if (texto.startsWith("---")) {
            int fin = texto.indexOf("\n---", 3);
            if (fin > 0) {
                String encabezado = texto.substring(3, fin);
                if (ESTADO_BORRADOR.matcher(encabezado).find()) {
                    return null;
                }
                cuerpo = texto.substring(fin + 4).strip();
            }
        }
        return cuerpo.isEmpty() ? null : cuerpo;
    }
}
