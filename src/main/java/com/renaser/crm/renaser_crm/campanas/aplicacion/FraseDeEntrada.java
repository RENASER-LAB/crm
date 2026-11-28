package com.renaser.crm.renaser_crm.campanas.aplicacion;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * La frase de entrada de una campaña o variante (R3, spec 037): es su {@code saludo_wa}, el texto
 * con el que la persona abre el chat. El bot la compara con el primer mensaje, sin mayúsculas ni
 * tildes ni espacios de más.
 *
 * <p>Dos reglas al guardar:
 * <ul>
 *   <li><b>Largo (bloquea).</b> Normalizada, tiene que tener al menos {@value #MINIMO} caracteres: una frase
 *       como «hola» activaría la ruta con cualquier saludo.</li>
 *   <li><b>Choque (solo avisa).</b> Si la frase de otra campaña o variante <b>activa</b> del mismo número
 *       es igual a esta o está contenida en ella (o al revés), el bot no sabría cuál elegir. Se devuelve
 *       un aviso y se guarda igual: la decisión es de quien edita. «Mismo número» = comparten alguna
 *       cuenta en {@code evento_numero}; un evento sin filas es del número principal.</li>
 * </ul>
 * Con SQL, porque cruza campañas, variantes y números de evento.
 */
@Component
public class FraseDeEntrada {

    public static final int MINIMO = 8;

    /** El «número» de los eventos que no tienen filas en {@code evento_numero}: el principal. */
    private static final UUID PRINCIPAL = new UUID(0L, 0L);

    private final JdbcClient jdbc;

    public FraseDeEntrada(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Minúsculas, sin tildes y con los espacios colapsados. */
    public static String normalizar(String frase) {
        if (frase == null) {
            return "";
        }
        String sinTildes = Normalizer.normalize(frase, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return sinTildes.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    /**
     * La frase efectiva: el {@code saludo_wa} si no está vacío; si no, el saludo por defecto que la consola muestra,
     * comparte (enlace y QR) y que el bot debe reconocer. <b>Debe coincidir con {@code saludoPorDefecto(nombre)}</b> de
     * {@code crm-ui/src/app/shared/whatsapp.ts}: {@code "Hola, quiero info de " + nombre.trim()}. El {@code nombre} es
     * siempre el de la <b>campaña</b>, también para sus variantes (la consola usa el de la campaña).
     */
    public static String efectiva(String saludoWa, String nombreCampana) {
        return com.renaser.crm.renaser_crm.campanas.FraseEfectiva.de(saludoWa, nombreCampana);
    }

    /** 400 si la frase normalizada tiene menos de {@value #MINIMO} caracteres. Vacía no se valida: es «sin frase». */
    public static void exigirLargo(String frase) {
        if (frase == null || frase.isBlank()) {
            return;
        }
        if (normalizar(frase).length() < MINIMO) {
            throw new IllegalArgumentException("La frase de entrada es muy corta: necesita al menos " + MINIMO
                    + " letras (sin contar espacios de más), o activaría la ruta con cualquier saludo");
        }
    }

    /**
     * Los avisos de choque de una frase ya guardada.
     *
     * @param campanaId la campaña que se guardó (o la de la variante que se guardó)
     * @param varianteId la variante que se guardó; {@code null} si se guardó la campaña
     */
    @Transactional(readOnly = true)
    public List<String> avisos(UUID campanaId, UUID varianteId, String frase) {
        var propia = jdbc.sql("select evento_id, nombre from crm.campana where id = :id").param("id", campanaId)
                .query((rs, i) -> new Object[] {rs.getObject("evento_id", UUID.class), rs.getString("nombre")})
                .optional().orElse(null);
        if (propia == null) {
            return List.of();
        }
        UUID evento = (UUID) propia[0];
        String mia = normalizar(efectiva(frase, (String) propia[1]));
        Map<UUID, Set<UUID>> numeros = new HashMap<>();
        Set<UUID> misNumeros = numerosDe(evento, numeros);

        List<String> avisos = new ArrayList<>();
        jdbc.sql("""
                        select c.nombre, c.saludo_wa, c.evento_id
                        from crm.campana c
                        where c.estado = 'ACTIVA' and c.playbook is null and c.id <> :propia
                        order by c.creado_en, c.id""")
                .param("propia", campanaId)
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    choque(mia, efectiva(rs.getString("saludo_wa"), rs.getString("nombre")),
                            rs.getObject("evento_id", UUID.class), misNumeros, numeros,
                            "la campaña «" + rs.getString("nombre") + "»", avisos);
                });
        jdbc.sql("""
                        select v.id, v.nombre, v.saludo_wa, c.nombre as campana, c.evento_id, v.campana_id
                        from crm.campana_variante v join crm.campana c on c.id = v.campana_id
                        where v.estado = 'ACTIVA' and c.estado = 'ACTIVA' and c.playbook is null
                        order by v.creado_en, v.id""")
                .query((org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    UUID suCampana = rs.getObject("campana_id", UUID.class);
                    if (id.equals(varianteId) || (varianteId == null && campanaId.equals(suCampana))) {
                        return;
                    }
                    choque(mia, efectiva(rs.getString("saludo_wa"), rs.getString("campana")),
                            rs.getObject("evento_id", UUID.class), misNumeros, numeros,
                            "la variante «" + rs.getString("nombre") + "» de la campaña «" + rs.getString("campana") + "»",
                            avisos);
                });
        return List.copyOf(avisos);
    }

    private void choque(String mia, String suya, UUID suEvento, Set<UUID> misNumeros, Map<UUID, Set<UUID>> numeros,
                        String quien, List<String> avisos) {
        String otra = normalizar(suya);
        if (otra.isEmpty() || !(otra.contains(mia) || mia.contains(otra))) {
            return;
        }
        Set<UUID> suyos = numerosDe(suEvento, numeros);
        if (java.util.Collections.disjoint(misNumeros, suyos)) {
            return;
        }
        avisos.add((otra.equals(mia) ? "Esta frase es igual a la de " : "Esta frase se parece a la de ") + quien
                + " en el mismo número («" + suya.strip() + "»). Si dos coinciden, el bot elige la más larga y, si empatan, "
                + "la campaña más reciente: conviene que sean distintas.");
    }

    private Set<UUID> numerosDe(UUID evento, Map<UUID, Set<UUID>> cache) {
        return cache.computeIfAbsent(evento, e -> {
            Set<UUID> cuentas = new HashSet<>(jdbc.sql("select cuenta_id from crm.evento_numero where evento_id = :e")
                    .param("e", e).query(UUID.class).list());
            if (cuentas.isEmpty()) {
                cuentas.add(PRINCIPAL);
            }
            return cuentas;
        });
    }
}
