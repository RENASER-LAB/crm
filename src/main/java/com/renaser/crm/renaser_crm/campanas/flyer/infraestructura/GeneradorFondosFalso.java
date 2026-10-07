package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import javax.imageio.ImageIO;

/**
 * En local ({@code renaser.agente.modo=fake}) con el fondo encendido: un degradado oscuro de
 * 1024 × 1536, como la imagen real, sin llamar a nadie ni gastar. El uso queda con costo
 * desconocido, igual que el texto del redactor falso (entrevista de T024).
 */
public class GeneradorFondosFalso implements GeneradorFondos {

    static final int ANCHO = 1024;
    static final int ALTO = 1536;

    @Override
    public Resultado generar(String escena) {
        BufferedImage imagen = new BufferedImage(ANCHO, ALTO, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = imagen.createGraphics();
        try {
            g.setPaint(new GradientPaint(0, 0, new Color(0x1a, 0x24, 0x1e), 0, ALTO, new Color(0x0a, 0x0a, 0x0a)));
            g.fillRect(0, 0, ANCHO, ALTO);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        try {
            ImageIO.write(imagen, "png", png);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Resultado.lista(png.toByteArray(), null);
    }

    @Override
    public boolean disponible() {
        return true;
    }
}
