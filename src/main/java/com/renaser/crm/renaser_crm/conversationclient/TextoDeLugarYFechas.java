package com.renaser.crm.renaser_crm.conversationclient;

import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * El «¿dónde y cuándo?» que el bot responde de un evento (spec 047, B5), en palabras y una sola vez, en español de Perú:
 * <ul>
 *   <li>virtual: «💻 Es virtual: el enlace se comparte en el grupo de WhatsApp. 📅 Jueves 10 y viernes 11 de diciembre, de
 *       7:00 a 9:00 p. m. (hora Perú).» Sin grupo de WhatsApp no se promete uno: «Es virtual: te damos el acceso por este
 *       WhatsApp.»</li>
 *   <li>presencial: «📍 Auditorio Umacollo, Av. Víctor Andrés Belaúnde 117. 📅 Jueves 10 de diciembre, de 7:00 a 9:00 p. m.
 *       (hora Perú).»</li>
 * </ul>
 * Los días con el mismo horario (y la misma sede, si cambia por día) se juntan; sin fechas ISO ni el lugar repetido.
 */
final class TextoDeLugarYFechas {

    private static final Locale PERU = Locale.forLanguageTag("es-PE");
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private static final String VIRTUAL = "💻 Es virtual: el enlace se comparte en el grupo de WhatsApp.";
    private static final String VIRTUAL_SIN_GRUPO = "💻 Es virtual: te damos el acceso por este WhatsApp.";

    /** Un día del evento; {@code lugarPropio} solo si ese día es en otra sede (nulo = la misma de todos). */
    record Tramo(LocalDate fecha, LocalTime inicio, LocalTime fin, String lugarPropio) {
    }

    private record Horario(LocalTime inicio, LocalTime fin, String lugar) {
    }

    private TextoDeLugarYFechas() {
    }

    /** @param conGrupo si el evento (o alguna de sus campañas) tiene su grupo de WhatsApp; solo cambia lo que dice de un virtual */
    static String armar(boolean virtual, boolean conGrupo, Lugar lugar, List<Tramo> dias, ZoneId zona) {
        List<String> partes = new ArrayList<>();
        if (virtual) {
            partes.add(conGrupo ? VIRTUAL : VIRTUAL_SIN_GRUPO);
        } else if (lugar != null && lugar.conocido()) {
            partes.add("📍 " + lugar.texto() + ".");
        }
        if (!dias.isEmpty()) {
            partes.add("📅 " + capitalizar(fechas(virtual, dias)) + (LIMA.equals(zona) ? " (hora Perú)." : "."));
        }
        return String.join(" ", partes);
    }

    private static String fechas(boolean virtual, List<Tramo> dias) {
        Map<Horario, List<LocalDate>> grupos = new LinkedHashMap<>();
        for (Tramo t : dias) {
            grupos.computeIfAbsent(new Horario(t.inicio(), t.fin(), virtual ? null : t.lugarPropio()), k -> new ArrayList<>())
                    .add(t.fecha());
        }
        return grupos.entrySet().stream().map(g -> diasEnPalabras(g.getValue()) + ", de " + horas(g.getKey().inicio(), g.getKey().fin())
                + (g.getKey().lugar() == null ? "" : ", en " + g.getKey().lugar())).collect(Collectors.joining("; "));
    }

    /** «jueves 10 y viernes 11 de diciembre»; con meses distintos, cada uno dice el suyo. */
    private static String diasEnPalabras(List<LocalDate> fechas) {
        List<String> trozos = new ArrayList<>();
        for (int i = 0; i < fechas.size(); i++) {
            LocalDate f = fechas.get(i);
            boolean ultimoDelMes = i == fechas.size() - 1 || !mismoMes(f, fechas.get(i + 1));
            trozos.add(f.getDayOfWeek().getDisplayName(TextStyle.FULL, PERU) + " " + f.getDayOfMonth()
                    + (ultimoDelMes ? " de " + f.getMonth().getDisplayName(TextStyle.FULL, PERU) : ""));
        }
        if (trozos.size() == 1) {
            return trozos.getFirst();
        }
        return String.join(", ", trozos.subList(0, trozos.size() - 1)) + " y " + trozos.getLast();
    }

    private static boolean mismoMes(LocalDate a, LocalDate b) {
        return a.getYear() == b.getYear() && a.getMonth() == b.getMonth();
    }

    /** «7:00 a 9:00 p. m.»; con distinta mitad del día, cada hora dice la suya: «9:30 a. m. a 1:00 p. m.». */
    private static String horas(LocalTime inicio, LocalTime fin) {
        boolean igual = Objects.equals(mitad(inicio), mitad(fin));
        return (igual ? reloj(inicio) : reloj(inicio) + " " + mitad(inicio)) + " a " + reloj(fin) + " " + mitad(fin);
    }

    private static String reloj(LocalTime h) {
        int hora = h.getHour() % 12 == 0 ? 12 : h.getHour() % 12;
        return hora + ":" + String.format("%02d", h.getMinute());
    }

    private static String mitad(LocalTime h) {
        return h.getHour() < 12 ? "a. m." : "p. m.";
    }

    private static String capitalizar(String texto) {
        return texto.isEmpty() ? texto : texto.substring(0, 1).toUpperCase(PERU) + texto.substring(1);
    }
}
