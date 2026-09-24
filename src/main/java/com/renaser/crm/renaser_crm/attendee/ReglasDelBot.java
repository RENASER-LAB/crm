package com.renaser.crm.renaser_crm.attendee;

import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.MenuBot;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Las reglas de forma de lo que contesta el bot: las que no necesitan la base. Son los límites de
 * WhatsApp para mensajes con botones y lista (sin ellos Meta rechaza el envío y la persona se
 * queda sin respuesta), más lo mínimo para que el runtime sepa qué hacer.
 *
 * <p>Cada método devuelve la versión limpia (recortada, sin repetidos, {@code destino} solo donde
 * vale) o lanza {@link IllegalArgumentException} con un texto que la consola enseña tal cual.
 */
final class ReglasDelBot {

    static final int MAX_BOTONES = 3;
    static final int MAX_OPCIONES = 10;
    static final int MAX_TITULO_BOTON = 20;
    static final int MAX_TEXTO = 1024;
    static final int MAX_DISPARADOR = 60;
    static final int MAX_DISPARADORES = 30;
    static final int MAX_TITULO = 80;

    private ReglasDelBot() {
    }

    static MenuBot menu(String saludo, List<Boton> opciones) {
        String limpio = texto(saludo, "El saludo no puede ir vacío.", "El saludo");
        List<Boton> lista = opciones == null ? List.of() : opciones;
        if (lista.isEmpty()) {
            throw new IllegalArgumentException("El menú necesita al menos una opción.");
        }
        if (lista.size() > MAX_OPCIONES) {
            throw new IllegalArgumentException("El menú lleva hasta " + MAX_OPCIONES + " opciones (tiene "
                    + lista.size() + ").");
        }
        return new MenuBot(limpio, botones(lista, "La opción"));
    }

    static String titulo(String titulo) {
        String t = titulo == null ? "" : titulo.strip();
        if (t.isEmpty()) {
            throw new IllegalArgumentException("La respuesta necesita un título para reconocerla en la lista.");
        }
        if (largo(t) > MAX_TITULO) {
            throw new IllegalArgumentException("El título de la respuesta va hasta " + MAX_TITULO + " caracteres.");
        }
        return t;
    }

    /** El mensaje de la respuesta: el cuerpo de WhatsApp admite hasta 1024 caracteres. */
    static String texto(String texto) {
        return texto(texto, "El mensaje de la respuesta no puede ir vacío.", "El mensaje");
    }

    /**
     * Recortados, sin vacíos y sin repetidos (dos que solo cambian en mayúsculas o tildes son el
     * mismo: el runtime los compara así). Se guardan como los escribió el equipo.
     */
    static List<String> disparadores(List<String> disparadores) {
        Map<String, String> unicos = new LinkedHashMap<>();
        for (String d : disparadores == null ? List.<String>of() : disparadores) {
            String t = d == null ? "" : d.strip().replaceAll("\\s+", " ");
            if (t.isEmpty()) {
                continue;
            }
            if (largo(t) > MAX_DISPARADOR) {
                throw new IllegalArgumentException("Cada palabra o frase que activa la respuesta va hasta "
                        + MAX_DISPARADOR + " caracteres: «" + t.substring(0, 20) + "…» es muy larga.");
            }
            unicos.putIfAbsent(normalizar(t), t);
        }
        if (unicos.isEmpty()) {
            throw new IllegalArgumentException(
                    "Añade al menos una palabra o frase que active la respuesta (ej.: precio).");
        }
        if (unicos.size() > MAX_DISPARADORES) {
            throw new IllegalArgumentException("Una respuesta lleva hasta " + MAX_DISPARADORES
                    + " palabras que la activan.");
        }
        return List.copyOf(unicos.values());
    }

    /** Los botones de una respuesta: hasta 3, como los de WhatsApp. */
    static List<Boton> botonesDeRespuesta(List<Boton> botones) {
        List<Boton> lista = botones == null ? List.of() : botones;
        if (lista.size() > MAX_BOTONES) {
            throw new IllegalArgumentException("Una respuesta lleva hasta " + MAX_BOTONES + " botones.");
        }
        return botones(lista, "El botón");
    }

    /**
     * Cómo se comparan disparadores y mensajes: sin mayúsculas, sin tildes, sin signos y con un solo
     * espacio. «¿Cuánto CUESTA?» y «cuanto cuesta» son lo mismo.
     */
    static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ")
                .strip();
    }

    /**
     * Caracteres como los cuenta una persona (y la consola): un emoji es uno, no dos. Con
     * {@code length()} «📅 Próximos eventos» ocupaba 19 y no 18.
     */
    static int largo(String texto) {
        return texto.codePointCount(0, texto.length());
    }

    // ------------------------------------------------------------------ interno

    private static String texto(String texto, String siVacio, String nombre) {
        String t = texto == null ? "" : texto.strip();
        if (t.isEmpty()) {
            throw new IllegalArgumentException(siVacio);
        }
        if (largo(t) > MAX_TEXTO) {
            throw new IllegalArgumentException(nombre + " va hasta " + MAX_TEXTO + " caracteres (tiene "
                    + largo(t) + ").");
        }
        return t;
    }

    /**
     * Título 1–20 (límite de Meta), sin dos iguales (Meta rechaza botones repetidos y la persona no
     * sabría cuál tocar), con acción, y {@code destino} solo en {@link Accion#RESPUESTA}. Que el
     * destino exista lo mira {@link RespuestasDelBot}, que tiene la base.
     */
    private static List<Boton> botones(List<Boton> botones, String nombre) {
        List<Boton> limpios = new ArrayList<>();
        Set<String> vistos = new HashSet<>();
        for (Boton b : botones) {
            String t = b == null || b.titulo() == null ? "" : b.titulo().strip();
            if (t.isEmpty()) {
                throw new IllegalArgumentException(nombre + " " + (limpios.size() + 1) + " necesita un texto.");
            }
            if (largo(t) > MAX_TITULO_BOTON) {
                throw new IllegalArgumentException(nombre + " «" + t + "» pasa de " + MAX_TITULO_BOTON
                        + " caracteres (WhatsApp no lo acepta).");
            }
            if (!vistos.add(normalizar(t))) {
                throw new IllegalArgumentException("Dos botones no pueden decir lo mismo: «" + t + "».");
            }
            if (b.accion() == null) {
                throw new IllegalArgumentException(nombre + " «" + t + "» necesita decir qué hace.");
            }
            if (b.accion() == Accion.RESPUESTA && b.destino() == null) {
                throw new IllegalArgumentException(nombre + " «" + t + "» tiene que decir qué respuesta mostrar.");
            }
            limpios.add(new Boton(t, b.accion(), b.accion() == Accion.RESPUESTA ? b.destino() : null));
        }
        return List.copyOf(limpios);
    }
}
