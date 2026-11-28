package com.renaser.crm.renaser_crm.material.aplicacion;

import com.renaser.crm.renaser_crm.material.dominio.Material;
import com.renaser.crm.renaser_crm.shared.ports.ConsultaDeMarcas;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeArchivos;
import com.renaser.crm.renaser_crm.shared.ports.EnlacesDeMaterial;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El enlace de una pieza que el bot pide <b>justo antes de enviarla</b> (spec 040, FR-08). Solo si la pieza está activa y el número es de su
 * marca; si no, vacío (404). Un archivo sale con un enlace firmado que vence a los 15 minutos y se sirve por la ruta pública firmada; un
 * {@code ENLACE} devuelve su URL tal cual.
 */
@Service
public class EnlaceDeMaterial implements EnlacesDeMaterial {

    static final Duration VIGENCIA = Duration.ofMinutes(15);

    private final RepositorioDeMaterial repositorio;
    private final ConsultaDeMarcas marcas;
    private final EnlacesDeArchivos enlaces;
    private final Clock reloj;

    public EnlaceDeMaterial(RepositorioDeMaterial repositorio, ConsultaDeMarcas marcas, EnlacesDeArchivos enlaces, Clock reloj) {
        this.repositorio = repositorio;
        this.marcas = marcas;
        this.enlaces = enlaces;
        this.reloj = reloj;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Enlace> de(UUID materialId, UUID cuentaId) {
        Optional<Material> pieza = repositorio.material(materialId).filter(Material::activo);
        if (pieza.isEmpty()) return Optional.empty();
        Material m = pieza.get();
        // Solo la marca del número: nunca material de otra marca ni de un número sin marca (FR-11).
        if (marcas.marcaDeCuenta(cuentaId).filter(m.marcaId()::equals).isEmpty()) return Optional.empty();
        Instant vence = reloj.instant().plus(VIGENCIA);
        if (m.archivo() == null) {
            return Optional.of(new Enlace(m.enlaceUrl(), vence, m.tipo().kind(), null, m.nombre()));
        }
        return Optional.of(new Enlace(enlaces.enlace(m.archivo().clave(), m.archivo().mime(), vence), vence, m.tipo().kind(),
                m.archivo().mime(), m.archivo().nombre()));
    }
}
