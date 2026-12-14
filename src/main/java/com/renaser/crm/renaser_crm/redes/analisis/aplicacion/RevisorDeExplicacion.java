package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Punto;
import com.renaser.crm.renaser_crm.shared.ports.RevisorDeSalidaDeIA;

/**
 * La segunda revisión de lo que dice la IA (spec 050, FR-033 y FR-034; la primera es la del servicio): el CRM no le cree. Un
 * texto con un número que el CRM no calculó, un teléfono o un correo, una publicación que no se le mandó, o más puntos o más
 * largo de lo que dice el contrato, se bloquea entero y no se muestra (AC-14).
 *
 * <p>La referencia «P1» no cuenta como número: es el nombre que se le dio a la publicación.
 */
@Component
public class RevisorDeExplicacion {

    static final int MAXIMO_DE_PUNTOS = 3;
    static final int MAXIMO_DE_CARACTERES = 280;
    private static final Pattern REFERENCIA = Pattern.compile("\\bP[1-6]\\b");

    private final RevisorDeSalidaDeIA revisor;

    public RevisorDeExplicacion(RevisorDeSalidaDeIA revisor) {
        this.revisor = revisor;
    }

    /** @return por qué se bloquea, para el registro (sin el texto); vacío si todo está bien */
    public Optional<String> problema(AnalistaDeContenido.Resultado resultado, PedidoDeExplicacion pedido) {
        List<String> refs = pedido.refs();
        if (resultado.mejores().isEmpty() && resultado.peores().isEmpty()) return Optional.of("sin puntos");
        Optional<String> lista = punto("mejores", resultado.mejores(), refs, true, pedido);
        if (lista.isEmpty()) lista = punto("peores", resultado.peores(), refs, true, pedido);
        if (lista.isEmpty()) lista = punto("acciones", resultado.acciones(), refs, false, pedido);
        if (lista.isPresent()) return lista;
        if (resultado.suposiciones().size() > MAXIMO_DE_PUNTOS) return Optional.of("demasiadas suposiciones");
        for (String s : resultado.suposiciones()) {
            Optional<String> mal = texto(s, pedido);
            if (mal.isPresent()) return Optional.of("suposición: " + mal.get());
        }
        return Optional.empty();
    }

    private Optional<String> punto(String nombre, List<Punto> puntos, List<String> refs, boolean exigeRef, PedidoDeExplicacion pedido) {
        if (puntos.size() > MAXIMO_DE_PUNTOS) return Optional.of(nombre + ": demasiados puntos");
        for (Punto p : puntos) {
            if (exigeRef && p.refs().isEmpty()) return Optional.of(nombre + ": un punto sin publicación");
            if (!refs.containsAll(p.refs())) return Optional.of(nombre + ": una publicación que no se mandó");
            Optional<String> mal = texto(p.texto(), pedido);
            if (mal.isPresent()) return Optional.of(nombre + ": " + mal.get());
        }
        return Optional.empty();
    }

    private Optional<String> texto(String texto, PedidoDeExplicacion pedido) {
        if (texto == null || texto.isBlank()) return Optional.of("texto vacío");
        if (texto.length() > MAXIMO_DE_CARACTERES) return Optional.of("texto demasiado largo");
        if (revisor.tieneDatoPersonal(texto)) return Optional.of("datos personales");
        String sinReferencias = REFERENCIA.matcher(texto).replaceAll(" ");
        List<String> sobrantes = new ArrayList<>(revisor.numerosSobrantes(sinReferencias, pedido.desde(), pedido.hasta(),
                pedido.numerosPermitidos()));
        if (!sobrantes.isEmpty()) return Optional.of("números que el CRM no calculó");
        return Optional.empty();
    }
}
