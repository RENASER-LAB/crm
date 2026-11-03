package com.renaser.crm.renaser_crm.campanas.web;

import java.util.List;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.renaser.crm.renaser_crm.campanas.aplicacion.ConsultasCampanas;
import com.renaser.crm.renaser_crm.campanas.aplicacion.RecorridoLanding;
import com.renaser.crm.renaser_crm.campanas.dominio.CampanaRepository;
import com.renaser.crm.renaser_crm.campanas.medicion.GraphPixeles;
import com.renaser.crm.renaser_crm.campanas.medicion.LecturasMeta;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionVariantes;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * La medición en Meta y en el CRM (specs/025), en la consola autenticada:
 *
 * <ul>
 *   <li>{@code PUT /api/admin/variantes/{id}/medicion}: el Pixel, el prefijo y las etapas de una landing subida (422
 *       con cada campo en llano si algo no vale). Devuelve la landing releída.</li>
 *   <li>{@code GET /api/admin/meta/pixeles}: los Pixel que ve la cuenta de Meta del CRM, para el selector.</li>
 *   <li>{@code POST /api/admin/campanas/{id}/meta/actualizar}: «Actualizar ahora». Lee en ese momento los Pixel de la
 *       campaña (salvo los leídos hace menos de 60 s) y devuelve el recorrido con lo de Meta.</li>
 * </ul>
 *
 * <p>Ninguna respuesta lleva el token de Meta ni lo que contestó Meta: solo conteos, nombres de Pixel y códigos de
 * estado que la consola dice en llano.
 */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class MedicionAdminController {

    /** La lista para el selector: {@code estado} es {@code OK} o el motivo ({@code SIN_TOKEN}, …). */
    public record Pixeles(String estado, List<GraphPixeles.PixelVisto> pixeles) {
    }

    private final MedicionVariantes medicion;
    private final LecturasMeta lecturas;
    private final RecorridoLanding recorrido;
    private final ConsultasCampanas consultas;
    private final CampanaRepository campanas;

    public MedicionAdminController(MedicionVariantes medicion, LecturasMeta lecturas, RecorridoLanding recorrido,
                                   ConsultasCampanas consultas, CampanaRepository campanas) {
        this.medicion = medicion;
        this.lecturas = lecturas;
        this.recorrido = recorrido;
        this.consultas = consultas;
        this.campanas = campanas;
    }

    @PutMapping("/variantes/{varianteId}/medicion")
    public ConsultasCampanas.VarianteDetalle guardar(@PathVariable UUID varianteId,
                                                     @RequestBody(required = false) MedicionVariantes.Pedido pedido) {
        medicion.guardar(varianteId, pedido);
        return consultas.variante(varianteId);
    }

    @GetMapping("/meta/pixeles")
    public Pixeles pixeles() {
        LecturasMeta.ListaPixeles lista = lecturas.pixelesDeLaCuenta();
        return new Pixeles(lista.estado(), lista.pixeles());
    }

    @PostMapping("/campanas/{campanaId}/meta/actualizar")
    public RecorridoLanding.RecorridoCampana actualizar(@PathVariable UUID campanaId) {
        if (!campanas.existsById(campanaId)) {
            throw new RecursoNoEncontradoException("No existe la campaña " + campanaId);
        }
        lecturas.leerCampana(campanaId);
        return recorrido.de(campanaId);
    }
}
