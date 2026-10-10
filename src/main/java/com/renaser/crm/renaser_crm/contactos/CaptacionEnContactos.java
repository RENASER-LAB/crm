package com.renaser.crm.renaser_crm.contactos;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.TelefonoNormalizador;
import com.renaser.crm.renaser_crm.shared.ports.CaptacionRedesSink;

/**
 * La red y la ciudad de quien llegó desde redes, en la ficha del contacto: la red como etiqueta
 * («instagram»), la ciudad como nota y como etiqueta («arequipa»), para poder filtrar por ellas.
 */
@Component
class CaptacionEnContactos implements CaptacionRedesSink {

    private static final Logger log = LoggerFactory.getLogger(CaptacionEnContactos.class);
    static final String AUTOR = "bot (redes)";

    private final EtiquetasYNotas contactos;
    private final TelefonoNormalizador normalizador;

    CaptacionEnContactos(EtiquetasYNotas contactos, TelefonoNormalizador normalizador) {
        this.contactos = contactos;
        this.normalizador = normalizador;
    }

    @Override
    public void red(String telefono, String red) {
        apuntar(telefono, "red", t -> contactos.etiquetar(t, red));
    }

    @Override
    public void ciudad(String telefono, String ciudad) {
        apuntar(telefono, "ciudad", t -> {
            contactos.anotar(t, "Ciudad: " + ciudad, AUTOR);
            // «Lima, Perú» se etiqueta «lima»: la etiqueta es para filtrar por ciudad.
            String etiqueta = ciudad.split(",")[0].strip();
            if (!etiqueta.isEmpty() && etiqueta.length() <= Etiquetas.LARGO_MAXIMO) {
                contactos.etiquetar(t, etiqueta);
            }
        });
    }

    private void apuntar(String telefono, String que, java.util.function.Consumer<String> apunte) {
        try {
            apunte.accept(normalizador.normalizar(telefono));
        } catch (RuntimeException e) {
            log.warn("captacion.no_anotada que={} telefono={} detalle={}", que, Telefonos.enmascarar(telefono),
                    e.getMessage());
        }
    }
}
