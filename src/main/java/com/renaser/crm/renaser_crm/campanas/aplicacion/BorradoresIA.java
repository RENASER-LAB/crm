package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.LugarDeDia;
import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.dominio.Campana;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FaltanDatosException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneracionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RedactorNoDisponibleException;
import com.renaser.crm.renaser_crm.landingclient.GeneradorLandings;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Los borradores que prepara la IA al crear una campaña o una landing (specs/011, historia 4, R9): el de la
 * landing (con el generador de landings) y el del flyer (con el redactor del flyer), a la vez y con su avance
 * en palabras en {@code crm.borrador_ia}.
 *
 * <p><b>Nada se publica solo</b> (constitución VII): una landing lista se sube como versión nueva y pasa por la
 * revisión y la aprobación de siempre; un flyer listo deja sus versiones para elegir. Las fechas, sedes y
 * precios salen de la campaña y no los escribe la IA (FR-021).
 *
 * <p>Las filas nacen {@code EN_COLA} dentro de la transacción de quien las pide (así el alta ya las devuelve) y
 * los trabajos arrancan después, cada uno en su hilo virtual ({@link #lanzarPendientes}). Con la revisión
 * síncrona (las pruebas) corren en el mismo hilo. Uno que pasa de 15 minutos, o que quedó a medias por un
 * reinicio, se da por fallido al leerlo, con un motivo que se entiende.
 */
@Service
public class BorradoresIA {

    private static final Logger log = LoggerFactory.getLogger(BorradoresIA.class);
    static final String ACTOR = GestionCampanas.ACTOR;
    public static final String LANZADO = "BORRADOR_IA_LANZADO";
    public static final String FALLIDO = "BORRADOR_IA_FALLIDO";
    public static final int MAX_REINTENTOS = 3;
    static final Duration PLAZO = Duration.ofMinutes(15);
    static final String EN_COLA_TEXTO = "Esperando su turno";

    private final JdbcClient jdbc;
    private final CampanaRepository campanas;
    private final EventosDeCampanas eventos;
    private final DiasDeCampana dias;
    private final GeneracionFlyer flyer;
    private final GeneradorLandings generador;
    private final AuditoriaService auditoria;
    private final CampanasProperties propiedades;
    private final TransactionTemplate tx;
    private final Clock reloj;

    public BorradoresIA(JdbcClient jdbc, CampanaRepository campanas, EventosDeCampanas eventos, DiasDeCampana dias,
                        GeneracionFlyer flyer, GeneradorLandings generador, AuditoriaService auditoria,
                        CampanasProperties propiedades, PlatformTransactionManager transacciones, Clock reloj) {
        this.jdbc = jdbc;
        this.campanas = campanas;
        this.eventos = eventos;
        this.dias = dias;
        this.flyer = flyer;
        this.generador = generador;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.tx = new TransactionTemplate(transacciones);
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ pedir

    /**
     * Deja en cola el borrador de la landing y, si {@code conFlyer}, el del flyer. Dentro de la transacción de
     * quien lo pide; los trabajos arrancan con {@link #lanzarPendientes} cuando esa transacción termina. Si
     * uno igual ya está en marcha, se queda ese.
     */
    public List<BorradorVista> encolar(UUID campanaId, UUID varianteId, boolean conFlyer) {
        // La campaña y la landing recién creadas por JPA tienen que estar en la base antes que su FK las busque.
        campanas.flush();
        List<BorradorVista> creados = new ArrayList<>();
        if (varianteId != null) {
            creados.add(nuevo(campanaId, varianteId, "LANDING"));
        }
        if (conFlyer) {
            creados.add(nuevo(campanaId, null, "FLYER"));
        }
        return creados;
    }

    /** Arranca los borradores en cola de la campaña: cada uno en su hilo, o aquí mismo en las pruebas. */
    public void lanzarPendientes(UUID campanaId) {
        List<UUID> pendientes = jdbc.sql("select id from crm.borrador_ia where campana_id = :c and estado = 'EN_COLA'"
                + " order by creado_en, tipo").param("c", campanaId).query(UUID.class).list();
        for (UUID id : pendientes) {
            if (propiedades.revisionAsync()) {
                Thread.ofVirtual().name("borrador-ia-" + id).start(() -> ejecutar(id));
            } else {
                ejecutar(id);
            }
        }
    }

    /**
     * Reintentar uno fallido (máximo {@value #MAX_REINTENTOS} veces): vuelve a la cola y arranca. 409
     * {@code en_curso} si se está preparando y {@code sin_reintentos} si ya se agotaron.
     */
    public BorradorVista reintentar(UUID campanaId, UUID borradorId) {
        BorradorVista vista = tx.execute(estado -> {
            Map<String, Object> f = fila(borradorId);
            if (f == null || !campanaId.equals(uuid(f.get("campana_id")))) {
                throw new RecursoNoEncontradoException("La campaña no tiene ese borrador");
            }
            String est = (String) f.get("estado");
            if ("EN_COLA".equals(est) || "PREPARANDO".equals(est)) {
                throw new ConflictoException("en_curso", "Este borrador ya se está preparando. Espera a que termine.");
            }
            if ("LISTO".equals(est)) {
                throw new ConflictoException("en_curso", "Este borrador ya está listo: revísalo en la lista.");
            }
            int intentos = ((Number) f.get("intentos")).intValue();
            if (intentos >= MAX_REINTENTOS) {
                throw new ConflictoException("sin_reintentos", "Ya se reintentó " + MAX_REINTENTOS + " veces. Sube una "
                        + "landing hecha afuera o pide ayuda al equipo.");
            }
            UUID varianteId = f.get("variante_id") == null ? null : uuid(f.get("variante_id"));
            try {
                jdbc.sql("update crm.borrador_ia set estado = 'EN_COLA', etapa = :etapa, motivo = null,"
                                + " intentos = intentos + 1, en_marcha = :marcha, actualizado_en = :ahora where id = :id")
                        .param("etapa", EN_COLA_TEXTO).param("marcha", enMarcha(campanaId, varianteId, (String) f.get("tipo")))
                        .param("ahora", ahora()).param("id", borradorId).update();
            } catch (DataIntegrityViolationException e) {
                throw new ConflictoException("en_curso", "Ya hay otro borrador igual preparándose. Espera a que termine.");
            }
            auditoria.registrar(ACTOR, LANZADO, "CAMPANA", campanaId, "REINTENTO", "{\"borrador\":\"" + borradorId + "\"}");
            return vista(fila(borradorId));
        });
        lanzarPendientes(campanaId);
        return de(campanaId).stream().filter(b -> b.id().equals(borradorId)).findFirst().orElse(vista);
    }

    // ------------------------------------------------------------------ leer

    /**
     * Los borradores de la campaña: el último de cada landing y el último del flyer. Los que se pasaron del
     * plazo (o quedaron a medias por un reinicio) se dan aquí por fallidos.
     */
    public List<BorradorVista> de(UUID campanaId) {
        vencer(campanaId);
        List<Map<String, Object>> filas = jdbc.sql("select * from crm.borrador_ia where campana_id = :c"
                + " order by creado_en desc").param("c", campanaId).query().listOfRows();
        Map<String, BorradorVista> ultimos = new LinkedHashMap<>();
        for (Map<String, Object> f : filas) {
            String clave = f.get("tipo") + ":" + f.get("variante_id");
            ultimos.putIfAbsent(clave, vista(f));
        }
        List<BorradorVista> lista = new ArrayList<>(ultimos.values());
        java.util.Collections.reverse(lista);
        return lista;
    }

    // ------------------------------------------------------------------ hacer

    void ejecutar(UUID borradorId) {
        int tomado = jdbc.sql("update crm.borrador_ia set estado = 'PREPARANDO', etapa = :etapa, actualizado_en = :ahora"
                        + " where id = :id and estado = 'EN_COLA'")
                .param("etapa", EN_COLA_TEXTO).param("ahora", ahora()).param("id", borradorId).update();
        if (tomado == 0) {
            return; // otro hilo ya lo tomó, o ya no está en cola
        }
        Map<String, Object> f = fila(borradorId);
        UUID campanaId = uuid(f.get("campana_id"));
        try {
            if ("FLYER".equals(f.get("tipo"))) {
                hacerFlyer(borradorId, campanaId);
            } else {
                hacerLanding(borradorId, campanaId, uuid(f.get("variante_id")));
            }
        } catch (GeneradorLandings.NoDisponible | GeneradorLandings.Rechazado e) {
            fallar(borradorId, campanaId, e.getMessage());
        } catch (FaltanDatosException e) {
            fallar(borradorId, campanaId, "Al flyer le falta la fecha, la hora o la sede de la campaña: complétalas y "
                    + "reintenta.");
        } catch (RedactorNoDisponibleException e) {
            fallar(borradorId, campanaId, "La IA no pudo escribir el flyer ahora. Reintenta en unos minutos o "
                    + "escríbelo a mano en el flyer.");
        } catch (RuntimeException e) {
            log.warn("borrador_ia.fallo id={} motivo={}", borradorId, e.toString());
            String mensaje = e.getMessage() == null || e.getMessage().isBlank() ? null : e.getMessage();
            fallar(borradorId, campanaId, mensaje != null && mensaje.length() < 300 && !mensaje.contains("Exception")
                    ? mensaje : "Algo falló al prepararlo. Puedes reintentarlo.");
        }
    }

    private void hacerFlyer(UUID borradorId, UUID campanaId) {
        avanzar(borradorId, "Escribiendo los textos del flyer");
        GeneracionFlyer.Generacion g = flyer.generar(campanaId, borradorId);
        if (g.versiones().isEmpty()) {
            fallar(borradorId, campanaId, "La IA no pudo escribir el flyer ahora. Reintenta en unos minutos.");
            return;
        }
        terminar(borradorId, g.versiones().size() == 1 ? "1 versión lista para elegir"
                : g.versiones().size() + " versiones listas para elegir");
    }

    private void hacerLanding(UUID borradorId, UUID campanaId, UUID varianteId) {
        GeneradorLandings.Trabajo trabajo = generador.crear(pedido(campanaId, varianteId));
        jdbc.sql("update crm.borrador_ia set trabajo_externo = :t, actualizado_en = :ahora where id = :id")
                .param("t", trabajo.trabajoId() + "|" + trabajo.evento()).param("ahora", ahora()).param("id", borradorId)
                .update();
        Instant limite = reloj.instant().plus(PLAZO);
        while (reloj.instant().isBefore(limite)) {
            GeneradorLandings.Avance a = generador.avance(trabajo.trabajoId());
            if (a.terminado()) {
                if (a.fallo()) {
                    fallar(borradorId, campanaId, a.causa());
                    return;
                }
                avanzar(borradorId, "Subiendo la página a la landing");
                generador.publicar(trabajo);
                terminar(borradorId, "Lista para revisar");
                return;
            }
            avanzar(borradorId, a.texto());
            dormir(generador.esperaEntreConsultasMs());
        }
        fallar(borradorId, campanaId, "La IA tardó más de 15 minutos. Puedes reintentarlo o subir una landing hecha "
                + "afuera.");
    }

    /** El pedido al generador: todo sale de la campaña y su evento; la IA no escribe fechas, sedes ni precios. */
    GeneradorLandings.Pedido pedido(UUID campanaId, UUID varianteId) {
        Campana c = campanas.findById(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la campaña " + campanaId));
        Evento e = eventos.evento(c.getEventoId());
        List<GeneradorLandings.Sesion> sesiones = new ArrayList<>();
        for (DiaEvento d : dias.de(campanaId)) {
            Lugar lugar = LugarDeDia.de(d, e);
            LocalTime registro = c.getHoraRegistro() != null ? c.getHoraRegistro() : d.getInicio().minusMinutes(30);
            sesiones.add(new GeneradorLandings.Sesion(c.getCiudad(), lugar.sede(), lugar.direccion(),
                    d.getMapsUrl() != null ? d.getMapsUrl() : e.getMapsUrl(), d.getFecha(), d.getInicio(), d.getFin(),
                    registro));
        }
        if (sesiones.isEmpty()) {
            throw new GeneradorLandings.Rechazado("La campaña no tiene fechas: ponle al menos una y reintenta.");
        }
        String quien = c.getQuienDirige() != null ? c.getQuienDirige() : e.getQuienDirige();
        String rol = e.getQuienDirigeRol() != null ? e.getQuienDirigeRol() : Evento.ROL_POR_DEFECTO;
        return new GeneradorLandings.Pedido(varianteId, e.getNombre(), e.getDescripcion(), quien, rol, sesiones,
                c.getAcceso().name(), c.getCupos(), c.getPrecio(), c.getMoneda(), c.getEnlacePago(),
                c.getModalidad().name());
    }

    // ------------------------------------------------------------------ filas

    private BorradorVista nuevo(UUID campanaId, UUID varianteId, String tipo) {
        String marcha = enMarcha(campanaId, varianteId, tipo);
        List<Map<String, Object>> enCurso = jdbc.sql("select * from crm.borrador_ia where en_marcha = :m")
                .param("m", marcha).query().listOfRows();
        if (!enCurso.isEmpty()) {
            return vista(enCurso.getFirst());
        }
        UUID id = Uuid7.nuevo(reloj);
        try {
            jdbc.sql("insert into crm.borrador_ia (id, campana_id, variante_id, tipo, estado, etapa, intentos, en_marcha,"
                            + " creado_en, actualizado_en) values (:id, :c, :v, :tipo, 'EN_COLA', :etapa, 0, :m, :ahora, :ahora)")
                    .param("id", id).param("c", campanaId).param("v", varianteId).param("tipo", tipo)
                    .param("etapa", EN_COLA_TEXTO).param("m", marcha).param("ahora", ahora()).update();
        } catch (DuplicateKeyException e) {
            return vista(jdbc.sql("select * from crm.borrador_ia where en_marcha = :m").param("m", marcha).query()
                    .listOfRows().getFirst());
        }
        auditoria.registrar(ACTOR, LANZADO, "CAMPANA", campanaId, tipo,
                "{\"borrador\":\"" + id + "\",\"variante\":" + GestionCampanas.comillas(varianteId) + "}");
        return vista(fila(id));
    }

    private void avanzar(UUID id, String etapa) {
        jdbc.sql("update crm.borrador_ia set etapa = :etapa, actualizado_en = :ahora where id = :id and estado = 'PREPARANDO'")
                .param("etapa", etapa).param("ahora", ahora()).param("id", id).update();
    }

    private void terminar(UUID id, String etapa) {
        jdbc.sql("update crm.borrador_ia set estado = 'LISTO', etapa = :etapa, motivo = null, en_marcha = null,"
                        + " actualizado_en = :ahora where id = :id and estado = 'PREPARANDO'")
                .param("etapa", etapa).param("ahora", ahora()).param("id", id).update();
    }

    private void fallar(UUID id, UUID campanaId, String motivo) {
        String texto = motivo == null || motivo.isBlank() ? "Algo falló al prepararlo. Puedes reintentarlo." : motivo;
        int n = jdbc.sql("update crm.borrador_ia set estado = 'FALLIDO', etapa = null, motivo = :motivo, en_marcha = null,"
                        + " actualizado_en = :ahora where id = :id and estado in ('EN_COLA', 'PREPARANDO')")
                .param("motivo", texto.length() > 1000 ? texto.substring(0, 1000) : texto).param("ahora", ahora())
                .param("id", id).update();
        if (n > 0) {
            auditoria.registrarSiempre(ACTOR, FALLIDO, "CAMPANA", campanaId, null, "{\"borrador\":\"" + id + "\"}");
        }
    }

    /** Lo que se pasó del plazo o quedó en cola tras un reinicio (en cola más de 2 minutos sin arrancar). */
    private void vencer(UUID campanaId) {
        Instant ahora = reloj.instant();
        List<Map<String, Object>> viejos = jdbc.sql("select id, estado, actualizado_en from crm.borrador_ia"
                        + " where campana_id = :c and estado in ('EN_COLA', 'PREPARANDO')")
                .param("c", campanaId).query().listOfRows();
        for (Map<String, Object> f : viejos) {
            Instant cuando = instante(f.get("actualizado_en"));
            boolean enCola = "EN_COLA".equals(f.get("estado"));
            Duration limite = enCola ? Duration.ofMinutes(2) : PLAZO;
            if (cuando != null && cuando.plus(limite).isBefore(ahora)) {
                fallar(uuid(f.get("id")), campanaId, enCola
                        ? "Se interrumpió antes de empezar (el CRM se reinició). Puedes reintentarlo."
                        : "La IA tardó más de 15 minutos o se interrumpió. Puedes reintentarlo o subir una landing "
                                + "hecha afuera.");
            }
        }
    }

    private Map<String, Object> fila(UUID id) {
        List<Map<String, Object>> filas = jdbc.sql("select * from crm.borrador_ia where id = :id").param("id", id)
                .query().listOfRows();
        return filas.isEmpty() ? null : filas.getFirst();
    }

    private static BorradorVista vista(Map<String, Object> f) {
        return new BorradorVista(uuid(f.get("id")), (String) f.get("tipo"), (String) f.get("estado"),
                (String) f.get("etapa"), (String) f.get("motivo"),
                f.get("variante_id") == null ? null : uuid(f.get("variante_id")), ((Number) f.get("intentos")).intValue());
    }

    static String enMarcha(UUID campanaId, UUID varianteId, String tipo) {
        return campanaId + ":" + (varianteId == null ? "-" : varianteId) + ":" + tipo;
    }

    private Timestamp ahora() {
        return Timestamp.from(reloj.instant());
    }

    private static Instant instante(Object valor) {
        if (valor instanceof Timestamp t) {
            return t.toInstant();
        }
        if (valor instanceof java.time.OffsetDateTime o) {
            return o.toInstant();
        }
        if (valor instanceof Instant i) {
            return i;
        }
        return null;
    }

    private static UUID uuid(Object valor) {
        return valor instanceof UUID u ? u : UUID.fromString(valor.toString());
    }

    private static void dormir(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GeneradorLandings.NoDisponible("Se interrumpió la espera del diseñador de landings.");
        }
    }
}
