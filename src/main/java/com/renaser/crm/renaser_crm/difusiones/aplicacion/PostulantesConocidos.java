package com.renaser.crm.renaser_crm.difusiones.aplicacion;

import java.util.Set;

/**
 * Los teléfonos de los postulantes, que no reciben una difusión (FR-008). Los postulantes viven en el bot, no en la base
 * del CRM: este puerto es el lugar donde se conectan cuando el bot los exponga.
 */
public interface PostulantesConocidos {

    /** @return teléfonos E.164 con «+» */
    Set<String> telefonos();
}
