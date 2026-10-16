package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Regla;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * El catálogo de cuentas y reglas que lee el portero cada 60 s (specs/014, contrato
 * {@code GET /api/integraciones/redes/v1/catalogo}). Mismos mecanismos de las specs 012/013: revisión
 * creciente, {@code tombstone} para lo que se quita y {@code ETag}.
 *
 * <p>La credencial de cada cuenta viaja <b>cifrada con la clave de tránsito</b> (formato en
 * {@link CifradoTransito}, el mismo que descifra el portero): nunca en claro. Una cuenta que requiere
 * reconexión viaja sin credencial.
 */
@Service
public class CatalogoParaPortero {

    private final RepositorioRedes repositorio;
    private final CifradoRedes cifrado;
    private final ObjectMapper json;
    private final java.time.Clock reloj;

    public CatalogoParaPortero(RepositorioRedes repositorio, CifradoRedes cifrado, ObjectMapper json, java.time.Clock reloj) {
        this.repositorio = repositorio;
        this.cifrado = cifrado;
        this.json = json;
        this.reloj = reloj;
    }

    /** La mayor revisión del catálogo: con ella se arma el {@code ETag}. */
    public long revision() {
        return repositorio.revisionMaxima();
    }

    public String etag(long desde) {
        return "W/\"" + desde + "-" + revision() + "\"";
    }

    /** Lo que cambió después de {@code desde} (0 = todo). */
    public ObjectNode catalogo(long desde) {
        ObjectNode raiz = json.createObjectNode();
        raiz.put("revision", revision());
        ArrayNode cuentas = raiz.putArray("cuentas");
        Map<UUID, String> fuentes = new HashMap<>();
        for (Cuenta c : repositorio.cuentas(true)) {
            fuentes.put(c.id(), c.sourceId());
            if (c.revision() > desde) cuentas.add(cuenta(c));
        }
        ArrayNode reglas = raiz.putArray("reglas");
        for (Regla r : repositorio.reglas(true, null, null)) {
            if (r.revision() <= desde) continue;
            reglas.add(regla(r, fuentes));
        }
        return raiz;
    }

    private ObjectNode cuenta(Cuenta c) {
        ObjectNode n = json.createObjectNode();
        n.put("source_id", c.sourceId());
        n.put("revision", c.revision());
        n.put("red", "FACEBOOK".equals(c.red()) ? "messenger" : c.red().toLowerCase());
        n.put("usuario", c.usuario());
        if (c.idPagina() == null) n.putNull("id_pagina"); else n.put("id_pagina", c.idPagina());
        n.put("estado", c.estado());
        n.put("activa", c.activa());
        n.set("limites", json.readTree(c.limites() == null || c.limites().isBlank() ? "{}" : c.limites()));
        ObjectNode cap = n.putObject("capacidades");
        cap.put("comentarios", true).put("mensajes", true).put("respuesta_privada", "INSTAGRAM".equals(c.red()));
        if (c.kid() == null) n.putNull("kid"); else n.put("kid", c.kid());
        boolean entrega = !c.tombstone() && c.credencialCifrada() != null && !"REQUIERE_RECONEXION".equals(c.estado());
        if (entrega) {
            String claro = cifrado.leer(c.credencialCifrada(), c.red(), c.idExterno());
            n.put("credencial_cifrada", cifrado.paraElPortero(claro));
        } else {
            n.putNull("credencial_cifrada");
        }
        if (c.venceEn() == null) n.putNull("vence_en"); else n.put("vence_en", c.venceEn().toString());
        n.put("sondeo", c.sondeo());
        if (c.tombstone()) n.put("tombstone", true);
        return n;
    }

    private ObjectNode regla(Regla r, Map<UUID, String> fuentes) {
        ObjectNode n = json.createObjectNode();
        n.put("source_id", "regla:" + r.id());
        n.put("revision", r.revision());
        // Una regla apagada o borrada se manda como tombstone: el portero la quita.
        if (r.tombstone() || !r.activa()) {
            n.put("alcance", r.alcance()).put("disparador", r.disparador()).put("tombstone", true);
            return n;
        }
        if (r.cuentaId() == null) n.putNull("cuenta"); else n.put("cuenta", fuentes.get(r.cuentaId()));
        n.put("alcance", r.alcance());
        if (r.publicacionExterna() == null) n.putNull("publicacion"); else n.put("publicacion", r.publicacionExterna());
        n.put("disparador", r.disparador());
        n.set("parametros", json.readTree(r.parametros()));
        n.set("acciones", json.readTree(r.acciones()));
        n.put("prioridad", r.prioridad());
        if (r.campanaId() == null) {
            n.putNull("campana");
        } else {
            ObjectNode camp = n.putObject("campana");
            camp.put("id", r.campanaId().toString());
            camp.put("codigo", repositorio.codigoDeCampana(r.campanaId()).orElse(""));
        }
        if (r.etiqueta() == null) n.putNull("etiqueta"); else n.put("etiqueta", r.etiqueta());
        ArrayNode variaciones = n.putArray("variaciones");
        repositorio.variaciones(r.id()).forEach(variaciones::add);
        if (r.vigenteDesde() == null && r.vigenteHasta() == null) {
            n.putNull("vigencia");
        } else {
            ObjectNode v = n.putObject("vigencia");
            if (r.vigenteDesde() == null) v.putNull("desde"); else v.put("desde", r.vigenteDesde().toString());
            if (r.vigenteHasta() == null) v.putNull("hasta"); else v.put("hasta", r.vigenteHasta().toString());
        }
        return n;
    }

    /** Para pruebas: el catálogo como mapa. */
    Map<String, Object> comoMapa(long desde) {
        JsonNode c = catalogo(desde);
        return json.convertValue(c, new TypeReference<Map<String, Object>>() { });
    }
}
