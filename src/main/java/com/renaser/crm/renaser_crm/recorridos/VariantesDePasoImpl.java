package com.renaser.crm.renaser_crm.recorridos;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.ports.VariantesDePaso;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Adoptar la ganadora de un A/B (spec 043, C-06): toma la versión vigente de la conversación, deja una sola redacción en el paso y publica una
 * versión nueva con {@link RecorridosCampana}; deshacerlo es volver a la versión anterior. Sin otro versionado: el que ya existe.
 */
@Service
class VariantesDePasoImpl implements VariantesDePaso {

    private static final String ACTOR_PREFIJO = "coach-";
    private final RecorridosCampana recorridos;

    VariantesDePasoImpl(RecorridosCampana recorridos) {
        this.recorridos = recorridos;
    }

    private static final String SEGUIMIENTO = "seguimiento";

    private static String clave() {
        return ACTOR_PREFIJO + UUID.randomUUID();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Integer> versionVigente(UUID campanaId) {
        return Optional.ofNullable(recorridos.ver(campanaId).versionVigente());
    }

    @Override
    @Transactional
    public Aplicada dejarUna(UUID campanaId, String flujo, String paso, int variante, String actor) {
        var vista = recorridos.ver(campanaId);
        if (vista.versionVigente() == null) throw new RechazoConCodigoException(404, "sin_conversacion", "La campaña no tiene una conversación publicada.");
        JsonNode vigente = vista.versiones().stream().filter(RecorridosCampana.VersionVista::vigente).findFirst().orElseThrow().definicion();
        JsonNode nueva = vigente.deepCopy();
        ObjectNode pasoNode = pasoDe(nueva, flujo, paso);
        JsonNode variantes = pasoNode.get("variantes");
        if (variantes == null || !variantes.isArray() || variantes.size() != 2) {
            throw new RechazoConCodigoException(409, "paso_sin_dos_variantes", "El paso ya no tiene dos redacciones: la conversación cambió.");
        }
        ArrayNode una = pasoNode.arrayNode();
        una.add(variantes.get(variante));
        pasoNode.set("variantes", una);
        pasoNode.remove("ab");
        recorridos.guardarBorrador(campanaId, nueva, vista.borradorRevision(), clave());
        var publicada = recorridos.publicar(campanaId, "Coach: adoptar la redacción ganadora del A/B (aprobó " + actor + ")", clave());
        return new Aplicada(publicada.numero(), vista.versionVigente());
    }

    @Override
    @Transactional
    public void volverAVersion(UUID campanaId, int version, String actor) {
        var vista = recorridos.volverAVersion(campanaId, version, "Coach: revertir el cambio (" + actor + ")", clave());
        JsonNode definicion = vista.versiones().stream().filter(v -> v.numero() == version).findFirst().orElseThrow().definicion();
        recorridos.guardarBorrador(campanaId, definicion, vista.borradorRevision(), clave());
    }

    private static ObjectNode pasoDe(JsonNode definicion, String flujo, String paso) {
        int indice;
        try {
            indice = Integer.parseInt(paso);
        } catch (NumberFormatException e) {
            throw new RechazoConCodigoException(404, "paso_no_encontrado", "El paso del experimento no existe en la conversación.");
        }
        for (JsonNode f : definicion.path("flujos")) {
            if (flujo.equals(f.path("id").asString(""))) {
                JsonNode p = f.path("pasos").get(indice);
                if (p instanceof ObjectNode o) return o;
            }
        }
        // El seguimiento si no responde (spec 036) no es un flujo: el bot lo reporta como «seguimiento» con el lugar en sus pasos.
        if (SEGUIMIENTO.equals(flujo) && definicion.path("seguimiento").path("pasos").get(indice) instanceof ObjectNode o) return o;
        throw new RechazoConCodigoException(404, "paso_no_encontrado", "El paso del experimento no existe en la conversación.");
    }
}
