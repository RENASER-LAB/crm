package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.Atribucion;
import com.renaser.crm.renaser_crm.campanas.dominio.AtribucionRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigoPublico;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.AtribucionSink;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * De qué campaña y variante vino un registro (FR-017, US4 esc. 1–4). Sustituye al
 * {@link AtribucionSink#NINGUNA} de {@code PuertosCampanasConfig} en cuanto existe como bean.
 *
 * <p>Corre dentro de la transacción del registro: el asistente y su atribución entran juntos. Lo
 * que no se reconoce (código mal escrito, de otra campaña borrada, de otro evento) se ignora con un
 * WARN: <b>un registro nunca se pierde por un problema de atribución</b>.
 *
 * <ul>
 *   <li>El código se busca primero entre las variantes y después entre las campañas (el enlace
 *       general de la campaña no lleva variante).</li>
 *   <li>Una fila por (asistente, campaña, variante): registrarse dos veces desde la misma landing
 *       no suma nada. La primera atribución del asistente es la que manda ({@code primera}); las
 *       demás son toques.</li>
 *   <li>Una variante o campaña archivada sigue atribuyendo, marcada {@code desde_archivada}: su
 *       HTML puede seguir publicado en un anuncio que nadie apagó.</li>
 * </ul>
 */
@Component
public class AtribucionCampanas implements AtribucionSink {

    private static final Logger log = LoggerFactory.getLogger(AtribucionCampanas.class);
    private static final String ACTOR = "intake";

    private final AtribucionRepository atribuciones;
    private final VarianteRepository variantes;
    private final CampanaRepository campanas;
    private final MapeoJson json;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public AtribucionCampanas(AtribucionRepository atribuciones, VarianteRepository variantes,
                              CampanaRepository campanas, MapeoJson json, AuditoriaService auditoria, Clock reloj) {
        this.atribuciones = atribuciones;
        this.variantes = variantes;
        this.campanas = campanas;
        this.json = json;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Override
    @Transactional
    public void atribuir(UUID asistenteId, UUID eventoId, String codigo, Integer version, Canal canal,
                         Map<String, String> utm) {
        if (codigo == null || codigo.isBlank()) {
            return;
        }
        String limpio = codigo.strip().toLowerCase(Locale.ROOT);
        if (!CodigoPublico.valido(limpio)) {
            log.warn("Atribución ignorada: «{}» no tiene forma de código de campaña", codigo);
            return;
        }
        Optional<Variante> variante = variantes.findByCodigo(limpio);
        Optional<Campana> campana = variante.isPresent()
                ? campanas.findById(variante.get().getCampanaId())
                : campanas.findByCodigo(limpio);
        if (campana.isEmpty()) {
            log.warn("Atribución ignorada: el código {} no es de ninguna campaña ni variante", limpio);
            return;
        }
        Campana c = campana.get();
        if (!c.getEventoId().equals(eventoId)) {
            log.warn("Atribución ignorada: el código {} es de otro evento ({}, no {})", limpio, c.getEventoId(), eventoId);
            return;
        }
        UUID varianteId = variante.map(Variante::getId).orElse(null);
        // El UNIQUE de V17 no ve dos NULL como iguales: el caso sin variante se comprueba aquí.
        boolean yaEstaba = varianteId == null
                ? atribuciones.existsByAsistenteIdAndCampanaIdAndVarianteIdIsNull(asistenteId, c.getId())
                : atribuciones.existsByAsistenteIdAndCampanaIdAndVarianteId(asistenteId, c.getId(), varianteId);
        if (yaEstaba) {
            return;
        }
        boolean primera = !atribuciones.existsByAsistenteId(asistenteId);
        boolean desdeArchivada = c.archivada() || variante.map(Variante::archivada).orElse(false);
        Atribucion a = atribuciones.save(new Atribucion(Uuid7.nuevo(reloj), asistenteId, c.getId(), varianteId,
                varianteId == null ? null : version, Atribucion.Canal.valueOf(canal.name()), primera, desdeArchivada,
                json.escribir(utmLimpias(utm)), reloj.instant()));
        auditoria.registrar(ACTOR, Acciones.CAMPANA_ATRIBUIDA, "ASISTENTE", asistenteId,
                desdeArchivada ? "DESDE_ARCHIVADA" : null,
                "{\"atribucion\":\"" + a.getId() + "\",\"campana\":\"" + c.getId() + "\",\"variante\":"
                        + GestionCampanas.comillas(varianteId) + ",\"primera\":" + primera + "}");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CampanaAtribuida> ultimaDe(UUID asistenteId) {
        return atribuciones.findFirstByAsistenteIdOrderByCreadoEnDesc(asistenteId).map(a -> {
            String campana = campanas.findById(a.getCampanaId()).map(Campana::getNombre).orElse(null);
            String variante = a.getVarianteId() == null ? null
                    : variantes.findById(a.getVarianteId()).map(Variante::getNombre).orElse(null);
            return new CampanaAtribuida(a.getCampanaId(), campana, a.getVarianteId(), variante, a.getVersionNumero(),
                    a.getCanal().name());
        });
    }

    /** Ordenadas y sin vacíos: la misma UTM se guarda igual siempre. */
    private static Map<String, String> utmLimpias(Map<String, String> utm) {
        Map<String, String> salida = new TreeMap<>();
        if (utm != null) {
            utm.forEach((k, v) -> {
                if (k != null && v != null && !v.isBlank()) {
                    salida.put(k, v.length() > 200 ? v.substring(0, 200) : v);
                }
            });
        }
        return salida;
    }
}
