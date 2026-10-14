package com.renaser.crm.renaser_crm.campanas.revision;

import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Origen;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Severidad;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo.Tipo;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * El HTML tiene que tener lo que {@code registro.js} necesita para registrar (US3 esc. 4). Sin
 * esto, el HTML final se publica, la gente pulsa «Enviar» y no queda nadie en el CRM: el peor
 * fallo posible, porque es silencioso y ya está pagado en Meta. Por eso este hallazgo no se puede
 * descartar ({@code Hallazgo#descartar}).
 *
 * <p>Los campos los encuentra {@link DetectorCampos} por lo que son, no por un id fijo. Hacen falta
 * el nombre y el teléfono; el correo es opcional. La sesión solo si la campaña no tiene día: con
 * día, el registro va a ese día sin preguntar.
 *
 * <p>Un solo hallazgo con la lista de lo que falta: es una sola corrección para diseño.
 */
@Component
public class DetectorFormulario implements DetectorIncongruencias {

    @Override
    public List<HallazgoPropuesto> detectar(LandingLeida landing, DatosEvento evento) {
        return hallazgos(landing.formulario().faltantes(evento.diaDeLaCampana().isPresent()));
    }

    /**
     * Un sitio del generador de landings (specs/010): su registro manda la fecha de la sesión elegida (o de la
     * única que tiene), así que el selector de sesión solo falta si el formulario no se reconoce.
     */
    public List<HallazgoPropuesto> detectarEnSitio(LandingLeida landing) {
        return hallazgos(landing.formulario().faltantes(true));
    }

    private List<HallazgoPropuesto> hallazgos(List<String> faltan) {
        if (faltan.isEmpty()) {
            return List.of();
        }
        return List.of(new HallazgoPropuesto(Tipo.FORMULARIO_INCOMPLETO, Severidad.BLOQUEANTE, Origen.DETERMINISTA,
                "Formulario de registro", "Faltan: " + String.join(", ", faltan), sugerencia(faltan)));
    }

    private static String sugerencia(List<String> faltan) {
        if (faltan.contains("formulario")) {
            return "El HTML necesita un <form> con los campos de registro (nombre y WhatsApp)";
        }
        return "No se reconoce: " + String.join(", ", faltan) + ". Ponle al campo una etiqueta o un "
                + "placeholder que lo diga (p. ej. «WhatsApp», «Nombre completo») o type=\"tel\" al teléfono";
    }
}
