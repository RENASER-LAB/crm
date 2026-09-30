package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.TelefonoInvalidoException;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteRegistrado;
import com.renaser.crm.renaser_crm.shared.events.AsistenteSolicitoBaja;
import com.renaser.crm.renaser_crm.shared.ports.InteresadosSink;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Los interesados: quién escribió o preguntó por un evento y todavía no se inscribió, y cuánto le
 * interesa. Implementa {@link InteresadosSink} (lo llaman la inscripción por WhatsApp y el menú del
 * bot) y da la lista a la consola ({@code /interesados}).
 *
 * <h2>Reglas</h2>
 * <ul>
 *   <li>Una fila por teléfono y evento; sin evento, una por teléfono.</li>
 *   <li>La temperatura solo sube. Volver a escribir actualiza el último contacto.</li>
 *   <li>Quien ya es asistente de ese evento no se anota: ya está donde queríamos. Sin evento,
 *       basta con que sea asistente de alguno: un «hola» de alguien inscrito no es un interesado
 *       nuevo.</li>
 *   <li>Al inscribirse ({@link AsistenteRegistrado}) su fila de ese evento, y la de sin evento, quedan
 *       convertidas con el asistente. No se borran: el equipo quiere ver qué funcionó.</li>
 *   <li>Quien pidió la baja, o dijo «NO» a que guardemos sus datos, se borra y no se vuelve a
 *       anotar: un interesado es alguien a quien el equipo podría escribir, y a esa persona no.</li>
 * </ul>
 *
 * <p>Cada anotación va en su propia transacción y se traga los errores (ver el contrato del
 * puerto): quien llama está contestando a una persona y eso no puede fallar por un apunte.
 */
@Service
public class Interesados implements InteresadosSink {

    private static final Logger log = LoggerFactory.getLogger(Interesados.class);

    /**
     * Lectura de {@code supresion_global}, que es de {@code consent}. Por SQL y no por su
     * repositorio: {@code consent} depende de {@code attendee} y el import cerraría un ciclo.
     * Solo lectura, como {@code policy.ConversacionLookup} con la conversación.
     */
    private static final String SUPRIMIDO = """
            select count(*) from crm.supresion_global where telefono_normalizado = ?""";

    private final InteresadoRepository interesados;
    private final AsistenteRepository asistentes;
    private final TelefonoNormalizador normalizador;
    private final JdbcClient jdbc;
    private final TransactionTemplate aparte;
    private final Clock reloj;

    public Interesados(InteresadoRepository interesados, AsistenteRepository asistentes,
                       TelefonoNormalizador normalizador, JdbcClient jdbc,
                       PlatformTransactionManager transacciones, Clock reloj) {
        this.interesados = interesados;
        this.asistentes = asistentes;
        this.normalizador = normalizador;
        this.jdbc = jdbc;
        this.aparte = new TransactionTemplate(transacciones);
        this.aparte.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ el puerto

    @Override
    public void registrar(String telefono, UUID eventoIdONull, String origen, Temperatura temperatura,
                          String nombre) {
        registrar(telefono, eventoIdONull, origen, temperatura, nombre, null, null);
    }

    @Override
    public void registrar(String telefono, UUID eventoIdONull, String origen, Temperatura temperatura,
                          String nombre, UUID campanaId, UUID varianteId) {
        if (temperatura == null || origen == null || origen.isBlank()) {
            log.warn("interesado.ignorado motivo=sin_origen_o_temperatura");
            return;
        }
        Optional<String> normalizado = normalizar(telefono);
        if (normalizado.isEmpty()) {
            return;
        }
        try {
            anotar(normalizado.get(), eventoIdONull, origen, temperatura, nombre, campanaId, varianteId);
        } catch (DataIntegrityViolationException carrera) {
            // Dos mensajes del mismo teléfono a la vez: el otro insertó primero. Ahora la fila
            // existe y el segundo intento la actualiza.
            try {
                anotar(normalizado.get(), eventoIdONull, origen, temperatura, nombre, campanaId, varianteId);
            } catch (RuntimeException e) {
                log.warn("interesado.no_anotado telefono={} detalle={}",
                        Telefonos.enmascarar(normalizado.get()), e.getMessage());
            }
        } catch (RuntimeException e) {
            log.warn("interesado.no_anotado telefono={} detalle={}",
                    Telefonos.enmascarar(normalizado.get()), e.getMessage());
        }
    }

    @Override
    public void descartar(String telefono, UUID eventoIdONull) {
        normalizar(telefono).ifPresent(t -> {
            try {
                aparte.executeWithoutResult(estado -> interesados
                        .findByTelefonoNormalizadoAndEventoClave(t, Interesado.clave(eventoIdONull))
                        .filter(i -> i.getConvertidoEn() == null)
                        .ifPresent(interesados::delete));
            } catch (RuntimeException e) {
                log.warn("interesado.no_descartado telefono={} detalle={}", Telefonos.enmascarar(t), e.getMessage());
            }
        });
    }

    private void anotar(String telefono, UUID eventoId, String origen, Temperatura temperatura, String nombre,
                        UUID campanaId, UUID varianteId) {
        aparte.executeWithoutResult(estado -> {
            if (yaEsAsistente(telefono, eventoId) || suprimido(telefono)) {
                return;
            }
            Instant ahora = reloj.instant();
            Interesado interesado = interesados
                    .findByTelefonoNormalizadoAndEventoClave(telefono, Interesado.clave(eventoId))
                    .orElseGet(() -> new Interesado(UUID.randomUUID(), telefono, eventoId, origen,
                            temperatura, ahora));
            interesado.contacto(origen, temperatura, nombre, ahora);
            interesado.vinoDe(campanaId, varianteId);
            interesados.saveAndFlush(interesado);
        });
    }

    private boolean yaEsAsistente(String telefono, UUID eventoId) {
        if (eventoId == null) {
            return !asistentes.findByTelefonoNormalizado(telefono).isEmpty();
        }
        return asistentes.findByTelefonoNormalizadoAndEventoId(telefono, eventoId)
                .filter(a -> a.getEstado() != Estado.BAJA)
                .isPresent();
    }

    private boolean suprimido(String telefono) {
        return jdbc.sql(SUPRIMIDO).param(telefono).query(Long.class).single() > 0;
    }

    private Optional<String> normalizar(String telefono) {
        try {
            return Optional.of(normalizador.normalizar(telefono));
        } catch (TelefonoInvalidoException e) {
            return Optional.empty();
        }
    }

    // ------------------------------------------------------------------ lo que pasa después

    /** Se inscribió: sus filas de ese evento y la de sin evento quedan convertidas. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alRegistrarse(AsistenteRegistrado evento) {
        asistentes.findById(evento.asistenteId()).ifPresent(asistente -> {
            Instant ahora = reloj.instant();
            String telefono = asistente.getTelefonoNormalizado();
            for (UUID clave : List.of(Interesado.clave(evento.eventoId()), Interesado.SIN_EVENTO)) {
                interesados.findByTelefonoNormalizadoAndEventoClave(telefono, clave)
                        .ifPresent(i -> i.convertir(asistente.getId(), ahora));
            }
        });
    }

    /** Pidió la baja: se olvida lo que no llegó a ser inscripción. */
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void alPedirBaja(AsistenteSolicitoBaja evento) {
        normalizar(evento.telefono()).ifPresent(telefono -> interesados.findByTelefonoNormalizado(telefono)
                .stream()
                .filter(i -> i.getConvertidoEn() == null)
                .forEach(interesados::delete));
    }

    // ------------------------------------------------------------------ la consola

    /**
     * Del contacto más reciente al más antiguo. Se filtra en memoria: son decenas o cientos de
     * filas, no miles.
     *
     * @param eventoId         null: todos
     * @param temperatura      null: todas
     * @param soloSinConvertir true: solo los que todavía no se inscribieron
     */
    @Transactional(readOnly = true)
    public List<Interesado> listar(UUID eventoId, Temperatura temperatura, boolean soloSinConvertir) {
        return base(eventoId, soloSinConvertir).stream()
                .filter(i -> temperatura == null || i.getTemperatura() == temperatura)
                .toList();
    }

    /** Cuántos hay de cada temperatura con esos filtros (sin filtrar por temperatura). */
    @Transactional(readOnly = true)
    public Map<Temperatura, Long> conteos(UUID eventoId, boolean soloSinConvertir) {
        Map<Temperatura, Long> conteos = new EnumMap<>(Temperatura.class);
        for (Temperatura t : Temperatura.values()) {
            conteos.put(t, 0L);
        }
        base(eventoId, soloSinConvertir).forEach(i -> conteos.merge(i.getTemperatura(), 1L, Long::sum));
        return conteos;
    }

    private List<Interesado> base(UUID eventoId, boolean soloSinConvertir) {
        List<Interesado> todos = eventoId == null
                ? interesados.findAllByOrderByUltimoContactoDesc()
                : interesados.findByEventoIdOrderByUltimoContactoDesc(eventoId);
        return todos.stream()
                .filter(i -> !soloSinConvertir || i.getConvertidoEn() == null)
                .toList();
    }
}
