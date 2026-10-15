package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorFacebook;
import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.RepositorioRedes.Cuenta;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/** Las publicaciones de una cuenta para el selector del editor de reglas; usa los lectores de solo lectura. */
@Service
public class SelectorDePublicaciones {

    public record Opcion(String id, String titulo, Instant publicadoEn) {
    }

    private final RepositorioRedes repositorio;
    private final LectorInstagram instagram;
    private final LectorFacebook facebook;

    public SelectorDePublicaciones(RepositorioRedes repositorio, LectorInstagram instagram, LectorFacebook facebook) {
        this.repositorio = repositorio;
        this.instagram = instagram;
        this.facebook = facebook;
    }

    public List<Opcion> de(UUID cuentaId) {
        Cuenta c = repositorio.cuenta(cuentaId).filter(x -> !x.tombstone())
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa cuenta ya no existe."));
        try {
            return switch (c.red()) {
                case "INSTAGRAM" -> instagram.publicaciones(c.idExterno()).stream()
                        .map(p -> new Opcion(p.id(), p.texto(), p.publicadaEn())).toList();
                case "FACEBOOK" -> facebook.publicaciones(c.idExterno(), false).stream()
                        .map(p -> new Opcion(p.id(), p.texto(), p.publicadaEn())).toList();
                default -> List.of();
            };
        } catch (FalloMeta e) {
            throw new ErroresRedes.NoDisponible("No se pudieron leer las publicaciones de Meta ahora.");
        }
    }
}
