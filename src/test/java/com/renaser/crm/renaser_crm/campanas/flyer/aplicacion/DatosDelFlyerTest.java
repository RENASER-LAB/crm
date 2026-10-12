package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Datos;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Etiqueta;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Falta;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.DatosDelFlyer.Fila;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las filas de fecha, hora y sede del flyer (specs/003, T013 y T032). */
class DatosDelFlyerTest {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    /** Jueves 24 de setiembre de 2026, 10:00 en Lima. */
    private static final Instant AHORA = Instant.parse("2026-09-24T15:00:00Z");

    private static DatosEvento.Dia dia(String fecha, String inicio, String sede) {
        return new DatosEvento.Dia(UUID.randomUUID(), LocalDate.parse(fecha), LocalTime.parse(inicio),
                LocalTime.parse(inicio).plusHours(4), sede, null);
    }

    private static Datos armar(List<DatosEvento.Dia> dias, List<UUID> anunciados) {
        return DatosDelFlyer.armar(dias, anunciados, LIMA, AHORA);
    }

    private static List<String> valores(Datos d) {
        return d.filas().stream().map(f -> f.etiqueta() + ": " + f.valor()).toList();
    }

    @Test
    @DisplayName("un día: fecha larga, solo la hora de inicio y la sede")
    void unDia() {
        Datos d = armar(List.of(dia("2026-09-26", "17:00", "Hotel Libertador")), null);
        assertThat(valores(d)).containsExactly("FECHA: sábado 26 de setiembre", "HORA: 5:00 p. m.", "SEDE: Hotel Libertador");
        assertThat(d.diasNoCaben()).isFalse();
        assertThat(d.faltan()).isEmpty();
        assertThat(d.campanaPasada()).isFalse();
    }

    @Test
    @DisplayName("dos días con la misma sede y hora: la fecha junta y la sede una vez")
    void dosDiasMismaSede() {
        Datos d = armar(List.of(dia("2026-09-26", "17:00", "Auditorio"), dia("2026-09-25", "17:00", "Auditorio")), null);
        assertThat(valores(d)).containsExactly("FECHA: viernes 25 y sábado 26 de setiembre", "HORA: 5:00 p. m.",
                "SEDE: Auditorio");
        assertThat(d.diasNoCaben()).isFalse();
        assertThat(d.dias()).extracting(DatosEvento.Dia::fecha)
                .containsExactly(LocalDate.parse("2026-09-25"), LocalDate.parse("2026-09-26"));
    }

    @Test
    @DisplayName("dos sedes: no caben, y la fila enseña las dos para que se vea por qué")
    void dosSedes() {
        Datos d = armar(List.of(dia("2026-09-25", "17:00", "Arequipa"), dia("2026-09-26", "17:00", "Cusco")), null);
        assertThat(d.diasNoCaben()).isTrue();
        assertThat(valores(d)).contains("SEDE: Arequipa y Cusco");
    }

    @Test
    @DisplayName("horas de inicio distintas: tampoco caben")
    void horasDistintas() {
        Datos d = armar(List.of(dia("2026-09-25", "19:00", "Auditorio"), dia("2026-09-26", "09:00", "Auditorio")), null);
        assertThat(d.diasNoCaben()).isTrue();
        assertThat(valores(d)).contains("HORA: 7:00 p. m. y 9:00 a. m.");
    }

    @Test
    @DisplayName("un día sin sede junto a otro con sede: no caben, la fila diría la sede de otro día")
    void unoSinSede() {
        Datos d = armar(List.of(dia("2026-09-25", "17:00", "Auditorio"), dia("2026-09-26", "17:00", null)), null);
        assertThat(d.diasNoCaben()).isTrue();
        assertThat(d.faltan()).isEmpty();
    }

    @Test
    @DisplayName("si la fila no cabe ni con la letra más pequeña, no caben")
    void demasiadoAncha() {
        List<DatosEvento.Dia> tres = List.of(dia("2026-09-25", "17:00", "Centro de Convenciones Cerro Juli"),
                dia("2026-09-26", "17:00", "Centro de Convenciones Cerro Juli"),
                dia("2026-09-27", "17:00", "Centro de Convenciones Cerro Juli"));
        Datos d = armar(tres, null);
        assertThat(d.diasNoCaben()).isTrue();
        assertThat(DatosDelFlyer.cabe(armar(List.of(tres.getFirst()), null).filas())).isTrue();
        // 80 × 22 px × 0,56 ≈ 986 px, más que los 928 de ancho útil; 70 caracteres (≈ 862 px) sí caben.
        assertThat(DatosDelFlyer.cabe(List.of(new Fila(Etiqueta.FECHA, "x".repeat(80))))).isFalse();
        assertThat(DatosDelFlyer.cabe(List.of(new Fila(Etiqueta.FECHA, "x".repeat(70))))).isTrue();
    }

    @Test
    @DisplayName("limitar los días: se anuncian solo esos; los que ya no son de la campaña no cuentan")
    void diasAnunciados() {
        DatosEvento.Dia vie = dia("2026-09-25", "19:00", "Auditorio");
        DatosEvento.Dia sab = dia("2026-09-26", "09:00", "Auditorio");
        Datos soloSabado = armar(List.of(vie, sab), List.of(sab.id()));
        assertThat(valores(soloSabado)).containsExactly("FECHA: sábado 26 de setiembre", "HORA: 9:00 a. m.", "SEDE: Auditorio");
        assertThat(soloSabado.diasNoCaben()).isFalse();

        Datos ajenos = armar(List.of(vie, sab), List.of(UUID.randomUUID()));
        assertThat(ajenos.dias()).hasSize(2);
    }

    @Test
    @DisplayName("sin días, o sin ninguno completo, dice exactamente qué falta (FR-004)")
    void faltan() {
        Datos vacia = armar(List.of(), null);
        assertThat(vacia.faltan()).containsExactly(Falta.FECHA, Falta.HORA_INICIO, Falta.SEDE);
        assertThat(vacia.filas()).isEmpty();

        Datos sinSede = armar(List.of(dia("2026-09-26", "17:00", "  ")), null);
        assertThat(sinSede.faltan()).containsExactly(Falta.SEDE);
        assertThat(valores(sinSede)).containsExactly("FECHA: sábado 26 de setiembre", "HORA: 5:00 p. m.");
    }

    @Test
    @DisplayName("campaña pasada: todos los días anunciados ya terminaron, en hora de Lima")
    void pasada() {
        assertThat(armar(List.of(dia("2026-09-23", "17:00", "Auditorio")), null).campanaPasada()).isTrue();
        // El 24 de 07:00 a 11:00: a las 10:00 todavía no terminó.
        assertThat(armar(List.of(dia("2026-09-24", "07:00", "Auditorio")), null).campanaPasada()).isFalse();
        assertThat(armar(List.of(dia("2026-09-23", "17:00", "Auditorio"), dia("2026-09-30", "17:00", "Auditorio")), null)
                .campanaPasada()).isFalse();
    }

    @Test
    @DisplayName("«todos» son los días que no han terminado; los elegidos a mano se respetan aunque hayan pasado (T032)")
    void diasPasados() {
        DatosEvento.Dia mie = dia("2026-09-23", "17:00", "Auditorio");
        DatosEvento.Dia sab = dia("2026-09-26", "17:00", "Auditorio");
        DatosEvento.Dia dom = dia("2026-09-27", "17:00", "Auditorio");

        Datos todos = armar(List.of(mie, sab, dom), null);
        assertThat(todos.dias()).containsExactly(sab, dom);
        assertThat(valores(todos)).contains("FECHA: sábado 26 y domingo 27 de setiembre");
        assertThat(todos.diasCampana()).containsExactly(mie, sab, dom);
        assertThat(todos.campanaPasada()).isFalse();

        Datos aMano = armar(List.of(mie, sab, dom), List.of(mie.id(), sab.id()));
        assertThat(aMano.dias()).containsExactly(mie, sab);

        DatosEvento.Dia lun = dia("2026-09-21", "17:00", "Auditorio");
        Datos pasada = armar(List.of(lun, mie), null);
        assertThat(pasada.dias()).containsExactly(lun, mie);
        assertThat(pasada.campanaPasada()).isTrue();
    }

    @Test
    @DisplayName("la huella cambia si cambia lo que se pinta, también la sede de un día")
    void huella() {
        DatosEvento.Dia d = dia("2026-09-26", "17:00", "Auditorio");
        String antes = armar(List.of(d), null).huella();
        assertThat(armar(List.of(d), null).huella()).isEqualTo(antes);

        DatosEvento.Dia otraSede = new DatosEvento.Dia(d.id(), d.fecha(), d.inicio(), d.fin(), "Hotel", null);
        assertThat(armar(List.of(otraSede), null).huella()).isNotEqualTo(antes);
        DatosEvento.Dia otraHora = new DatosEvento.Dia(d.id(), d.fecha(), LocalTime.of(18, 0), d.fin(), "Auditorio", null);
        assertThat(armar(List.of(otraHora), null).huella()).isNotEqualTo(antes);
    }

    @Test
    @DisplayName("la huella de la imagen (T057, R16): cambia con el programa, el ponente, el rol, los cupos o la modalidad")
    void huellaDeLaImagen() {
        DatosEvento.Dia d = dia("2026-09-26", "17:00", "Auditorio");
        Datos datos = DatosDelFlyer.armar(List.of(d), null, LIMA, AHORA, "Sistema de Alto Rendimiento");
        Flyer flyer = new Flyer(UUID.randomUUID(), AHORA);
        String antes = DatosDelFlyer.huellaDeLaImagen(datos, flyer);
        assertThat(DatosDelFlyer.huellaDeLaImagen(datos, flyer)).isEqualTo(antes);
        assertThat(datos.programa()).isEqualTo("Sistema de Alto Rendimiento");

        Datos otroPrograma = DatosDelFlyer.armar(List.of(d), null, LIMA, AHORA, "Otro programa");
        assertThat(DatosDelFlyer.huellaDeLaImagen(otroPrograma, flyer)).isNotEqualTo(antes);

        flyer.cambiarPonente("Ana Torres", AHORA);
        String conPonente = DatosDelFlyer.huellaDeLaImagen(datos, flyer);
        assertThat(conPonente).isNotEqualTo(antes);
        flyer.cambiarDetalles(null, 30, null, AHORA);
        String conCupos = DatosDelFlyer.huellaDeLaImagen(datos, flyer);
        assertThat(conCupos).isNotEqualTo(conPonente);
        flyer.cambiarDetalles(null, 30, Flyer.Modalidad.VIRTUAL, AHORA);
        assertThat(DatosDelFlyer.huellaDeLaImagen(datos, flyer)).isNotEqualTo(conCupos);
        // Sin flyer todavía, solo cuentan los datos y el programa.
        assertThat(DatosDelFlyer.huellaDeLaImagen(datos, null)).isNotBlank();
    }
}
