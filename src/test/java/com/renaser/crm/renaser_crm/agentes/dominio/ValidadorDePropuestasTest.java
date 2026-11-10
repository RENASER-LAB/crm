package com.renaser.crm.renaser_crm.agentes.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.agentes.dominio.ValidadorDePropuestas.Borrador;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Las reglas del Validador para propuestas de mejora (spec 032, FR-005, SC-002): puras, sin Spring. */
class ValidadorDePropuestasTest {

    private static final Map<String, BigDecimal> CIFRAS = Map.of(
            "inscritos", BigDecimal.valueOf(12), "interesados", BigDecimal.valueOf(40),
            "visitasLanding", BigDecimal.valueOf(120), "registros", BigDecimal.valueOf(15),
            "conversionPct", new BigDecimal("30.0"));
    private static final Validador.Alcance ALCANCE = new Validador.Alcance("Escuela Renaser",
            LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 8), Acceso.GRATIS, CIFRAS.values());
    private static final CriteriosDeEvidencia CRITERIOS = CriteriosDeEvidencia.POR_DEFECTO;

    private final ValidadorDePropuestas validador = new ValidadorDePropuestas();

    private ValidadorDePropuestas.Dictamen validar(Borrador b, Map<String, BigDecimal> cifras) {
        return validador.validar(b, cifras, ALCANCE, CRITERIOS);
    }

    private static Borrador buena() {
        return new Borrador("MENSAJE_O_LANDING", "Probar otro título en la landing para mejorar el registro.",
                "inscritos", BigDecimal.valueOf(12), "inscritos", "Más personas terminan el registro.");
    }

    @Test
    @DisplayName("una propuesta con dato real, tipo permitido y muestra suficiente pasa")
    void pasa() {
        var d = validar(buena(), CIFRAS);
        assertThat(d.validacion().regla()).isEqualTo(Regla.OK);
        assertThat(d.validacion().resultado()).isEqualTo(ResultadoValidacion.AUTOMATICO);
        assertThat(d.pocaEvidencia()).isFalse();
    }

    @Test
    @DisplayName("SC-002: sin dato queda BLOQUEADA")
    void sinDato() {
        var b = new Borrador("MENSAJE_O_LANDING", "Probar otro título.", null, null, null, "Más registros.");
        assertThat(validar(b, CIFRAS).validacion().regla()).isEqualTo(Regla.SIN_DATO);
        assertThat(validar(b, CIFRAS).validacion().resultado()).isEqualTo(ResultadoValidacion.BLOQUEADO);
    }

    @Test
    @DisplayName("SC-002: una cifra que no está en el contexto, o con otro valor, queda BLOQUEADA")
    void datoQueNoEstaEnElContexto() {
        var inventada = new Borrador("MENSAJE_O_LANDING", "Probar otro título.", "ventas", BigDecimal.TEN, null, "Más registros.");
        var otroValor = new Borrador("MENSAJE_O_LANDING", "Probar otro título.", "inscritos", BigDecimal.valueOf(99), null,
                "Más registros.");
        assertThat(validar(inventada, CIFRAS).validacion().regla()).isEqualTo(Regla.DATO_NO_EN_CONTEXTO);
        assertThat(validar(otroValor, CIFRAS).validacion().regla()).isEqualTo(Regla.DATO_NO_EN_CONTEXTO);
    }

    @Test
    @DisplayName("una cifra objetivo que no existe queda BLOQUEADA")
    void objetivoInexistente() {
        var b = new Borrador("MENSAJE_O_LANDING", "Probar otro título.", "inscritos", BigDecimal.valueOf(12), "ventas",
                "Más registros.");
        assertThat(validar(b, CIFRAS).validacion().regla()).isEqualTo(Regla.DATO_NO_EN_CONTEXTO);
    }

    @Test
    @DisplayName("D-02: un tipo fuera del conjunto (precio, cupos) queda BLOQUEADO")
    void tipoNoPermitido() {
        for (String tipo : new String[] {"PRECIO", "CUPOS", "", null, "cuenta_o_dia"}) {
            var b = new Borrador(tipo, "Cambiar algo.", "inscritos", BigDecimal.valueOf(12), null, "Más registros.");
            assertThat(validar(b, CIFRAS).validacion().regla()).as("tipo %s", tipo).isEqualTo(Regla.TIPO_NO_PERMITIDO);
        }
    }

    @Test
    @DisplayName("un número inventado en el texto queda BLOQUEADO; uno del contexto no")
    void numeroEnElTexto() {
        var inventado = new Borrador("MENSAJE_O_LANDING", "Llegar a 5000 registros.", "inscritos", BigDecimal.valueOf(12),
                null, "Más registros.");
        var delContexto = new Borrador("MENSAJE_O_LANDING", "Subir de 12 inscritos con otro título.", "inscritos",
                BigDecimal.valueOf(12), null, "Más registros.");
        assertThat(validar(inventado, CIFRAS).validacion().regla()).isEqualTo(Regla.CIFRA_NO_CALCULADA);
        assertThat(validar(delContexto, CIFRAS).validacion().regla()).isEqualTo(Regla.OK);
    }

    @Test
    @DisplayName("un teléfono o un correo bloquean y no se copian al detalle")
    void datoPersonal() {
        var b = new Borrador("RECUPERAR_INTERESADOS", "Escribir al 987654321 o a ana@correo.pe.", "interesados",
                BigDecimal.valueOf(40), null, "Más registros.");
        var d = validar(b, CIFRAS).validacion();
        assertThat(d.regla()).isEqualTo(Regla.DATO_PERSONAL);
        assertThat(String.valueOf(d.detalle())).doesNotContain("987654321").doesNotContain("ana@");
    }

    @Test
    @DisplayName("D-03: con menos de 30 visitas y menos de 10 registros es «poca evidencia» (revisión)")
    void pocaEvidencia() {
        var poca = Map.of("inscritos", BigDecimal.valueOf(12), "visitasLanding", BigDecimal.valueOf(29),
                "registros", BigDecimal.valueOf(9));
        var d = validar(buena(), poca);
        assertThat(d.pocaEvidencia()).isTrue();
        assertThat(d.validacion().regla()).isEqualTo(Regla.POCA_EVIDENCIA);
        assertThat(d.validacion().resultado()).isEqualTo(ResultadoValidacion.REVISION);
    }

    @Test
    @DisplayName("D-03: 30 visitas bastan, y 10 registros bastan")
    void muestraMinima() {
        var visitas = Map.of("inscritos", BigDecimal.valueOf(12), "visitasLanding", BigDecimal.valueOf(30));
        var registros = Map.of("inscritos", BigDecimal.valueOf(12), "registros", BigDecimal.valueOf(10));
        assertThat(validar(buena(), visitas).pocaEvidencia()).isFalse();
        assertThat(validar(buena(), registros).pocaEvidencia()).isFalse();
    }

    @Test
    @DisplayName("FR-005: lo que implica gastar, publicar o cambiar precios queda en REVISIÓN")
    void implicaAccion() {
        for (String texto : List.of("Gastar más en anuncios.", "Publicar una variante nueva.", "Bajar el precio de la entrada.")) {
            var b = new Borrador("CUENTA_O_DIA", texto, "inscritos", BigDecimal.valueOf(12), null, "Más registros.");
            var d = validar(b, CIFRAS).validacion();
            assertThat(d.regla()).as(texto).isEqualTo(Regla.IMPLICA_ACCION_DE_PERSONA);
            assertThat(d.resultado()).isEqualTo(ResultadoValidacion.REVISION);
        }
    }
}
