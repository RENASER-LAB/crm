package com.renaser.crm.renaser_crm.campanas.flyer.aplicacion;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.RevisionFlyer.Encontrado;
import com.renaser.crm.renaser_crm.campanas.revision.DatosEvento;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** La revisión determinista del texto del flyer (specs/003, T025). */
class RevisionFlyerTest {

    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    /** Se anuncia el sábado 26 de setiembre de 2026, de 17:00 a 21:00, en el Auditorio Central. */
    private static final List<DatosEvento.Dia> SABADO = List.of(new DatosEvento.Dia(UUID.randomUUID(),
            LocalDate.of(2026, 9, 26), LocalTime.of(17, 0), LocalTime.of(21, 0), "Auditorio Central", null));
    private static final List<String> SEDES_DEL_CRM = List.of("Auditorio Central", "Hotel Libertador", "Sede", "Auditorio");

    /** Un contenido válido con el texto puesto en el pie, que es donde suelen colarse los datos. */
    private static ContenidoFlyer conPie(String pie) {
        return new ContenidoFlyer("SESIÓN PRIVADA", "Resuelves lo de todos", "y lo tuyo sigue esperando",
                "Una tarde para mirar tus prioridades con calma.", null, null, List.of("Un plan para 90 días"),
                "RESERVA TU LUGAR", pie, null);
    }

    private static List<Encontrado> revisar(String pie) {
        return RevisionFlyer.revisar(conPie(pie), SABADO, LIMA, SEDES_DEL_CRM);
    }

    private static List<String> tipos(String pie) {
        return revisar(pie).stream().map(e -> e.tipo() + " «" + e.fragmento() + "»").toList();
    }

    @Test
    @DisplayName("un texto limpio, o que repite lo correcto, no tiene hallazgos")
    void limpio() {
        assertThat(revisar(null)).isEmpty();
        assertThat(revisar("Te esperamos el sábado 26 a las 5:00 p. m.")).isEmpty();
        assertThat(revisar("En el Auditorio Central, de 17:00 a 21:00")).isEmpty();
        assertThat(revisar("Una sesión de 2 horas. Escríbenos por WhatsApp")).isEmpty();
    }

    @Test
    @DisplayName("fechas: fuera de lo anunciado, día de la semana, mes y año equivocados")
    void fechas() {
        assertThat(tipos("Te esperamos el domingo 27")).containsExactly("FECHA_FUERA_DEL_EVENTO «domingo 27»");
        assertThat(tipos("Nos vemos el viernes 26")).containsExactly("DIA_SEMANA_INCORRECTO «viernes 26»");
        assertThat(tipos("Hasta el 26 de octubre")).containsExactly("MES_INCORRECTO «26 de octubre»");
        assertThat(tipos("Sábado 26 de setiembre de 2025")).containsExactly("ANIO_INCORRECTO «Sábado 26 de setiembre de 2025»");
    }

    @Test
    @DisplayName("horas: lo que no es el inicio ni el fin se marca; sin a. m. o p. m. vale cualquiera de las dos")
    void horas() {
        assertThat(tipos("Empieza a las 7 pm")).containsExactly("HORA_DISTINTA «7 pm»");
        assertThat(tipos("Desde las 18:30")).containsExactly("HORA_DISTINTA «18:30»");
        assertThat(revisar("Puertas a las 5:00")).isEmpty();
        assertThat(revisar("Termina a las 9 p.m.")).isEmpty();
        Encontrado h = revisar("A las 10:00 a. m.").getFirst();
        assertThat(h.esperado()).isEqualTo("La sesión empieza a las 5:00 p. m.");
        assertThat(h.campo()).isEqualTo("pie");
    }

    @Test
    @DisplayName("sedes: cualquier sede del CRM que no sea la anunciada; las cortas o contenidas no cuentan")
    void sedes() {
        assertThat(tipos("En el Hotel Libertador")).containsExactly("SEDE_DISTINTA «Hotel Libertador»");
        assertThat(revisar("Sede de la sesión: Auditorio Central")).isEmpty();
        assertThat(revisar("El auditorio te espera")).isEmpty();
        assertThat(revisar("En el Hotel Libertador").getFirst().esperado()).isEqualTo("La sede es Auditorio Central");
    }

    @Test
    @DisplayName("contactos: teléfonos, enlaces, correos, @usuarios y QR; «90 días» o un año no son teléfonos")
    void contactos() {
        assertThat(tipos("Llama al 999 888 777")).containsExactly("CONTACTO_EN_IMAGEN «999 888 777»");
        assertThat(tipos("Informes: +51 954-123-456")).containsExactly("CONTACTO_EN_IMAGEN «+51 954-123-456»");
        assertThat(tipos("Más en www.renaser.pe")).containsExactly("CONTACTO_EN_IMAGEN «www.renaser.pe»");
        assertThat(tipos("Entra a renaser.pe/dirige")).containsExactly("CONTACTO_EN_IMAGEN «renaser.pe/dirige»");
        assertThat(tipos("Escribe a hola@renaser.pe")).containsExactly("CONTACTO_EN_IMAGEN «hola@renaser.pe»");
        assertThat(tipos("Síguenos en @renaser")).containsExactly("CONTACTO_EN_IMAGEN «@renaser»");
        assertThat(tipos("Escanea el QR")).containsExactly("CONTACTO_EN_IMAGEN «QR»");
        assertThat(revisar("Edición 2026, plan de 90 días")).isEmpty();
    }

    @Test
    @DisplayName("revisa todos los campos y dice en cuál está cada hallazgo")
    void todosLosCampos() {
        ContenidoFlyer c = new ContenidoFlyer("SESIÓN PRIVADA", "Llama al 999 888 777", "y lo tuyo sigue esperando",
                "Una tarde en el Hotel Libertador.", null, List.of("MENTE"), List.of("Un plan", "El domingo 27"),
                "RESERVA TU LUGAR", null, null);
        assertThat(RevisionFlyer.revisar(c, SABADO, LIMA, SEDES_DEL_CRM))
                .extracting(e -> e.campo() + ": " + e.tipo())
                .containsExactly("titular: CONTACTO_EN_IMAGEN", "bajada: SEDE_DISTINTA", "puntos[1]: FECHA_FUERA_DEL_EVENTO");
    }

    @Test
    @DisplayName("una campaña con varios días anunciados acepta cualquiera de ellos")
    void variosDias() {
        List<DatosEvento.Dia> dos = List.of(SABADO.getFirst(), new DatosEvento.Dia(UUID.randomUUID(),
                LocalDate.of(2026, 9, 25), LocalTime.of(19, 0), LocalTime.of(22, 0), "Auditorio Central", null));
        assertThat(RevisionFlyer.revisar(conPie("Viernes 25 a las 7:00 p. m. y sábado 26 a las 5 p. m."), dos, LIMA,
                SEDES_DEL_CRM)).isEmpty();
    }
}
