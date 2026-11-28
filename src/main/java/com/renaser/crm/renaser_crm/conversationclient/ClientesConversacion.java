package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.CredencialRechazada;
import com.renaser.crm.renaser_crm.conversationclient.BandejaConversacion.Respuesta;
import com.renaser.crm.renaser_crm.shared.events.ClienteCambiado;
import java.sql.Date;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Empuja al bot quién es cliente de la marca de cada número (spec 040, C8, FR-39): {@code POST /v1/clientes/aplicar} con las altas y bajas
 * pendientes de {@code cliente_sync} y {@code POST /v1/clientes/reconciliar} con la lista completa de un número. El bot guarda solo una copia de
 * lectura; si no responde, el cambio queda pendiente y se reintenta (con la misma forma idempotente) hasta que conteste 2xx. Al arrancar se
 * reconcilia cada número de cada marca, y también al asignar o quitar un número ({@link #reconciliarNumero}).
 */
@Component
public class ClientesConversacion implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ClientesConversacion.class);
    static final int LOTE = 1000;

    private final BandejaConversacion bot;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock reloj;
    /** Números cuya reconciliación el bot no aceptó (caído o rechazo): se reintentan en cada pasada de la tarea programada. */
    private final java.util.Set<UUID> sinReconciliar = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public ClientesConversacion(BandejaConversacion bot, JdbcClient jdbc, ObjectMapper json, Clock reloj) {
        this.bot = bot;
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
    }

    @org.springframework.transaction.event.TransactionalEventListener(phase = org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiar(ClienteCambiado cambio) {
        drenar();
    }

    /** Asignar o quitar un número de la marca: ese número recibe la lista de clientes de su marca nueva (o vacía). */
    @org.springframework.transaction.event.TransactionalEventListener(phase = org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiarNumero(com.renaser.crm.renaser_crm.shared.events.NumeroDeMarcaCambiado cambio) {
        reconciliarNumero(cambio.cuentaId());
    }

    @Scheduled(fixedDelayString = "${renaser.clientes.empuje-intervalo-ms:60000}", initialDelayString = "${renaser.clientes.empuje-intervalo-ms:60000}")
    void programado() {
        reintentarReconciliaciones();
        drenar();
    }

    /** Reintenta los números que no quedaron reconciliados (por ejemplo, el bot aún no había arrancado al iniciar el CRM). */
    public int reintentarReconciliaciones() {
        int logradas = 0;
        for (UUID cuenta : new ArrayList<>(sinReconciliar)) {
            if (reconciliarNumero(cuenta)) logradas++;
        }
        return logradas;
    }

    public int pendientesDeReconciliar() {
        return sinReconciliar.size();
    }

    /** Al arrancar: cada número de cada marca queda igual que el CRM. Un bot que no responde no impide el arranque: lo que falló se reintenta en la siguiente pasada. */
    @Override
    public void run(ApplicationArguments args) {
        try {
            jdbc.sql("select cuenta_id from crm.cuenta_marca").query(UUID.class).list().forEach(this::reconciliarNumero);
        } catch (RuntimeException e) {
            log.warn("clientes.reconciliar_arranque_no_disponible causa={}", e.getClass().getSimpleName());
        }
    }

    /** Manda las altas y bajas pendientes a cada número de su marca; solo marca como enviadas las que el bot aceptó en todos los números. */
    public int drenar() {
        List<Map.Entry<UUID, List<Pendiente>>> porMarca = new ArrayList<>(agrupar(pendientes()).entrySet());
        int enviadas = 0;
        for (var e : porMarca) {
            List<UUID> cuentas = jdbc.sql("select cuenta_id from crm.cuenta_marca where marca_id = ? order by cuenta_id").param(e.getKey())
                    .query(UUID.class).list();
            List<UUID> ids = e.getValue().stream().map(Pendiente::id).toList();
            boolean todas = true;
            for (UUID cuenta : cuentas) {
                ObjectNode cuerpo = json.createObjectNode().put("account_id", cuenta.toString());
                var cambios = cuerpo.putArray("cambios");
                e.getValue().forEach(p -> {
                    ObjectNode c = cambios.addObject().put("interlocutor", p.telefono().replaceAll("\\D", "")).put("programa", p.programa())
                            .put("accion", p.accion());
                    if (p.compradoEn() == null) c.putNull("comprado_en"); else c.put("comprado_en", p.compradoEn().toString());
                    c.put("origen", p.origen());
                });
                todas &= aceptado(() -> bot.aplicarClientes(cuerpo));
            }
            if (todas) {
                ids.forEach(id -> jdbc.sql("update crm.cliente_sync set enviada_en = ? where id = ?").params(java.sql.Timestamp.from(reloj.instant()), id).update());
                enviadas += ids.size();
            } else {
                ids.forEach(id -> jdbc.sql("update crm.cliente_sync set intentos = intentos + 1 where id = ?").param(id).update());
            }
        }
        return enviadas;
    }

    /** La lista completa de clientes de la marca de ese número reemplaza la que tiene el bot (conserva a quién ya se saludó). */
    public boolean reconciliarNumero(UUID cuenta) {
        UUID marca = jdbc.sql("select marca_id from crm.cuenta_marca where cuenta_id = ?").param(cuenta).query(UUID.class).optional().orElse(null);
        ObjectNode cuerpo = json.createObjectNode().put("account_id", cuenta.toString());
        var clientes = cuerpo.putArray("clientes");
        if (marca != null) {
            jdbc.sql("select telefono_normalizado, programa, comprado_en, origen from crm.cliente_marca where marca_id = ? order by id").param(marca)
                    .query((rs, n) -> {
                        Date c = rs.getDate("comprado_en");
                        ObjectNode o = clientes.addObject().put("interlocutor", rs.getString(1).replaceAll("\\D", "")).put("programa", rs.getString(2));
                        if (c == null) o.putNull("comprado_en"); else o.put("comprado_en", c.toLocalDate().toString());
                        o.put("origen", rs.getString("origen"));
                        return 0;
                    }).list();
        }
        // Sin marca (se la quitaron al número) la lista va vacía: el bot trata a todos como lead otra vez.
        boolean ok = aceptado(() -> bot.reconciliarClientes(cuerpo));
        if (ok) sinReconciliar.remove(cuenta); else sinReconciliar.add(cuenta);
        return ok;
    }

    private boolean aceptado(java.util.function.Supplier<Respuesta> llamada) {
        try {
            Respuesta r = llamada.get();
            if (!r.ok()) log.warn("clientes.bot_rechazo status={} codigo={}", r.status(), r.codigo());
            return r.ok();
        } catch (BandejaConversacion.NoDisponible | CredencialRechazada e) {
            log.info("clientes.bot_no_disponible causa={}", e.getClass().getSimpleName());
            return false;
        }
    }

    private record Pendiente(UUID id, UUID marcaId, String telefono, String programa, String accion, java.time.LocalDate compradoEn, String origen) {
    }

    private List<Pendiente> pendientes() {
        return jdbc.sql("""
                select s.id, s.marca_id, s.telefono_normalizado, s.programa, s.accion, s.comprado_en,
                       coalesce((select c.origen from crm.cliente_marca c where c.marca_id = s.marca_id and c.telefono_normalizado = s.telefono_normalizado
                                 and c.programa = s.programa), 'MANUAL') as origen
                from crm.cliente_sync s where s.enviada_en is null order by s.creada_en, s.id limit %d""".formatted(LOTE)).query((rs, n) -> {
            Date c = rs.getDate("comprado_en");
            return new Pendiente(rs.getObject("id", UUID.class), rs.getObject("marca_id", UUID.class), rs.getString("telefono_normalizado"),
                    rs.getString("programa"), rs.getString("accion"), c == null ? null : c.toLocalDate(), rs.getString("origen"));
        }).list();
    }

    private static Map<UUID, List<Pendiente>> agrupar(List<Pendiente> lista) {
        Map<UUID, List<Pendiente>> m = new LinkedHashMap<>();
        lista.forEach(p -> m.computeIfAbsent(p.marcaId(), k -> new ArrayList<>()).add(p));
        return m;
    }
}
