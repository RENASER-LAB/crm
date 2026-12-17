package com.renaser.crm.renaser_crm.conversationclient;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.conversationclient.TextoDeLugarYFechas.Tramo;
import com.renaser.crm.renaser_crm.shared.ports.Lugar;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 047, B5 / AC-05: el lugar y las fechas en palabras, en español de Perú y una sola vez. */
class TextoDeLugarYFechasTest {

    static final ZoneId LIMA = ZoneId.of("America/Lima");
    static final Lugar ONLINE = new Lugar("Online", null, null, null, null, "https://meet.ejemplo/abc");
    static final Lugar AUDITORIO = new Lugar("Auditorio Umacollo", "Av. Víctor Andrés Belaúnde 117", null, null, null);

    static Tramo dia(int dia, int mes, int hi, int hf) {
        return new Tramo(LocalDate.of(2026, mes, dia), LocalTime.of(hi, 0), LocalTime.of(hf, 0), null);
    }

    @Test
    @DisplayName("virtual, 2 días con el mismo horario: se juntan y no hay fechas ISO ni «Online»")
    void virtualDosDias() {
        String t = TextoDeLugarYFechas.armar(true, true, ONLINE, List.of(dia(10, 12, 19, 21), dia(11, 12, 19, 21)), LIMA);

        assertThat(t).isEqualTo("💻 Es virtual: el enlace se comparte en el grupo de WhatsApp. "
                + "📅 Jueves 10 y viernes 11 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).");
        assertThat(t).doesNotContain("2026-").doesNotContain("Online");
    }

    @Test
    @DisplayName("virtual, 1 día")
    void virtualUnDia() {
        assertThat(TextoDeLugarYFechas.armar(true, true, ONLINE, List.of(dia(10, 12, 19, 21)), LIMA))
                .isEqualTo("💻 Es virtual: el enlace se comparte en el grupo de WhatsApp. 📅 Jueves 10 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).");
    }

    @Test
    @DisplayName("virtual sin grupo de WhatsApp: no promete un grupo, el acceso se da por el chat")
    void virtualSinGrupo() {
        assertThat(TextoDeLugarYFechas.armar(true, false, ONLINE, List.of(dia(19, 12, 19, 21), dia(20, 12, 19, 21)), LIMA))
                .isEqualTo("💻 Es virtual: te damos el acceso por este WhatsApp. "
                        + "📅 Sábado 19 y domingo 20 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).")
                .doesNotContain("grupo");
    }

    @Test
    @DisplayName("presencial, 1 día: la sede y la dirección, y la fecha en palabras")
    void presencialUnDia() {
        assertThat(TextoDeLugarYFechas.armar(false, true, AUDITORIO, List.of(dia(10, 12, 19, 21)), LIMA))
                .isEqualTo("📍 Auditorio Umacollo, Av. Víctor Andrés Belaúnde 117. 📅 Jueves 10 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).");
    }

    @Test
    @DisplayName("presencial, 2 días")
    void presencialDosDias() {
        assertThat(TextoDeLugarYFechas.armar(false, true, AUDITORIO, List.of(dia(10, 12, 19, 21), dia(11, 12, 19, 21)), LIMA))
                .isEqualTo("📍 Auditorio Umacollo, Av. Víctor Andrés Belaúnde 117. 📅 Jueves 10 y viernes 11 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).");
    }

    @Test
    @DisplayName("horarios distintos no se juntan; la mañana va en a. m.; los meses distintos se dicen")
    void horariosYMesesDistintos() {
        String t = TextoDeLugarYFechas.armar(true, true, ONLINE, List.of(
                new Tramo(LocalDate.of(2026, 12, 31), LocalTime.of(9, 30), LocalTime.of(13, 0), null),
                new Tramo(LocalDate.of(2027, 1, 1), LocalTime.of(10, 0), LocalTime.of(12, 0), null)), LIMA);

        assertThat(t).isEqualTo("💻 Es virtual: el enlace se comparte en el grupo de WhatsApp. "
                + "📅 Jueves 31 de diciembre, de 9:30 a. m. a 1:00 p. m.; viernes 1 de enero, de 10:00 a. m. a 12:00 p. m. (hora Perú).");
    }

    @Test
    @DisplayName("tres días seguidos con el mismo horario, y presencial sin sede conocida no pone el pin")
    void tresDiasYSinSede() {
        String t = TextoDeLugarYFechas.armar(false, true, Lugar.VACIO,
                List.of(dia(10, 12, 19, 21), dia(11, 12, 19, 21), dia(12, 12, 19, 21)), LIMA);

        assertThat(t).isEqualTo("📅 Jueves 10, viernes 11 y sábado 12 de diciembre, de 7:00 a 9:00 p. m. (hora Perú).");
    }

    @Test
    @DisplayName("sin días no hay texto de fechas")
    void sinDias() {
        assertThat(TextoDeLugarYFechas.armar(true, true, ONLINE, List.of(), LIMA))
                .isEqualTo("💻 Es virtual: el enlace se comparte en el grupo de WhatsApp.");
    }
}
