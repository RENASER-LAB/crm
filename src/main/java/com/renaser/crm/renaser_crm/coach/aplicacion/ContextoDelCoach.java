package com.renaser.crm.renaser_crm.coach.aplicacion;

import com.renaser.crm.renaser_crm.shared.ports.RedactorDelInforme.ExperimentoDelContexto;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Todo lo que el modelo puede citar del informe, armado por el CRM y sin datos personales; {@code json} es su forma canónica (para la huella). */
record ContextoDelCoach(String marcaNombre, Map<String, BigDecimal> cifras, List<String> objeciones, List<String> motivosDePase,
                        List<ExperimentoDelContexto> experimentos, String instrucciones, Integer instruccionesVersion, List<String> resultadosPrevios,
                        List<com.renaser.crm.renaser_crm.shared.ports.DocumentosDelAgente.Doc> documentos, String json) {
}
