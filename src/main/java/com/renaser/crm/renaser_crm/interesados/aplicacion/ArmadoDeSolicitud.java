package com.renaser.crm.renaser_crm.interesados.aplicacion;

import com.renaser.crm.renaser_crm.interesados.dominio.Etapa;
import com.renaser.crm.renaser_crm.interesados.dominio.TextoDeInteres;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot;
import com.renaser.crm.renaser_crm.shared.ports.InteresAlBot.EventoOfrecido;
import java.util.List;
import java.util.UUID;

/** Arma la petición al bot (cuerpo de {@code POST /v1/interes}) con los textos de {@link TextoDeInteres}. */
final class ArmadoDeSolicitud {

    private static final String IDIOMA = "es";

    private ArmadoDeSolicitud() {
    }

    static InteresAlBot.Solicitud armar(UUID mensajeId, UUID cuentaId, String telefono, String nombre,
                                        List<EventoOfrecido> eventos,
                                        InteresAlBot.ConsentimientoAceptado consentimiento) {
        TextoDeInteres.Texto texto = TextoDeInteres.armar(nombre, eventos.stream()
                .map(e -> new TextoDeInteres.Evento(e.nombre(), Etapa.valueOf(e.etapa()), e.dia())).toList());
        return new InteresAlBot.Solicitud(cuentaId, telefono.replace("+", ""), nombre.strip(), mensajeId, eventos,
                new InteresAlBot.Plantilla(texto.plantilla(), IDIOMA, texto.variables()), texto.normal(), consentimiento);
    }
}
