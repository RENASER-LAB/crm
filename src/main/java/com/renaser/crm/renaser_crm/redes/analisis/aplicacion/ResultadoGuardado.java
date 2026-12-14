package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.util.List;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.ExplicacionVista.PuntoVista;

/** Lo que se guarda de una explicación {@code LISTA}: los puntos ya con los ids de Meta de las publicaciones en que se apoyan. */
record ResultadoGuardado(List<PuntoVista> mejores, List<PuntoVista> peores, List<PuntoVista> acciones, List<String> suposiciones) {
}
