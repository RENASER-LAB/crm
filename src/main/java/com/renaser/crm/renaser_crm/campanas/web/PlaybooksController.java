package com.renaser.crm.renaser_crm.campanas.web;

import com.renaser.crm.renaser_crm.campanas.aplicacion.CatalogoDePlaybooks;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Los playbooks de fábrica (spec 039, C4): los ocho tipos del Encargo con lo que cada uno pide. Detrás de la clave del
 * panel, como toda {@code /api/admin*}.
 */
@RestController
@RequestMapping("/api/admin/playbooks")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class PlaybooksController {

    private final CatalogoDePlaybooks catalogo;

    public PlaybooksController(CatalogoDePlaybooks catalogo) {
        this.catalogo = catalogo;
    }

    @GetMapping
    public List<CatalogoDePlaybooks.Playbook> lista() {
        return catalogo.todos();
    }
}
