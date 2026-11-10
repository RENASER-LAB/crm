package com.renaser.crm.renaser_crm.seguimiento.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento.AjustePropuesto;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento.Contexto;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento.EtiquetaPropuesta;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento.Modalidad;
import com.renaser.crm.renaser_crm.seguimiento.dominio.ValidadorDeSeguimiento.Propuesta;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Reglas puras del Validador del Seguimiento (spec 031: FR-006, FR-009, D-04, D-05, SC-003). */
class ValidadorDeSeguimientoTest {

    private static final UUID OTRO = UUID.fromString("0192b000-0000-7000-8000-000000000001");
    private static final List<String> DICHO = List.of("Hola, ya pagué por Yape ayer", "No me escriban más por favor",
            "¿Cuánto cuesta y dónde es?");

    private final ValidadorDeSeguimiento validador = new ValidadorDeSeguimiento();

    private static Contexto contexto(boolean pagoPendiente, boolean ventana, boolean plantilla) {
        return new Contexto("Ana", pagoPendiente, ventana, plantilla, DICHO, Set.of(OTRO));
    }

    private static Propuesta propuesta(List<EtiquetaPropuesta> etiquetas, AjustePropuesto ajuste, String borrador) {
        return new Propuesta(etiquetas, ajuste, borrador, null);
    }

    @Test
    @DisplayName("SC-003: una etiqueta sin frase real de la conversación se rechaza")
    void etiquetaSinFraseReal() {
        var r = validador.revisar(propuesta(List.of(new EtiquetaPropuesta("duda_precio", "esto no lo dijo nadie"),
                new EtiquetaPropuesta("pide_fecha_o_lugar", "dónde es")), null, "Hola Ana, ¿te cuento?"), contexto(false, true, true));
        assertThat(r.etiquetas()).extracting(ValidadorDeSeguimiento.EtiquetaValida::etiqueta)
                .containsExactly(Etiqueta.PIDE_FECHA_O_LUGAR);
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.ETIQUETA_SIN_FRASE_REAL);
        assertThat(r.resultado()).isEqualTo(ResultadoValidacion.REVISION);
    }

    @Test
    @DisplayName("una etiqueta fuera del conjunto cerrado se descarta")
    void etiquetaInventada() {
        var r = validador.revisar(propuesta(List.of(new EtiquetaPropuesta("quiere_un_helado", "cuánto cuesta")), null, "Hola"),
                contexto(false, true, true));
        assertThat(r.etiquetas()).isEmpty();
    }

    @Test
    @DisplayName("la frase se reconoce sin importar mayúsculas ni tildes")
    void fraseSinTildes() {
        assertThat(ValidadorDeSeguimiento.fraseReal("CUANTO CUESTA", DICHO)).isTrue();
        assertThat(ValidadorDeSeguimiento.fraseReal("ya pague por yape", DICHO)).isTrue();
        assertThat(ValidadorDeSeguimiento.fraseReal("no", DICHO)).isFalse();
    }

    @Test
    @DisplayName("el ajuste dentro de ±10, con motivo y frase real, se aplica")
    void ajusteValido() {
        var r = validador.revisar(propuesta(List.of(), new AjustePropuesto(8, "Pregunta cuánto cuesta", "cuánto cuesta"), "Hola"),
                contexto(false, true, true));
        assertThat(r.ajuste()).isEqualTo(8);
        assertThat(r.motivoAjuste()).isEqualTo("Pregunta cuánto cuesta");
    }

    @Test
    @DisplayName("un ajuste que pasa el tope no se aplica")
    void ajusteFueraDeTope() {
        var r = validador.revisar(propuesta(List.of(), new AjustePropuesto(11, "mucho interés", "cuánto cuesta"), "Hola"),
                contexto(false, true, true));
        assertThat(r.ajuste()).isZero();
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.AJUSTE_FUERA_DE_TOPE);
        var neg = validador.revisar(propuesta(List.of(), new AjustePropuesto(-11, "poco interés", "cuánto cuesta"), "Hola"),
                contexto(false, true, true));
        assertThat(neg.ajuste()).isZero();
    }

    @Test
    @DisplayName("un ajuste sin frase real o sin motivo no se aplica")
    void ajusteSinFrase() {
        var sinFrase = validador.revisar(propuesta(List.of(), new AjustePropuesto(5, "interés", "frase inventada"), "Hola"),
                contexto(false, true, true));
        assertThat(sinFrase.ajuste()).isZero();
        assertThat(sinFrase.regla()).isEqualTo(ReglaDeSeguimiento.AJUSTE_SIN_FRASE_REAL);
        var sinMotivo = validador.revisar(propuesta(List.of(), new AjustePropuesto(5, " ", "cuánto cuesta"), "Hola"),
                contexto(false, true, true));
        assertThat(sinMotivo.ajuste()).isZero();
    }

    @Test
    @DisplayName("D-04: «no me escriban» bloquea el caso, sin borrador ni ajuste")
    void noContacto() {
        var r = validador.revisar(new Propuesta(List.of(new EtiquetaPropuesta("pidio_no_contacto", "no me escriban más")),
                new AjustePropuesto(5, "x", "cuánto cuesta"), "Hola Ana, ¿te cuento?", null), contexto(false, true, true));
        assertThat(r.bloqueado()).isTrue();
        assertThat(r.borrador()).isNull();
        assertThat(r.ajuste()).isZero();
        assertThat(r.resultado()).isEqualTo(ResultadoValidacion.BLOQUEADO);
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.NO_CONTACTO);
    }

    @Test
    @DisplayName("D-04: «ya pagué» con el pago pendiente: texto amable fijo, sin oferta, y verificar pago")
    void yaPago() {
        var r = validador.revisar(new Propuesta(List.of(new EtiquetaPropuesta("dice_que_ya_pago", "ya pagué por Yape")),
                null, "Hola Ana, inscríbete ya con S/ 30.00 y un descuento", null), contexto(true, true, true));
        assertThat(r.verificarPago()).isTrue();
        assertThat(r.borrador()).isEqualTo("¡Gracias, Ana! Estamos validando tu pago y te confirmamos apenas se refleje.");
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.YA_PAGO_SIN_OFERTA);
        assertThat(r.bloqueado()).isFalse();
    }

    @Test
    @DisplayName("«ya pagué» pasadas las 24 h: no se envía nada, sin borrador ni plantilla, y queda verificar pago")
    void yaPagoFueraDeVentana() {
        var r = validador.revisar(new Propuesta(List.of(new EtiquetaPropuesta("dice_que_ya_pago", "ya pagué por Yape")),
                null, "Hola Ana, inscríbete ya", null), contexto(true, false, true));
        assertThat(r.verificarPago()).isTrue();
        assertThat(r.borrador()).isNull();
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.YA_PAGO_FUERA_DE_VENTANA);
        assertThat(r.bloqueado()).isFalse();
    }

    @Test
    @DisplayName("«ya pagué» con el texto fijo de la IA pasa sin corregir")
    void yaPagoConTextoFijo() {
        var r = validador.revisar(new Propuesta(List.of(new EtiquetaPropuesta("dice_que_ya_pago", "ya pagué por Yape")),
                null, ValidadorDeSeguimiento.textoYaPago("Ana"), null), contexto(true, true, true));
        assertThat(r.verificarPago()).isTrue();
        assertThat(r.resultado()).isEqualTo(ResultadoValidacion.AUTOMATICO);
    }

    @Test
    @DisplayName("«ya pagué» sin pago pendiente en el CRM: no se marca verificar pago")
    void yaPagoSinPendiente() {
        var r = validador.revisar(new Propuesta(List.of(new EtiquetaPropuesta("dice_que_ya_pago", "ya pagué por Yape")),
                null, "Hola Ana, ¿cómo te ayudo?", null), contexto(false, true, true));
        assertThat(r.verificarPago()).isFalse();
        assertThat(r.borrador()).isEqualTo("Hola Ana, ¿cómo te ayudo?");
    }

    @Test
    @DisplayName("D-04: otro evento solo si es de la misma marca y no se ofreció antes")
    void otroEvento() {
        var ok = validador.revisar(new Propuesta(List.of(), null, "Hola Ana, mira este otro evento", OTRO), contexto(false, true, true));
        assertThat(ok.eventoOfrecidoId()).isEqualTo(OTRO);
        assertThat(ok.borrador()).isNotNull();
        var ajeno = validador.revisar(new Propuesta(List.of(), null, "Hola Ana, mira este otro evento", UUID.randomUUID()),
                contexto(false, true, true));
        assertThat(ajeno.borrador()).isNull();
        assertThat(ajeno.regla()).isEqualTo(ReglaDeSeguimiento.EVENTO_NO_PERMITIDO);
    }

    @Test
    @DisplayName("D-05: dentro de las 24 h sale texto libre; fuera, la plantilla aprobada")
    void ventana() {
        var dentro = validador.revisar(propuesta(List.of(), null, "Hola Ana"), contexto(false, true, false));
        assertThat(dentro.modalidad()).isEqualTo(Modalidad.TEXTO);
        assertThat(dentro.borrador()).isNotNull();
        var fuera = validador.revisar(propuesta(List.of(), null, "Hola Ana"), contexto(false, false, true));
        assertThat(fuera.modalidad()).isEqualTo(Modalidad.PLANTILLA);
        assertThat(fuera.borrador()).isNotNull();
    }

    @Test
    @DisplayName("D-05: fuera de las 24 h sin plantilla aprobada no se propone escribir")
    void sinPlantilla() {
        var r = validador.revisar(propuesta(List.of(), null, "Hola Ana"), contexto(false, false, false));
        assertThat(r.borrador()).isNull();
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.SIN_PLANTILLA_APROBADA);
    }

    @Test
    @DisplayName("un borrador con teléfono, con correo o demasiado largo se descarta")
    void borradorInvalido() {
        assertThat(validador.revisar(propuesta(List.of(), null, "Escríbenos al 987654321"), contexto(false, true, true)).borrador()).isNull();
        assertThat(validador.revisar(propuesta(List.of(), null, "Escribe a ana@correo.com"), contexto(false, true, true)).borrador()).isNull();
        assertThat(validador.revisar(propuesta(List.of(), null, "a".repeat(1001)), contexto(false, true, true)).borrador()).isNull();
        assertThat(validador.revisar(propuesta(List.of(), null, "Nos vemos el 15 de noviembre"), contexto(false, true, true)).borrador()).isNotNull();
    }

    @Test
    @DisplayName("molesto, quiere hablar con una persona o problema con el pago piden revisión de una persona")
    void requierePersona() {
        var r = validador.revisar(propuesta(List.of(new EtiquetaPropuesta("molesto", "no me escriban más")), null, "Hola Ana"),
                contexto(false, true, true));
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.REQUIERE_PERSONA);
        assertThat(r.bloqueado()).isFalse();
    }

    @Test
    @DisplayName("sin nada raro el resultado es AUTOMATICO con la regla OK")
    void limpio() {
        var r = validador.revisar(propuesta(List.of(new EtiquetaPropuesta("duda_precio", "cuánto cuesta")), null, "Hola Ana, ¿te cuento?"),
                contexto(false, true, true));
        assertThat(r.resultado()).isEqualTo(ResultadoValidacion.AUTOMATICO);
        assertThat(r.regla()).isEqualTo(ReglaDeSeguimiento.OK);
    }
}
