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
        return new Resultado(true, t.toString(), citadas, "NINGUNO", "fake", null, 0, 0, BigDecimal.ZERO, null);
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
