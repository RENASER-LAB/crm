package com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta;

import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaEntity;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.PlantillaRepository;

/**
 * Copia el estado de aprobación de las plantillas desde Graph API a la tabla {@code plantilla}.
 *
 * <p><b>Por qué existe.</b> El paso 5 de {@code PolicyGate} rechaza toda plantilla que no esté
 * {@code APROBADA}, y {@code PersistentChannelPolicy} lee ese estado de la tabla. Sin nadie que
 * la llene, la tabla está vacía, todas las plantillas son {@code DESCONOCIDA} y <b>no sale ni un
 * mensaje</b> el día que se conecta el canal real.
 *
 * <p><b>Por qué contra Graph API y no a mano.</b> Quien decide si una plantilla está aprobada es
 * Meta, no nosotros, y puede pausarla o revocarla <i>después</i> de haberla aprobado —por calidad,
 * por reportes de gente que la marca como spam—. Un {@code INSERT} en una migración congelaría
 * una verdad que caduca. Escribirlo a mano invita a poner {@code APROBADA} sin haberlo mirado.
 *
 * <p><b>Qué pasa si Graph API no responde.</b> Nada se escribe y el estado anterior se conserva.
 * Si nunca hubo sincronización, la tabla sigue vacía y el gate suprime: se prefiere no enviar a
 * enviar con una plantilla que quizá Meta ya rechazó.
 */
public class SincronizadorPlantillas {

    private static final Logger log = LoggerFactory.getLogger(SincronizadorPlantillas.class);

    /** {@code {{1}}}, {@code {{2}}}… en el cuerpo. El mayor es el número de variables. */
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*(\\d+)\\s*}}");

    private static final String CAMPOS = "name,language,status,category,rejected_reason,components";

    private final RestClient restClient;
    private final MetaProperties propiedades;
    private final PlantillaRepository plantillas;

    public SincronizadorPlantillas(RestClient restClient, MetaProperties propiedades,
                                   PlantillaRepository plantillas) {
        this.restClient = restClient;
        this.propiedades = propiedades;
        this.plantillas = plantillas;
    }

    /**
     * Trae todas las plantillas de la WABA y deja la tabla igual que Meta.
     *
     * @return el resumen, para el log y para que las pruebas puedan afirmar sobre él
     */
    @Transactional
    public Resumen sincronizar() {
        if (propiedades.businessAccountId() == null || propiedades.businessAccountId().isBlank()) {
            log.warn("plantillas.sync.sin_waba no hay WHATSAPP_BUSINESS_ACCOUNT_ID: no se sincroniza");
            return Resumen.vacio();
        }
        try {
            return recorrer();
        } catch (RuntimeException e) {
            // Se conserva lo que ya hubiera. Nunca se degrada a APROBADA por no poder preguntar.
            log.error("plantillas.sync.error tipo={} detalle={}", e.getClass().getSimpleName(),
                    e.getMessage());
            return Resumen.vacio();
        }
    }

    private Resumen recorrer() {
        String url = propiedades.urlPlantillas() + "?fields=" + CAMPOS + "&limit=100";
        int vistas = 0;
        int cambiadas = 0;
        int aprobadas = 0;

        // Meta pagina; se sigue `paging.next` hasta que no venga. El tope de páginas evita que
        // una respuesta rara nos deje dando vueltas para siempre.
        for (int pagina = 0; url != null && pagina < 20; pagina++) {
            // URI.create y no uri(String): la URL de `paging.next` que devuelve Meta ya viene
            // codificada y con cursores largos; tratarla como plantilla de URI la rompe.
            MetaPlantillasRespuesta respuesta = restClient.get().uri(URI.create(url))
                    .retrieve()
                    .body(MetaPlantillasRespuesta.class);
            if (respuesta == null || respuesta.data() == null) {
                break;
            }
            for (MetaPlantillasRespuesta.Plantilla p : respuesta.data()) {
                if (p == null || p.name() == null) {
                    continue;
                }
                vistas++;
                EstadoPlantilla estado = traducir(p.status());
                if (estado == EstadoPlantilla.APROBADA) {
                    aprobadas++;
                }
                if (guardar(p, estado)) {
                    cambiadas++;
                }
            }
            url = respuesta.paging() == null ? null : respuesta.paging().next();
        }

        log.info("plantillas.sync.ok vistas={} aprobadas={} cambiadas={}", vistas, aprobadas, cambiadas);
        return new Resumen(vistas, aprobadas, cambiadas);
    }

    /**
     * El motivo del rechazo <b>se registra y no se guarda</b>: la tabla de {@code V1} no tiene
     * columna para él y añadirla obligaría a una migración nueva, que es espacio compartido con
     * el resto del equipo. El log basta para saber qué corregir y Meta lo muestra igualmente en
     * su consola.
     */
    private boolean guardar(MetaPlantillasRespuesta.Plantilla p, EstadoPlantilla estado) {
        String motivo = estado == EstadoPlantilla.APROBADA ? null : p.rejectedReason();
        Integer variables = contarVariables(p.components());

        Optional<PlantillaEntity> existente = plantillas.findByNombreAndIdioma(p.name(), p.language());
        if (existente.isPresent()) {
            boolean cambio = existente.get().actualizar(estado, p.category(), variables);
            if (cambio) {
                log.info("plantillas.sync.cambio nombre={} idioma={} estado={} motivo={}",
                        p.name(), p.language(), estado, motivo);
            }
            return cambio;
        }
        plantillas.save(new PlantillaEntity(p.name(), p.language(), p.category(), estado, variables));
        log.info("plantillas.sync.alta nombre={} idioma={} estado={} motivo={}",
                p.name(), p.language(), estado, motivo);
        return true;
    }

    /**
     * Traduce el estado de Meta al del contrato.
     *
     * <p>Sólo {@code APPROVED} llega a {@code APROBADA}. Un estado que no reconocemos se queda en
     * {@code DESCONOCIDA}, que es la respuesta honesta y además la conservadora: el gate la
     * rechaza igual.
     */
    static EstadoPlantilla traducir(String estadoMeta) {
        if (estadoMeta == null) {
            return EstadoPlantilla.DESCONOCIDA;
        }
        return switch (estadoMeta.toUpperCase()) {
            case "APPROVED" -> EstadoPlantilla.APROBADA;
            case "PENDING", "IN_APPEAL", "PENDING_DELETION" -> EstadoPlantilla.PENDIENTE;
            case "REJECTED", "DISABLED", "PAUSED", "DELETED", "LIMIT_EXCEEDED" -> EstadoPlantilla.RECHAZADA;
            default -> EstadoPlantilla.DESCONOCIDA;
        };
    }

    /** El mayor {@code {{n}}} del BODY. {@code null} si no hay cuerpo con variables. */
    static Integer contarVariables(List<MetaPlantillasRespuesta.Componente> componentes) {
        if (componentes == null) {
            return null;
        }
        int maximo = 0;
        for (MetaPlantillasRespuesta.Componente c : componentes) {
            if (c == null || c.text() == null || !"BODY".equalsIgnoreCase(c.type())) {
                continue;
            }
            Matcher m = VARIABLE.matcher(c.text());
            while (m.find()) {
                maximo = Math.max(maximo, Integer.parseInt(m.group(1)));
            }
        }
        return maximo == 0 ? null : maximo;
    }

    public record Resumen(int vistas, int aprobadas, int cambiadas) {

        static Resumen vacio() {
            return new Resumen(0, 0, 0);
        }
    }
}
