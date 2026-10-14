package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.dominio.VersionRepository;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El recorrido en la landing: hasta dónde llega la gente en una landing del generador servida en {@code /l/}
 * (las etapas del embudo del kit, {@code landing-service/contratos/src/embudo.ts}). Es la parte de arriba del
 * embudo de la campaña ({@link EmbudoCampanas} empieza en «registros»).
 *
 * <p>Sin datos de la persona (principio I): la landing manda un id de visita al azar que vive lo que dura la
 * pestaña, el nombre de la etapa y las UTM. No se guarda IP ni nada que la una con su registro. Cada etapa
 * cuenta una vez por visita (la tabla lo garantiza) y una visita no manda más de {@link #MAX_ETAPAS}.
 */
@Service
public class RecorridoLanding {

    /** Lo mismo que acepta el kit (embudo.ts): hasta 7 etapas, con nombre en Meta de hasta 50 caracteres. */
    public static final int MAX_ETAPAS = 7;
    private static final Pattern EVENTO = Pattern.compile("Etapa_[A-Za-z0-9_]{1,44}");
    private static final Pattern DISPARADOR = Pattern.compile(
            "entro|formulario|registro|califico|clic:(registro|whatsapp|pago)|bajo:(25|50|75|100)|seccion:[a-z0-9_-]{1,40}|paso:[1-9][0-9]?");
    private static final Pattern UUID_TEXTO = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final int MAX_UTM = 120;

    /** Lo que manda la landing por cada etapa. */
    public record EtapaRecibida(Integer v, String visita, String evento, String nombre, Integer orden, String disparador,
                                Map<String, String> utm) {
    }

    public record EtapaContada(String evento, String nombre, int orden, String disparador, long personas) {
    }

    public record RecorridoVersion(int version, long visitas, List<EtapaContada> etapas) {
    }

    public record RecorridoVariante(UUID varianteId, String nombre, Integer versionAprobada, long visitas,
                                    List<EtapaContada> etapas, List<RecorridoVersion> porVersion) {
    }

    public record RecorridoCampana(long visitas, List<EtapaContada> etapas, List<RecorridoVariante> porVariante) {
    }

    /** La etapa no se acepta: 400 si viene mal, 404 si la landing no existe. */
    public static class EtapaRechazadaException extends RuntimeException {
        private final boolean noExiste;

        public EtapaRechazadaException(String mensaje, boolean noExiste) {
            super(mensaje);
            this.noExiste = noExiste;
        }

        public boolean noExiste() {
            return noExiste;
        }
    }

    private final CampanaRepository campanas;
    private final VarianteRepository variantes;
    private final VersionRepository versiones;
    private final JdbcClient jdbc;

    public RecorridoLanding(CampanaRepository campanas, VarianteRepository variantes, VersionRepository versiones,
                            JdbcClient jdbc) {
        this.campanas = campanas;
        this.variantes = variantes;
        this.versiones = versiones;
        this.jdbc = jdbc;
    }

    /**
     * Guarda una etapa de la landing {@code codigo}. Repetida (la misma visita, la misma etapa) o de una visita que
     * ya mandó {@link #MAX_ETAPAS}, no hace nada.
     *
     * @return true si se guardó
     */
    @Transactional
    public boolean registrar(String codigo, EtapaRecibida e) {
        if (e == null || e.v() == null || e.v() < 1 || e.visita() == null || !UUID_TEXTO.matcher(e.visita()).matches()
                || e.evento() == null || !EVENTO.matcher(e.evento()).matches() || e.orden() == null || e.orden() < 1
                || e.orden() > MAX_ETAPAS || e.disparador() == null || !DISPARADOR.matcher(e.disparador()).matches()
                || e.nombre() == null || e.nombre().isBlank() || e.nombre().strip().length() > 40) {
            throw new EtapaRechazadaException("Etapa no válida", false);
        }
        Variante variante = variantes.findByCodigo(codigo).filter(v -> !v.archivada())
                .orElseThrow(() -> new EtapaRechazadaException("No existe la landing " + codigo, true));
        boolean esSitio = versiones.findByVarianteIdAndNumero(variante.getId(), e.v()).filter(Version::esSitio).isPresent();
        if (!esSitio) {
            throw new EtapaRechazadaException("No existe la versión " + e.v() + " de " + codigo, true);
        }
        UUID visita = UUID.fromString(e.visita());
        long yaTiene = jdbc.sql("select count(*) from crm.campana_etapa where variante_id = :v and visita = :visita")
                .param("v", variante.getId()).param("visita", visita).query(Long.class).single();
        if (yaTiene >= MAX_ETAPAS) {
            return false;
        }
        boolean repetida = jdbc.sql("select count(*) from crm.campana_etapa where variante_id = :v and visita = :visita "
                        + "and evento = :evento")
                .param("v", variante.getId()).param("visita", visita).param("evento", e.evento())
                .query(Long.class).single() > 0;
        if (repetida) {
            return false;
        }
        Map<String, String> utm = e.utm() == null ? Map.of() : e.utm();
        try {
            jdbc.sql("insert into crm.campana_etapa (id, variante_id, version, visita, evento, nombre, orden, disparador, "
                            + "utm_source, utm_medium, utm_campaign, utm_content) values (:id, :v, :n, :visita, :evento, "
                            + ":nombre, :orden, :disparador, :us, :um, :uc, :ut)")
                    .param("id", Uuid7.nuevo()).param("v", variante.getId()).param("n", e.v()).param("visita", visita)
                    .param("evento", e.evento()).param("nombre", e.nombre().strip()).param("orden", e.orden())
                    .param("disparador", e.disparador())
                    .param("us", utm(utm, "source")).param("um", utm(utm, "medium"))
                    .param("uc", utm(utm, "campaign")).param("ut", utm(utm, "content"))
                    .update();
        } catch (DataIntegrityViolationException carrera) {
            return false; // la misma etapa llegó dos veces a la vez
        }
        return true;
    }

    /** El recorrido de una campaña: el total, cada variante y, dentro de cada una, cada versión. */
    @Transactional(readOnly = true)
    public RecorridoCampana de(UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        String deLaCampana = "variante_id in (select id from crm.campana_variante where campana_id = :c)";
        List<RecorridoVariante> porVariante = variantes.findByCampanaIdOrderByCreadoEnAsc(campanaId).stream()
                .map(v -> {
                    List<RecorridoVersion> porVersion = jdbc.sql("select distinct version from crm.campana_etapa "
                                    + "where variante_id = :v order by version")
                            .param("v", v.getId()).query(Integer.class).list().stream()
                            .map(n -> new RecorridoVersion(n,
                                    visitas("variante_id = :v and version = :n", v.getId(), n),
                                    etapas("variante_id = :v and version = :n", v.getId(), n)))
                            .toList();
                    return new RecorridoVariante(v.getId(), v.getNombre(), v.getVersionAprobada(),
                            visitas("variante_id = :v", v.getId(), null), etapas("variante_id = :v", v.getId(), null),
                            porVersion);
                })
                .toList();
        return new RecorridoCampana(visitas(deLaCampana, campanaId, null), etapas(deLaCampana, campanaId, null),
                porVariante);
    }

    private long visitas(String donde, UUID id, Integer version) {
        return parametros(jdbc.sql("select count(distinct visita) from crm.campana_etapa where " + donde), donde, id,
                version).query(Long.class).single();
    }

    /** Cada etapa con las personas (visitas) que llegaron, en el orden de la landing. */
    private List<EtapaContada> etapas(String donde, UUID id, Integer version) {
        return parametros(jdbc.sql("select evento, max(nombre) as nombre, min(orden) as orden, max(disparador) as disparador, "
                + "count(distinct visita) as personas from crm.campana_etapa where " + donde
                + " group by evento order by min(orden), evento"), donde, id, version)
                .query((rs, i) -> new EtapaContada(rs.getString("evento"), rs.getString("nombre"), rs.getInt("orden"),
                        rs.getString("disparador"), rs.getLong("personas")))
                .list();
    }

    private static JdbcClient.StatementSpec parametros(JdbcClient.StatementSpec consulta, String donde, UUID id,
                                                       Integer version) {
        JdbcClient.StatementSpec c = consulta.param(donde.contains(":c") ? "c" : "v", id);
        return version == null ? c : c.param("n", version);
    }

    private static String utm(Map<String, String> utm, String clave) {
        return Optional.ofNullable(utm.get(clave)).map(String::strip).filter(s -> !s.isEmpty())
                .map(s -> s.length() > MAX_UTM ? s.substring(0, MAX_UTM) : s).orElse(null);
    }
}
