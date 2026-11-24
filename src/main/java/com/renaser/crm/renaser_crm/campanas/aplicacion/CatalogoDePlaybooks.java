package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.dominio.CondicionesCampana;
import com.renaser.crm.renaser_crm.campanas.dominio.TipoDePlaybook;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Los ocho playbooks de fábrica con lo que cada uno pide (spec 039, C4). Un tipo está {@code disponible} solo si su
 * campaña modelo existe y su conversación pasa la validación de forma; los demás se listan como «sin contenido» y no
 * se pueden elegir. Lo que el modelo pide como variable se calcula de él, sin textos nuevos en el código.
 */
@Component
public class CatalogoDePlaybooks {

    private static final Pattern MARCADOR = Pattern.compile("\\{\\{\\s*([a-z_]+)\\s*}}");

    /**
     * @param variables claves de lo que la persona llena: {@code fecha}, {@code ciudad}, {@code lugar}, {@code cupos},
     *                  {@code frase}, y según el modelo {@code precio}, {@code cobro}, {@code como_llegar},
     *                  {@code quien_dirige}, {@code grupo}, {@code enlace}. La consola les pone su rótulo.
     */
    public record Playbook(String tipo, String nombre, boolean disponible, UUID modeloId, List<Variable> variables) {
    }

    /** Una variable que el playbook pide: su clave y el rótulo con el que la consola la muestra. */
    public record Variable(String clave, String nombre) {
    }

    private static final java.util.Map<String, String> ROTULOS = java.util.Map.ofEntries(
            java.util.Map.entry("fecha", "Fecha"), java.util.Map.entry("ciudad", "Ciudad"),
            java.util.Map.entry("lugar", "Lugar"), java.util.Map.entry("cupos", "Cupos"),
            java.util.Map.entry("frase", "Frase de entrada"), java.util.Map.entry("precio", "Precio"),
            java.util.Map.entry("cobro", "Cómo se cobra"), java.util.Map.entry("como_llegar", "Cómo llegar"),
            java.util.Map.entry("quien_dirige", "Quién dirige"), java.util.Map.entry("grupo", "Grupo de WhatsApp"),
            java.util.Map.entry("enlace", "Enlace de la sesión"));

    private final JdbcClient jdbc;
    private final RecorridosCampana recorridos;

    public CatalogoDePlaybooks(JdbcClient jdbc, RecorridosCampana recorridos) {
        this.jdbc = jdbc;
        this.recorridos = recorridos;
    }

    @Transactional(readOnly = true)
    public List<Playbook> todos() {
        List<Playbook> lista = new ArrayList<>();
        for (TipoDePlaybook tipo : TipoDePlaybook.values()) {
            lista.add(de(tipo));
        }
        return lista;
    }

    @Transactional(readOnly = true)
    public Playbook de(TipoDePlaybook tipo) {
        Optional<UUID> modelo = modeloDe(tipo);
        Optional<RecorridosCampana.Modelo> conversacion = modelo.flatMap(recorridos::modelo);
        boolean disponible = conversacion.map(RecorridosCampana.Modelo::formaValida).orElse(false);
        return new Playbook(tipo.name(), tipo.nombre(), disponible, modelo.orElse(null),
                disponible ? variables(conversacion.orElseThrow()) : List.of());
    }

    /** El playbook al que pertenece esta campaña modelo, si lo es. */
    @Transactional(readOnly = true)
    public Optional<Playbook> deLaCampana(UUID campanaId) {
        return jdbc.sql("select playbook from crm.campana where id = ? and playbook is not null").param(campanaId).query(String.class).optional()
                .flatMap(TipoDePlaybook::de).map(this::de);
    }

    /** El acceso con el que nace una campaña de este modelo: el que dice el tipo de su conversación. */
    @Transactional(readOnly = true)
    public CondicionesCampana.Acceso accesoDelModelo(UUID modeloId) {
        return recorridos.modelo(modeloId).map(m -> "PAGADO".equals(m.tipo())
                ? CondicionesCampana.Acceso.PAGO : CondicionesCampana.Acceso.GRATIS).orElse(CondicionesCampana.Acceso.GRATIS);
    }

    private Optional<UUID> modeloDe(TipoDePlaybook tipo) {
        return jdbc.sql("select id from crm.campana where playbook = ? and estado = 'ACTIVA'").param(tipo.name())
                .query(UUID.class).optional();
    }

    private static List<Variable> variables(RecorridosCampana.Modelo m) {
        Set<String> v = new LinkedHashSet<>(List.of("fecha", "ciudad", "lugar", "cupos", "frase"));
        if ("PAGADO".equals(m.tipo())) {
            v.add("precio");
            v.add("cobro");
        }
        Matcher marcador = MARCADOR.matcher(m.borrador().toString());
        Set<String> usados = new LinkedHashSet<>();
        while (marcador.find()) {
            usados.add(marcador.group(1));
        }
        for (String clave : List.of("como_llegar", "quien_dirige", "grupo", "enlace")) {
            if (usados.contains(clave)) {
                v.add(clave);
            }
        }
        return v.stream().map(c -> new Variable(c, ROTULOS.get(c))).toList();
    }
}
