package com.renaser.crm.renaser_crm.agentclient.fake;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeProyecto;

/**
 * El Analista de Proyecto de {@code dev}: arma un reporte corto con las mismas cifras que recibe, sin IA y sin red.
 * Dice que es de prueba, nombra el alcance y la semana, y no agrega ningún número que no esté en el contexto. El evento
 * gratuito no habla de ingresos.
 */
public class FakeAnalistaDeProyecto implements AnalistaDeProyecto {

    private static final Logger log = LoggerFactory.getLogger(FakeAnalistaDeProyecto.class);
    private static final DateTimeFormatter DIA_MES = DateTimeFormatter.ofPattern("dd/MM");

    @Override
    public Resultado analizar(Peticion p) {
        log.info("[FAKE ANALISTA] tarea={}", p.tareaId());
        Map<String, BigDecimal> c = p.cifras();
        List<String> citadas = new ArrayList<>();
        StringBuilder t = new StringBuilder();
        t.append("## Lo que pasó\n")
                .append("Reporte de prueba (IA apagada) de ").append(p.alcanceNombre()).append(", semana del ")
                .append(p.desde().format(DIA_MES)).append(" al ").append(p.hasta().format(DIA_MES)).append(".");
        agregar(t, citadas, c, "inscritos", " Inscritos: ");
        agregar(t, citadas, c, "interesados", " Interesados: ");
        agregar(t, citadas, c, "confirmados", " Confirmados: ");
        if (!"GRATIS".equals(p.acceso())) {
            agregar(t, citadas, c, "ingresosPen", " Ingresos: S/ ");
            agregar(t, citadas, c, "pagosPendientes", " Pagos pendientes: ");
        }
        t.append("\n\n## Lo que preocupa\nNada que reportar: este texto es solo para probar la pantalla.")
                .append("\n\n## Acción sugerida\nRevisar el reporte real cuando la IA esté encendida.");
        return new Resultado(true, t.toString(), citadas, "NINGUNO", "fake", null, 0, 0, BigDecimal.ZERO, null,
                propuestas(p));
    }

    /** Hasta {@code maxPropuestas}, una por tipo, con cifras reales del pedido y textos sin números (spec 032). */
    private static List<PropuestaIA> propuestas(Peticion p) {
        List<PropuestaIA> lista = new ArrayList<>();
        if (p.maxPropuestas() <= 0) {
            return lista;
        }
        Map<String, BigDecimal> c = p.cifras();
        String registros = primera(c, "registros", "inscritos");
        if (registros != null) {
            lista.add(new PropuestaIA("CUENTA_O_DIA", "Concentrar los anuncios en la cuenta y los días con más registros.",
                    registros, c.get(registros), registros, "Más registros por el mismo esfuerzo."));
        }
        String mensaje = primera(c, "conversionPct", "visitasLanding");
        if (mensaje != null) {
            lista.add(new PropuestaIA("MENSAJE_O_LANDING", "Probar un título distinto en la landing.",
                    mensaje, c.get(mensaje), registros != null ? registros : mensaje,
                    "Más visitantes terminan el registro."));
        }
        if (c.containsKey("interesados")) {
            lista.add(new PropuestaIA("RECUPERAR_INTERESADOS", "Escribirles de nuevo a los interesados que no se inscribieron.",
                    "interesados", c.get("interesados"), registros != null ? registros : "interesados",
                    "Algunos interesados terminan inscribiéndose."));
        }
        return lista.subList(0, Math.min(lista.size(), p.maxPropuestas()));
    }

    private static String primera(Map<String, BigDecimal> c, String... nombres) {
        for (String n : nombres) {
            if (c.containsKey(n)) {
                return n;
            }
        }
        return null;
    }

    private static void agregar(StringBuilder t, List<String> citadas, Map<String, BigDecimal> c, String clave,
                                String prefijo) {
        BigDecimal v = c.get(clave);
        if (v != null) {
            t.append(prefijo).append(v.stripTrailingZeros().toPlainString()).append('.');
            citadas.add(clave);
        }
    }
}
