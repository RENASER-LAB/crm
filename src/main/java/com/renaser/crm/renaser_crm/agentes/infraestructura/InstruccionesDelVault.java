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
}
