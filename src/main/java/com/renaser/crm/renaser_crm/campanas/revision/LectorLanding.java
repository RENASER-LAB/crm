package com.renaser.crm.renaser_crm.campanas.revision;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;
import org.springframework.stereotype.Component;

/**
 * Lee un HTML de diseño con jsoup <b>solo para mirar</b>: texto visible, selector de sesión y campos
 * del formulario. Nunca devuelve HTML: el que se sirve es el original con inyecciones de texto
 * ({@code MontadorLanding}), para no reformatear lo que entregó diseño.
 *
 * <p>El texto se corta por bloques y no por nodos: «Mié. <b>16</b>» es un solo fragmento, que es
 * como lo lee la gente y como lo tiene que ver el detector.
 */
@Component
public class LectorLanding {

    /** Los campos que busca {@code crm-ui/src/landing/registro.ts}. */
    static final List<String> CAMPOS = List.of("fullname", "email", "phone", "session");

    private static final Set<String> INVISIBLES = Set.of("script", "style", "noscript", "template", "svg", "head");
    private static final int MAX_FRAGMENTO = 600;
    private static final int MAX_FRAGMENTOS = 400;

    public LandingLeida leer(String html) {
        Document doc = Jsoup.parse(html);
        return new LandingLeida(fragmentos(doc), opciones(doc), doc.selectFirst("form") != null,
                CAMPOS.stream().filter(id -> doc.getElementById(id) == null).toList());
    }

    private static List<LandingLeida.Fragmento> fragmentos(Document doc) {
        List<LandingLeida.Fragmento> salida = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        Runnable cerrar = () -> {
            String texto = actual.toString().replaceAll("\\s+", " ").strip();
            actual.setLength(0);
            if (!texto.isEmpty() && salida.size() < MAX_FRAGMENTOS) {
                for (int i = 0; i < texto.length(); i += MAX_FRAGMENTO) {
                    salida.add(new LandingLeida.Fragmento("f" + (salida.size() + 1),
                            texto.substring(i, Math.min(texto.length(), i + MAX_FRAGMENTO))));
                }
            }
        };

        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node nodo, int profundidad) {
                if (nodo instanceof TextNode texto && !dentroDeInvisible(texto)) {
                    actual.append(texto.getWholeText());
                } else if (nodo instanceof Element e && (e.isBlock() || e.nameIs("br") || e.nameIs("option"))) {
                    cerrar.run();
                }
            }

            @Override
            public void tail(Node nodo, int profundidad) {
                if (nodo instanceof Element e && (e.isBlock() || e.nameIs("option"))) {
                    cerrar.run();
                }
            }
        }, doc.body());
        cerrar.run();
        return salida;
    }

    private static boolean dentroDeInvisible(TextNode texto) {
        for (Node p = texto.parent(); p instanceof Element e; p = e.parent()) {
            if (INVISIBLES.contains(e.normalName())) {
                return true;
            }
        }
        return false;
    }

    /** Solo {@code select#session}: es el único que {@code registro.ts} sabe leer. */
    private static List<String> opciones(Document doc) {
        Element select = doc.selectFirst("select#session");
        if (select == null) {
            return List.of();
        }
        return select.select("option").stream()
                .map(o -> o.text().strip())
                .filter(t -> !t.isEmpty() && !t.toLowerCase().startsWith("selecciona"))
                .toList();
    }
}
