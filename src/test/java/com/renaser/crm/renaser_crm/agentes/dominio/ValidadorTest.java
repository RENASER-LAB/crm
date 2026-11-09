package com.renaser.crm.renaser_crm.agentes.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.renaser.crm.renaser_crm.agentes.dominio.Validador.Alcance;

/** Reglas puras del Validador (spec 028, regla 4). Sin Spring ni base. */
class ValidadorTest {

    private static final LocalDate DESDE = LocalDate.of(2026, 11, 2);
    private static final LocalDate HASTA = LocalDate.of(2026, 11, 8);

    private final Validador validador = new Validador();

    private static Alcance pago(BigDecimal... numeros) {
        return new Alcance("Paraíso Renaser", DESDE, HASTA, Acceso.PAGO, List.of(numeros));
    }

    private static Alcance gratis(BigDecimal... numeros) {
        return new Alcance("Paraíso Renaser", DESDE, HASTA, Acceso.GRATIS, List.of(numeros));
    }

    private static BigDecimal n(String v) {
        return new BigDecimal(v);
    }

    @Test
    @DisplayName("un texto con alcance, semana y cifras del contexto queda AUTOMATICO")
    void todoBien() {
        Validacion v = validador.validar(
                "En Paraíso Renaser, semana del 2 al 8 de noviembre, hubo 40 inscritos y ingresos de S/ 1 200.00.",
                pago(n("40"), n("1200.00")));
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.AUTOMATICO);
        assertThat(v.regla()).isEqualTo(Regla.OK);
    }

    @Test
    @DisplayName("una cifra inventada queda BLOQUEADO con CIFRA_NO_CALCULADA")
    void cifraInventada() {
        Validacion v = validador.validar("Paraíso Renaser esta semana tuvo 41 inscritos e ingresos.", pago(n("40")));
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.BLOQUEADO);
        assertThat(v.regla()).isEqualTo(Regla.CIFRA_NO_CALCULADA);
        assertThat(v.detalle()).contains("41");
    }

    @ParameterizedTest(name = "«{0}» existe como 12.5, 1200 o 12")
    @ValueSource(strings = {"hubo 12.5 %", "hubo 12.5%", "ingresos de S/ 1,200", "ingresos de S/ 1 200.00",
            "ingresos de S/ 1.200", "ingresos de S/1200", "conversión de 12%", "conversión de 12 %"})
    void toleraFormatos(String frase) {
        Validacion v = validador.validar("Paraíso Renaser, esta semana: " + frase + ".",
                pago(n("12.5"), n("1200.00")));
        assertThat(v.regla()).as(frase).isNotEqualTo(Regla.CIFRA_NO_CALCULADA);
    }

    @Test
    @DisplayName("ignora las fechas del período, el año del período y los números de lista")
    void ignoraFechasYListas() {
        String texto = """
                ## Lo que pasó
                Paraíso Renaser, del 2 al 8 de noviembre de 2026 (02/11 al 08/11, 2026-11-02).
                1. Hubo 40 inscritos.
                2) Los ingresos fueron buenos.
                - 3. Una acción.""";
        Validacion v = validador.validar(texto, pago(n("40")));
        assertThat(v.regla()).isEqualTo(Regla.OK);
    }

    @Test
    @DisplayName("una fecha fuera del período no se ignora: sus números cuentan como cifras")
    void fechaFueraDelPeriodo() {
        Validacion v = validador.validar("Paraíso Renaser, semana pasada, el 25 de octubre hubo ingresos.", pago(n("40")));
        assertThat(v.regla()).isEqualTo(Regla.CIFRA_NO_CALCULADA);
    }

    @Test
    @DisplayName("el desglose también cuenta: los números del contexto son todos los de las cifras y las filas")
    void numerosDelDesglose() {
        Validacion v = validador.validar("Paraíso Renaser, semana: el martes hubo 7 inscritos e ingresos.",
                pago(n("40"), n("7")));
        assertThat(v.regla()).isEqualTo(Regla.OK);
    }

    @Test
    @DisplayName("un número que es parte del nombre del alcance no es una cifra")
    void numeroEnElNombre() {
        Alcance a = new Alcance("Dirige tu Vida 2", DESDE, HASTA, Acceso.GRATIS, List.of(n("5")));
        assertThat(validador.validar("Dirige tu Vida 2: esta semana hubo 5 inscritos.", a).regla()).isEqualTo(Regla.OK);
    }

    @Test
    @DisplayName("redondeos razonables se aceptan: 12 % para 12.4")
    void redondeo() {
        assertThat(validador.validar("Paraíso Renaser, semana: conversión de 12 % e ingresos.", pago(n("12.4"))).regla())
                .isEqualTo(Regla.OK);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"Escribe al 987654321 para más.", "Llama al +51 987 654 321.", "Mira 987-654-321.",
            "Escríbele a rosa@ejemplo.com hoy."})
    @DisplayName("teléfonos y correos quedan BLOQUEADO con DATO_PERSONAL, y el detalle no los copia")
    void datoPersonal(String frase) {
        Validacion v = validador.validar("Paraíso Renaser, semana: " + frase, pago());
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.BLOQUEADO);
        assertThat(v.regla()).isEqualTo(Regla.DATO_PERSONAL);
        assertThat(v.detalle()).isNull();
    }

    @Test
    @DisplayName("un evento gratuito que habla de ingresos queda BLOQUEADO con INGRESOS_EN_GRATUITO")
    void ingresosEnGratuito() {
        Validacion v = validador.validar("Paraíso Renaser, semana: hubo 40 inscritos e ingresos de buen nivel.", gratis(n("40")));
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.BLOQUEADO);
        assertThat(v.regla()).isEqualTo(Regla.INGRESOS_EN_GRATUITO);
    }

    @Test
    @DisplayName("un evento gratuito que no habla de ingresos pasa; el símbolo de soles también cuenta como ingresos")
    void gratuitoSinIngresos() {
        assertThat(validador.validar("Paraíso Renaser, semana: hubo 40 inscritos.", gratis(n("40"))).regla())
                .isEqualTo(Regla.OK);
        assertThat(validador.validar("Paraíso Renaser, semana: costó S/ 40.", gratis(n("40"))).regla())
                .isEqualTo(Regla.INGRESOS_EN_GRATUITO);
    }

    @Test
    @DisplayName("pasar de 1200 caracteres pide REVISION con LARGO_EXCEDIDO")
    void largo() {
        String texto = "Paraíso Renaser, semana: ingresos. " + "a".repeat(Validador.LARGO_MAXIMO);
        Validacion v = validador.validar(texto, pago());
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.REVISION);
        assertThat(v.regla()).isEqualTo(Regla.LARGO_EXCEDIDO);
    }

    @Test
    @DisplayName("un texto de exactamente 1200 caracteres pasa")
    void largoExacto() {
        String base = "Paraíso Renaser, semana: ingresos. ";
        String texto = base + "a".repeat(Validador.LARGO_MAXIMO - base.length());
        assertThat(texto).hasSize(Validador.LARGO_MAXIMO);
        assertThat(validador.validar(texto, pago()).regla()).isEqualTo(Regla.OK);
    }

    @Test
    @DisplayName("si no nombra el alcance o la semana pide REVISION con FUERA_DE_ALCANCE")
    void fueraDeAlcance() {
        assertThat(validador.validar("Otro evento cualquiera, semana: ingresos.", pago()).regla())
                .isEqualTo(Regla.FUERA_DE_ALCANCE);
        assertThat(validador.validar("Paraíso Renaser tuvo ingresos.", pago()).regla())
                .isEqualTo(Regla.FUERA_DE_ALCANCE);
    }

    @Test
    @DisplayName("un evento de pago que no habla de ingresos pide REVISION con FALTA_INGRESOS")
    void faltaIngresos() {
        Validacion v = validador.validar("Paraíso Renaser, semana: hubo 40 inscritos.", pago(n("40")));
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.REVISION);
        assertThat(v.regla()).isEqualTo(Regla.FALTA_INGRESOS);
    }

    @Test
    @DisplayName("un texto vacío queda BLOQUEADO con TEXTO_VACIO")
    void vacio() {
        assertThat(validador.validar("  ", pago()).regla()).isEqualTo(Regla.TEXTO_VACIO);
        assertThat(validador.validar(null, pago()).regla()).isEqualTo(Regla.TEXTO_VACIO);
    }

    @Test
    @DisplayName("lo bloqueado gana sobre lo que pide revisión")
    void bloqueadoGana() {
        Validacion v = validador.validar("Otro evento: 99 inscritos.", pago(n("40")));
        assertThat(v.resultado()).isEqualTo(ResultadoValidacion.BLOQUEADO);
    }

    @Test
    @DisplayName("las transiciones de estado: la cola solo vuelve a PENDIENTE desde un estado final")
    void transiciones() {
        assertThat(EstadoTarea.PENDIENTE.puedePasarA(EstadoTarea.EN_CURSO)).isTrue();
        assertThat(EstadoTarea.EN_CURSO.puedePasarA(EstadoTarea.LISTA)).isTrue();
        assertThat(EstadoTarea.EN_CURSO.puedePasarA(EstadoTarea.PENDIENTE)).isFalse();
        assertThat(EstadoTarea.PENDIENTE.puedePasarA(EstadoTarea.LISTA)).isFalse();
        assertThat(EstadoTarea.LISTA.puedePasarA(EstadoTarea.PENDIENTE)).isTrue();
        assertThat(EstadoTarea.FALLIDA.sePuedeReintentar()).isTrue();
        assertThat(EstadoTarea.PAUSADA_POR_TOPE.sePuedeReintentar()).isTrue();
        assertThat(EstadoTarea.LISTA.sePuedeReintentar()).isFalse();
    }
}
