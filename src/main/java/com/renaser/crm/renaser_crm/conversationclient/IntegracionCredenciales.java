package com.renaser.crm.renaser_crm.conversationclient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class IntegracionCredenciales {
    public record Permiso(String ambito, Set<UUID> cuentas, Set<UUID> eventos, Set<String> scopes, String huella) {
        public void cuenta(UUID id) {
            if (!cuentas.contains(id)) throw new ErrorIntegracion(403, "cuenta_no_autorizada");
        }
        public void evento(UUID id) {
            if (!eventos.contains(id)) throw new ErrorIntegracion(403, "evento_no_autorizado");
        }
        public String actor() { return "conversacion:" + huella.substring(0, 12); }
    }
    private final boolean habilitada;
    private final List<Permiso> permisos;

    public IntegracionCredenciales(JsonContrato c,
            @Value("${renaser.conversacion.integracion.habilitada:false}") boolean habilitada,
            @Value("${renaser.conversacion.integracion.credenciales:[]}") String configuracion) {
        this.habilitada = habilitada;
        var lista = new ArrayList<Permiso>();
        try {
            JsonNode config = c.json.readTree(configuracion);
            if (!config.isArray()) throw new IllegalArgumentException();
            for (JsonNode n : config) {
                c.campos(n, Set.of("token_sha256", "ambito", "cuentas", "eventos", "scopes"), Set.of());
                String hash = c.texto(n, "token_sha256", 64);
                if (!hash.matches("[a-f0-9]{64}")) throw new IllegalArgumentException();
                Set<UUID> cuentas = ids(n.path("cuentas"));
                Set<UUID> eventos = ids(n.path("eventos"));
                Set<String> scopes = Set.copyOf(n.path("scopes").valueStream().map(JsonNode::asString).toList());
                if (cuentas.isEmpty() || eventos.isEmpty() || scopes.isEmpty()) throw new IllegalArgumentException();
                lista.add(new Permiso(c.texto(n, "ambito", 128), cuentas, eventos, scopes, hash));
            }
            if (habilitada && lista.isEmpty()) throw new IllegalArgumentException();
        } catch (RuntimeException e) { throw new IllegalArgumentException("Configuración de integración inválida; se requieren hashes, scopes, cuentas y eventos explícitos"); }
        permisos = List.copyOf(lista);
    }

    private static Set<UUID> ids(JsonNode n) {
        if (!n.isArray()) throw new IllegalArgumentException();
        return Set.copyOf(n.valueStream().map(v -> UUID.fromString(v.asString())).toList());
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
