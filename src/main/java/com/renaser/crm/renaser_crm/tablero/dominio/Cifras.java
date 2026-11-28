package com.renaser.crm.renaser_crm.tablero.dominio;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Las cifras del tablero de una campaña o de un anuncio (spec 043, FR-28 y FR-29), con <b>una sola definición por cifra</b> (Q-D1 a Q-D3) y puras:
 * reciben los leads y los hechos como conjuntos de teléfonos y cuentan <b>personas</b>, no filas. Quien no es lead no cuenta aunque tenga el hecho.
 * Leads: gente que llegó por la campaña (se registró en la landing o escribió con el enlace). Respuesta: leads que contestaron. Calientes: temperatura
 * CALIENTE. VIP: pagó la entrada de pago. Confirmados: confirmado o más. Asistentes: pasó por la puerta. Citas: cita agendada o realizada. Ventas
 * (A-06): orden pagada o etapa Cliente, y quien tiene las dos cuenta una sola vez; los ingresos son los de las órdenes pagadas.
 */
public record Cifras(int leads, int respuesta, double respuestaPct, int calientes, int vip, int confirmados, int asistentes, int citas, int ventas,
                     BigDecimal ingresos) {

    /** Los conjuntos de teléfonos de cada hecho (de toda la campaña); {@code ingresosPorTelefono} suma las órdenes pagadas de cada persona. */
    public record Hechos(Set<String> respondieron, Set<String> calientes, Set<String> vip, Set<String> confirmados, Set<String> asistentes,
                         Set<String> citas, Set<String> clientes, Map<String, BigDecimal> ingresosPorTelefono) {
    }

    public static Cifras de(Collection<String> leads, Hechos h) {
        Set<String> unicos = new HashSet<>(leads);
        int respuesta = contar(unicos, h.respondieron());
        BigDecimal ingresos = unicos.stream().map(t -> h.ingresosPorTelefono().getOrDefault(t, BigDecimal.ZERO)).reduce(BigDecimal.ZERO, BigDecimal::add);
        double pct = unicos.isEmpty() ? 0 : Math.round(respuesta * 1000.0 / unicos.size()) / 10.0;
        return new Cifras(unicos.size(), respuesta, pct, contar(unicos, h.calientes()), contar(unicos, h.vip()), contar(unicos, h.confirmados()),
                contar(unicos, h.asistentes()), contar(unicos, h.citas()), contarUnion(unicos, h.vip(), h.clientes()), ingresos);
    }

    /** Personas que están en alguno de los dos hechos, contadas una vez. */
    private static int contarUnion(Set<String> leads, Set<String> uno, Set<String> otro) {
        int n = 0;
        for (String t : leads) if (uno.contains(t) || otro.contains(t)) n++;
        return n;
    }

    private static int contar(Set<String> leads, Set<String> hecho) {
        int n = 0;
        for (String t : leads) if (hecho.contains(t)) n++;
        return n;
    }
}
