package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Origen;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * El HTML tiene que tener lo que {@code registro.js} necesita para registrar (US3 esc. 4). Sin
 * esto, el HTML final se publica, la gente pulsa «Enviar» y no queda nadie en el CRM: el peor
 * fallo posible, porque es silencioso y ya está pagado en Meta.
 *
 * <p>El selector de sesión es opcional solo si la campaña tiene día: entonces el registro va a
 * ese día sin preguntar. Sin día y sin selector, nadie sabría a qué día inscribir.
 *
 * <p>Un solo hallazgo con la lista de lo que falta: es una sola corrección para diseño.
 */
@Component
public class DetectorFormulario implements DetectorIncongruencias {

    @Override
    public List<HallazgoPropuesto> detectar(LandingLeida landing, DatosEvento evento) {
        List<String> faltan = new ArrayList<>();
        if (!landing.tieneFormulario()) {
            faltan.add("form");
        }
        for (String campo : landing.camposFaltantes()) {
            if (!"session".equals(campo) || evento.diaDeLaCampana().isEmpty()) {
                faltan.add(campo);
            }
        }
        if (faltan.isEmpty()) {
            return List.of();
        }
        return List.of(new HallazgoPropuesto(Tipo.FORMULARIO_INCOMPLETO, Severidad.BLOQUEANTE, Origen.DETERMINISTA,
                "Formulario de registro", "Faltan: " + String.join(", ", faltan),
                sugerencia(faltan)));
    }

    private static String sugerencia(List<String> faltan) {
        List<String> partes = new ArrayList<>();
        if (faltan.contains("form")) {
            partes.add("un <form>");
        }
        faltan.stream().filter(c -> !"form".equals(c))
                .map(c -> "session".equals(c) ? "<select id=\"session\">" : "<input id=\"" + c + "\">")
                .forEach(partes::add);
        return "Añade " + String.join(", ", partes) + " al HTML";
    }
}
