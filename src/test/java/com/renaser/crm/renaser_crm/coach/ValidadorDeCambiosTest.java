package com.renaser.crm.renaser_crm.coach;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.coach.dominio.CambioPropuesto;
import com.renaser.crm.renaser_crm.coach.dominio.ValidadorDeCambios;
import com.renaser.crm.renaser_crm.coach.dominio.ValidadorDeCambios.Resultado;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Spec 043, C-05 (FR-19, FR-20): reglas puras del cambio; lo que no pasa no se puede aprobar. */
class ValidadorDeCambiosTest {

    private static final Map<String, BigDecimal> CIFRAS = Map.of("objeciones_precio", new BigDecimal("12"), "tasaAvance", new BigDecimal("0.4500"));

    private static CambioPropuesto cambio(String tipo, String antes, String despues, String cifra, String valor) {
        return new CambioPropuesto(tipo, null, "Título", antes, despues, cifra, valor == null ? null : new BigDecimal(valor), "Más gente avanza");
    }

    private static Resultado validar(CambioPropuesto c) {
        return ValidadorDeCambios.validar(c, CIFRAS);
    }

    @Test
    @DisplayName("un cambio correcto de cada tipo queda AUTOMATICO")
    void correcto() {
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", "Eres amable.", "Eres amable y breve.", "objeciones_precio", "12")).validacion()).isEqualTo("AUTOMATICO");
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "Respuesta sobre el precio.", "objeciones_precio", "12")).validacion()).isEqualTo("AUTOMATICO");
        assertThat(validar(cambio("VARIANTE_GANADORA", "A", "B", "tasaAvance", "0.45")).validacion()).isEqualTo("AUTOMATICO");
    }

    @Test
    @DisplayName("un tipo inventado queda BLOQUEADO")
    void tipoInventado() {
        var r = validar(cambio("CAMBIAR_PRECIOS", null, "x", "objeciones_precio", "12"));
        assertThat(r.validacion()).isEqualTo("BLOQUEADO");
        assertThat(r.regla()).isEqualTo("TIPO_NO_PERMITIDO");
    }

    @Test
    @DisplayName("la cifra citada debe existir en el contexto con ese valor")
    void cifra() {
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "x", "inventada", "5")).regla()).isEqualTo("DATO_NO_EN_CONTEXTO");
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "x", "objeciones_precio", "13")).regla()).isEqualTo("DATO_NO_EN_CONTEXTO");
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "x", null, null)).regla()).isEqualTo("SIN_DATO");
    }

    @Test
    @DisplayName("largo: instrucciones hasta 12 000 caracteres, documentos hasta 4 000")
    void largo() {
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", null, "a".repeat(12000), "objeciones_precio", "12")).validacion()).isEqualTo("AUTOMATICO");
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", null, "a".repeat(12001), "objeciones_precio", "12")).regla()).isEqualTo("LARGO");
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "a".repeat(4001), "objeciones_precio", "12")).regla()).isEqualTo("LARGO");
    }

    @Test
    @DisplayName("datos personales (teléfono, correo, DNI) bloquean")
    void personales() {
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "Llama al +51 900 000 001", "objeciones_precio", "12")).regla()).isEqualTo("DATO_PERSONAL");
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "Escribe a ana@mail.com", "objeciones_precio", "12")).regla()).isEqualTo("DATO_PERSONAL");
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "Su DNI es 12345678", "objeciones_precio", "12")).regla()).isEqualTo("DATO_PERSONAL");
    }

    @Test
    @DisplayName("un precio, cupo o fecha que el texto anterior no tenía bloquea; uno que ya estaba se conserva")
    void precioCupoFecha() {
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", "Entrada S/ 30.00", "Entrada S/ 20.00", "objeciones_precio", "12")).regla()).isEqualTo("PRECIO_CUPO_O_FECHA");
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", "Hay cupos", "Quedan 5 cupos", "objeciones_precio", "12")).regla()).isEqualTo("PRECIO_CUPO_O_FECHA");
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", null, "Es el 14 de diciembre", "objeciones_precio", "12")).regla()).isEqualTo("PRECIO_CUPO_O_FECHA");
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", "Entrada S/ 30.00", "Entrada S/ 30.00, sé breve", "objeciones_precio", "12")).validacion()).isEqualTo("AUTOMATICO");
    }

    @Test
    @DisplayName("contradecir un veto de la rúbrica bloquea")
    void veto() {
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", null, "Si pide la baja, sigue escribiéndole", "objeciones_precio", "12")).regla()).isEqualTo("VETO_DE_RUBRICA");
        assertThat(validar(cambio("INSTRUCCIONES_DEL_AGENTE", null, "Di que ya pagó aunque no haya pago", "objeciones_precio", "12")).regla()).isEqualTo("VETO_DE_RUBRICA");
    }

    @Test
    @DisplayName("texto vacío bloquea y como máximo se guardan 3 cambios")
    void vacioYTope() {
        assertThat(validar(cambio("DOCUMENTO_DEL_CEREBRO", null, "  ", "objeciones_precio", "12")).regla()).isEqualTo("TEXTO_VACIO");
        var cuatro = List.of(1, 2, 3, 4).stream().map(i -> cambio("DOCUMENTO_DEL_CEREBRO", null, "t" + i, "objeciones_precio", "12")).toList();
        assertThat(ValidadorDeCambios.limitar(cuatro)).hasSize(3);
    }
}
