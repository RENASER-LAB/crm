package com.renaser.crm.renaser_crm.seguimiento.aplicacion;

import com.renaser.crm.renaser_crm.seguimiento.dominio.Calificador;
import java.math.BigDecimal;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuración del Seguimiento, bajo {@code renaser.seguimiento} (spec 031).
 *
 * @param habilitado       apagado por defecto en producción hasta que haya sesión de IA y la plantilla en Meta; encendido en
 *                         {@code dev} y en las pruebas. Apagado, no hay rutas ni trabajos en segundo plano
 * @param pesos            los pesos del puntaje base (D-01); se cambian sin desplegar código
 * @param topPorMarca      a cuántos interesados por marca lee la IA cada día (D-06)
 * @param intervalo        cada cuánto mira el trabajo si hay una lectura pedida
 * @param mensajesPorLectura cuántos mensajes de la conversación se le dan a la IA
 * @param umbralConversion desde qué tasa de inscripción una cuenta o campaña «convierte bien»
 * @param muestraConversion cuántos interesados necesita esa cuenta o campaña para que su tasa cuente
 * @param cronCalificacion cuándo se recalcula el puntaje de todos (una vez al día); {@code -} lo apaga
 * @param cronLectura      cuándo la IA lee a los de mayor puntaje (diario, 5:00 de Lima); {@code -} lo apaga
 */
@ConfigurationProperties(prefix = "renaser.seguimiento")
public record SeguimientoProperties(@DefaultValue("false") boolean habilitado,
                                    @DefaultValue Pesos pesos,
                                    @DefaultValue("20") int topPorMarca,
                                    @DefaultValue("5s") Duration intervalo,
                                    @DefaultValue("30") int mensajesPorLectura,
                                    @DefaultValue("0.30") BigDecimal umbralConversion,
                                    @DefaultValue("5") int muestraConversion,
                                    @DefaultValue("0 30 4 * * *") String cronCalificacion,
                                    @DefaultValue("0 0 5 * * *") String cronLectura) {

    public SeguimientoProperties {
        if (topPorMarca < 1 || mensajesPorLectura < 1 || muestraConversion < 1 || umbralConversion.signum() < 0) {
            throw new IllegalArgumentException("renaser.seguimiento: top-por-marca, mensajes-por-lectura y muestra-conversion deben ser positivos");
        }
    }

    /** Los pesos de D-01 («intención primero») por defecto, en {@code renaser.seguimiento.pesos.*}. */
    public record Pesos(@DefaultValue("30") int respuestaSi, @DefaultValue("20") int etapaDia,
                        @DefaultValue("15") int escribioReciente, @DefaultValue("15") int asistioAntes,
                        @DefaultValue("10") int pagoPendiente, @DefaultValue("5") int pocosCupos,
                        @DefaultValue("5") int cuentaQueConvierte, @DefaultValue("48h") Duration ventanaReciente,
                        @DefaultValue("10") int cuposPocos) {

        public Calificador.Pesos dominio() {
            return new Calificador.Pesos(respuestaSi, etapaDia, escribioReciente, asistioAntes, pagoPendiente, pocosCupos,
                    cuentaQueConvierte, ventanaReciente, cuposPocos);
        }
    }

    public Calificador.Pesos pesosDeDominio() {
        return pesos.dominio();
    }
}
