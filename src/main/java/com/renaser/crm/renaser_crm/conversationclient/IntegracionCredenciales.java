package com.renaser.crm.renaser_crm.conversationclient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Credenciales con las que el servicio de conversación llama al CRM. Cada una fija su ámbito, sus cuentas, sus
 * scopes y los eventos que alcanza: una lista explícita o {@code "*"} (spec 011, FR-018), que son todos los de
 * {@code crm.evento}, consultados con una caché de 30 s, para que el bot reconozca un evento recién publicado
 * sin script ni reinicio. El feed sigue publicando solo eventos publicados con días futuros.
 */
@Service
public class IntegracionCredenciales {
    static final Duration VIGENCIA_EVENTOS = Duration.ofSeconds(30);

    /**
     * Lo que puede una credencial. {@link #alcanza(UUID)} admite {@code null} (devuelve false): un ítem
     * sin evento, como una FAQ, no rompe los filtros.
     */
    public record Permiso(String ambito, Set<UUID> cuentas, Set<UUID> eventosExplicitos, Set<String> scopes, String huella,
                          CatalogoEventos catalogo) {
        public void cuenta(UUID id) {
            if (!cuentas.contains(id)) throw new ErrorIntegracion(403, "cuenta_no_autorizada");
        }
        public void evento(UUID id) {
            if (!alcanza(id)) throw new ErrorIntegracion(403, "evento_no_autorizado");
        }
        /**
         * Si la credencial alcanza ese evento. Con {@code "*"} un evento recién creado cuenta al instante (se busca en
         * la base si no está en la caché); preguntar a {@link #eventos()} lo daría por ajeno durante 30 s.
         */
        public boolean alcanza(UUID id) {
            return catalogo == null ? id != null && eventosExplicitos.contains(id) : catalogo.existe(id);
        }
        /**
         * Los eventos que alcanza: la lista de la configuración o, con {@code "*"}, los de {@code crm.evento} según la
         * caché de 30 s. Para recorrerlos; para decidir si alcanza uno, {@link #alcanza(UUID)}.
         */
        public Set<UUID> eventos() {
            return catalogo == null ? eventosExplicitos : catalogo.todos();
        }
        public boolean todosLosEventos() { return catalogo != null; }
        public String actor() { return "conversacion:" + huella.substring(0, 12); }
    }

    /** Los ids de {@code crm.evento}, releídos cada 30 s; un id que no está en la caché se busca en la base. */
    public static final class CatalogoEventos {
        private final JdbcClient jdbc;
        private final Clock reloj;
        private volatile Set<UUID> cache = Set.of();
        private volatile Instant hasta = Instant.EPOCH;

        CatalogoEventos(JdbcClient jdbc, Clock reloj) {
            this.jdbc = jdbc;
            this.reloj = reloj;
        }

        Set<UUID> todos() {
            if (reloj.instant().isBefore(hasta)) return cache;
            Set<UUID> leidos = Collections.unmodifiableSet(new HashSet<>(
                    jdbc.sql("select id from crm.evento").query(UUID.class).list()));
            cache = leidos;
            hasta = reloj.instant().plus(VIGENCIA_EVENTOS);
            return leidos;
        }

        /** Un evento creado después de la última lectura se reconoce igual, sin esperar los 30 s. */
        boolean existe(UUID id) {
            if (id == null) return false;
            if (todos().contains(id)) return true;
            boolean nuevo = jdbc.sql("select count(*) from crm.evento where id = ?").param(id).query(Long.class).single() > 0;
            if (nuevo) hasta = Instant.EPOCH;
            return nuevo;
        }
    }

    private final boolean habilitada;
    private final List<Permiso> permisos;

    public IntegracionCredenciales(JsonContrato c, JdbcClient jdbc, Clock reloj,
            @Value("${renaser.conversacion.integracion.habilitada:false}") boolean habilitada,
            @Value("${renaser.conversacion.integracion.credenciales:[]}") String configuracion) {
        this.habilitada = habilitada;
        var lista = new ArrayList<Permiso>();
        CatalogoEventos catalogo = new CatalogoEventos(jdbc, reloj);
        try {
            JsonNode config = c.json.readTree(configuracion);
            if (!config.isArray()) throw new IllegalArgumentException();
            for (JsonNode n : config) {
                c.campos(n, Set.of("token_sha256", "ambito", "cuentas", "eventos", "scopes"), Set.of());
                String hash = c.texto(n, "token_sha256", 64);
                if (!hash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException();
                Set<UUID> cuentas = ids(n.path("cuentas"));
                boolean todos = n.path("eventos").isString() && "*".equals(n.path("eventos").asString());
                Set<UUID> eventos = todos ? Set.of() : ids(n.path("eventos"));
                Set<String> scopes = Set.copyOf(n.path("scopes").valueStream().map(JsonNode::asString).toList());
                if (cuentas.isEmpty() || (!todos && eventos.isEmpty()) || scopes.isEmpty()) throw new IllegalArgumentException();
                lista.add(new Permiso(c.texto(n, "ambito", 128), cuentas, eventos, scopes, hash, todos ? catalogo : null));
            }
            if (habilitada && lista.isEmpty()) throw new IllegalArgumentException();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Configuración de integración inválida; se requieren hashes, scopes, cuentas "
                    + "y eventos explícitos o \"*\"");
        }
        permisos = List.copyOf(lista);
    }

    /** Lista de UUID; se guarda en un conjunto que admite {@code contains(null)}. */
    private static Set<UUID> ids(JsonNode n) {
        if (!n.isArray()) throw new IllegalArgumentException();
        return Collections.unmodifiableSet(new HashSet<>(n.valueStream().map(v -> UUID.fromString(v.asString())).toList()));
    }

    public Permiso autenticar(String autorizacion, String scope) {
        if (!habilitada) throw new ErrorIntegracion(503, "integracion_desactivada");
        if (autorizacion == null || !autorizacion.startsWith("Bearer ") || autorizacion.length() > 4096) {
            throw new ErrorIntegracion(401, "credencial_requerida");
        }
        byte[] hash = JsonContrato.sha256(autorizacion.substring(7)).getBytes(StandardCharsets.US_ASCII);
        Permiso p = permisos.stream().filter(v -> MessageDigest.isEqual(hash, v.huella().getBytes(StandardCharsets.US_ASCII)))
                .findFirst().orElseThrow(() -> new ErrorIntegracion(401, "credencial_invalida"));
        if (!p.scopes().contains(scope)) throw new ErrorIntegracion(403, "scope_no_autorizado");
        return p;
    }
}
