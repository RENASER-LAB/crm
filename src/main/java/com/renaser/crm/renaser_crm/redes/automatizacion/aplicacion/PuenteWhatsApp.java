package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.campanas.NumeroDelEvento;
import com.renaser.crm.renaser_crm.shared.QrPng;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;

/**
 * El puente de una red a WhatsApp (specs/014): el enlace {@code wa.me} con el saludo y el {@code (c:código)}
 * de la campaña, y su QR en PNG. Es el mismo mensaje que usa el botón de la landing, así que el bot de
 * WhatsApp ya lo reconoce. <b>Sin datos personales</b>: lleva el código de la campaña y nada de quien lo abre.
 */
@Service
public class PuenteWhatsApp {

    /** {@code entradas}: personas que ya llegaron desde una red con el código de esa campaña. */
    public record Puente(String enlace, String qrPng, long entradas) {
    }

    private final RepositorioRedes repositorio;
    private final QrPng qr;
    private final NumeroDelEvento numeros;
    private final String saludo;

    public PuenteWhatsApp(RepositorioRedes repositorio, QrPng qr, NumeroDelEvento numeros,
                          @Value("${renaser.campanas.whatsapp.saludo:Hola}") String saludo) {
        this.repositorio = repositorio;
        this.qr = qr;
        this.numeros = numeros;
        this.saludo = saludo == null || saludo.isBlank() ? "Hola" : saludo.strip();
    }

    public Puente de(UUID campanaId) {
        String codigo = repositorio.codigoDeCampana(campanaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("Esa campaña ya no existe."));
        // El primer número del evento de la campaña (spec 025) y, si no eligió ninguno, el de siempre.
        String numero = numeros.deCampana(campanaId);
        if (numero.isEmpty()) throw new ErroresRedes.NoDisponible("Falta el número de WhatsApp de las campañas en el servidor.");
        String enlace = "https://wa.me/" + numero + "?text="
                + URLEncoder.encode(saludo + " (c:" + codigo + ")", StandardCharsets.UTF_8).replace("+", "%20");
        return new Puente(enlace, Base64.getEncoder().encodeToString(qr.de(enlace)), repositorio.entradasDeCampana(campanaId));
    }
}
