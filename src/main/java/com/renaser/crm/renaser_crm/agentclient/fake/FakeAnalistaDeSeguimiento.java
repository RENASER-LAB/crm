package com.renaser.crm.renaser_crm.agentclient.fake;

import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeSeguimiento;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * El Analista de Seguimiento de {@code dev} y de las pruebas, sin IA ni red: reconoce a mano unas frases de la persona
 * («ya pagué», «no me escriban», «cuánto cuesta», «dónde es») y arma un borrador corto. Cada etiqueta cita la frase
 * tal como la escribió la persona, que es lo que exige el Validador.
 */
public class FakeAnalistaDeSeguimiento implements AnalistaDeSeguimiento {

    private static final Logger log = LoggerFactory.getLogger(FakeAnalistaDeSeguimiento.class);

    private record Regla(String clave, String etiqueta) {
    }

    private static final List<Regla> REGLAS = List.of(new Regla("no me escriban", "pidio_no_contacto"),
            new Regla("ya pagu", "dice_que_ya_pago"), new Regla("cuanto cuesta", "duda_precio"),
            new Regla("cuánto cuesta", "duda_precio"), new Regla("donde es", "pide_fecha_o_lugar"),
            new Regla("dónde es", "pide_fecha_o_lugar"));

    @Override
    public Resultado leer(Peticion p) {
        log.info("[FAKE SEGUIMIENTO] caso={}", p.casoId());
        List<EtiquetaIA> etiquetas = new ArrayList<>();
        for (Mensaje m : p.conversacion()) {
            if (!"ENTRANTE".equals(m.direccion()) || m.texto() == null) {
                continue;
            }
            String bajo = m.texto().toLowerCase(Locale.ROOT);
            for (Regla r : REGLAS) {
                int i = bajo.indexOf(r.clave());
                if (i >= 0 && etiquetas.stream().noneMatch(e -> e.etiqueta().equals(r.etiqueta()))) {
                    etiquetas.add(new EtiquetaIA(r.etiqueta(), m.texto().substring(i, i + r.clave().length())));
                }
            }
        }
        boolean noContacto = etiquetas.stream().anyMatch(e -> e.etiqueta().equals("pidio_no_contacto"));
        String borrador = noContacto ? null : "Hola " + p.nombre() + ", ¿te cuento más de " + p.eventoNombre() + "?";
        AjusteIA ajuste = null;
        return new Resultado(true, etiquetas, ajuste, "ESCRIBIR", borrador, null, "NINGUNO", "fake", null, null, null,
                null, null);
    }
}
