package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * El Validador del Seguimiento (spec 031, FR-006, FR-009, D-04 y D-05): reglas <b>puras</b>, sin IA, sin Spring y sin
 * base, que deciden qué de lo que devolvió la IA se puede dar por bueno. La IA propone; esto dispone.
 *
 * <ol>
 *   <li>Una etiqueta fuera del conjunto cerrado, o sin una frase que aparezca en un mensaje de la persona, se descarta
 *       ({@link ReglaDeSeguimiento#ETIQUETA_SIN_FRASE_REAL}). Una frase que solo aparece en un mensaje del bot no vale.</li>
 *   <li>El ajuste de puntaje solo vale con su motivo y una frase real, y dentro de ±{@value #TOPE_AJUSTE} puntos.</li>
 *   <li>{@code pidio_no_contacto} bloquea el caso: nunca se le escribe (principio II).</li>
 *   <li>{@code dice_que_ya_pago} con el pago pendiente en el CRM: el borrador es siempre el texto amable y fijo, sin
 *       oferta comercial, y el caso queda marcado «verificar pago».</li>
 *   <li>El borrador no trae teléfonos ni correos, cabe en el mensaje, y si ofrece otro evento es uno permitido (de la
 *       misma marca y nunca uno ya ofrecido).</li>
 *   <li>Fuera de las 24 h solo se escribe con la plantilla {@code seguimiento_interes} aprobada; si no, no se propone
 *       escribir.</li>
 * </ol>
 */
public final class ValidadorDeSeguimiento {

    public static final int TOPE_AJUSTE = 10;
    /** El mensaje normal del bot admite 1024 caracteres. */
    public static final int LARGO_MAXIMO = 1000;
    public static final String PLANTILLA = "seguimiento_interes";

    private static final Pattern CORREO = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern POSIBLE_TELEFONO = Pattern.compile("\\+?\\d(?:[ .-]?\\d){8,}");
    /** Lo que sería una oferta comercial en un mensaje que solo debe agradecer. */
    private static final Pattern OFERTA = Pattern.compile(
            "\\bs/|\\bsoles\\b|\\bprecio\\b|\\binscrib\\w*|\\binscripci\\w*|\\boferta\\b|\\bdescuento\\b|\\bpromo\\w*|https?://|www\\.");

    public enum Modalidad { TEXTO, PLANTILLA }

    /**
     * Lo que se sabe del interesado y del canal.
     *
     * @param nombre             primer nombre
     * @param mensajesDeLaPersona lo que la persona escribió (solo ENTRANTE), del conjunto que se le dio a la IA
     * @param eventosPermitidos  los otros eventos de la misma marca que se le pueden ofrecer
     */
    public record Contexto(String nombre, boolean pagoPendiente, boolean ventanaAbierta, boolean plantillaAprobada,
                           List<String> mensajesDeLaPersona, Set<UUID> eventosPermitidos) {
        public Contexto {
            mensajesDeLaPersona = List.copyOf(mensajesDeLaPersona);
            eventosPermitidos = Set.copyOf(eventosPermitidos);
        }
    }

    public record EtiquetaPropuesta(String codigo, String frase) {
    }

    public record AjustePropuesto(int puntos, String motivo, String frase) {
    }

    /** Lo que devolvió la IA, tal cual. */
    public record Propuesta(List<EtiquetaPropuesta> etiquetas, AjustePropuesto ajuste, String borrador,
                            UUID eventoOfrecidoId) {
        public Propuesta {
            etiquetas = etiquetas == null ? List.of() : List.copyOf(etiquetas);
        }
    }

    public record EtiquetaValida(Etiqueta etiqueta, String frase) {
    }

    /**
     * Lo que queda dado por bueno.
     *
     * @param ajuste          0 si no hubo o se rechazó
     * @param borrador        {@code null} si no se debe proponer escribir (bloqueado, sin plantilla, texto inválido)
     * @param verificarPago   el caso queda marcado para que el equipo revise el pago
     * @param eventoOfrecidoId el otro evento que ofrece el borrador, ya permitido
     * @param validacion      lo que se muestra: el resultado y la regla más grave que falló
     */
    public record Revisado(List<EtiquetaValida> etiquetas, int ajuste, String motivoAjuste, String borrador,
                           Modalidad modalidad, boolean verificarPago, UUID eventoOfrecidoId, boolean bloqueado,
                           String motivoBloqueo, ResultadoValidacion resultado, ReglaDeSeguimiento regla, String detalle) {
        public Revisado {
            etiquetas = List.copyOf(etiquetas);
        }

        public boolean tiene(Etiqueta e) {
            return etiquetas.stream().anyMatch(x -> x.etiqueta() == e);
        }
    }

    public Revisado revisar(Propuesta propuesta, Contexto contexto) {
        Set<ReglaDeSeguimiento> falladas = new LinkedHashSet<>();
        List<String> detalles = new ArrayList<>();

        // 1. Etiquetas: del conjunto cerrado y con una frase real de la persona.
        List<EtiquetaValida> etiquetas = new ArrayList<>();
        for (EtiquetaPropuesta e : propuesta.etiquetas()) {
            var conocida = Etiqueta.deCodigo(e.codigo());
            if (conocida.isEmpty()) {
                falladas.add(ReglaDeSeguimiento.ETIQUETA_SIN_FRASE_REAL);
                detalles.add("Etiqueta que no existe: se descartó");
            } else if (!fraseReal(e.frase(), contexto.mensajesDeLaPersona())) {
                falladas.add(ReglaDeSeguimiento.ETIQUETA_SIN_FRASE_REAL);
                detalles.add("«" + conocida.get().texto() + "» no cita una frase de la conversación: se descartó");
            } else if (etiquetas.stream().noneMatch(x -> x.etiqueta() == conocida.get())) {
                etiquetas.add(new EtiquetaValida(conocida.get(), e.frase().strip()));
            }
        }

        // 2. Ajuste: dentro del tope, con motivo y con una frase real.
        int ajuste = 0;
        String motivoAjuste = null;
        AjustePropuesto a = propuesta.ajuste();
        if (a != null && a.puntos() != 0) {
            if (Math.abs(a.puntos()) > TOPE_AJUSTE) {
                falladas.add(ReglaDeSeguimiento.AJUSTE_FUERA_DE_TOPE);
                detalles.add("El ajuste pasaba de ±" + TOPE_AJUSTE + " puntos: no se aplicó");
            } else if (a.motivo() == null || a.motivo().isBlank() || !fraseReal(a.frase(), contexto.mensajesDeLaPersona())) {
                falladas.add(ReglaDeSeguimiento.AJUSTE_SIN_FRASE_REAL);
                detalles.add("El ajuste no traía motivo y una frase real: no se aplicó");
            } else {
                ajuste = a.puntos();
                motivoAjuste = a.motivo().strip();
            }
        }

        boolean tiene = etiquetas.stream().map(EtiquetaValida::etiqueta).anyMatch(e -> e == Etiqueta.PIDIO_NO_CONTACTO);

        // 3. «No me escriban»: bloqueado, sin borrador y sin ajuste que lo suba en la lista.
        if (tiene) {
            falladas.add(ReglaDeSeguimiento.NO_CONTACTO);
            return cerrar(etiquetas, 0, null, null, null, false, null, true,
                    "Pidió que no le escriban: no se le escribe", falladas, detalles);
        }

        boolean yaPago = etiquetas.stream().anyMatch(e -> e.etiqueta() == Etiqueta.DICE_QUE_YA_PAGO);
        boolean verificarPago = false;
        String borrador = propuesta.borrador() == null ? null : propuesta.borrador().strip();
        UUID eventoOfrecido = propuesta.eventoOfrecidoId();

        if (yaPago && contexto.pagoPendiente()) {
            // 4. «Ya pagué» con el pago pendiente: amable, sin discusión, sin oferta, y el equipo verifica el pago.
            verificarPago = true;
            eventoOfrecido = null;
            if (!contexto.ventanaAbierta()) {
                // Decisión del 11/11/2026: pasadas las 24 h no sale nada (ni siquiera la plantilla comercial); el equipo verifica el pago.
                falladas.add(ReglaDeSeguimiento.YA_PAGO_FUERA_DE_VENTANA);
                detalles.add("Dice que ya pagó y pasaron las 24 h: no se envía nada, verifica el pago");
                borrador = null;
            } else {
                String fijo = textoYaPago(contexto.nombre());
                if (borrador != null && (!normalizar(borrador).equals(normalizar(fijo)) || OFERTA.matcher(normalizar(borrador)).find())) {
                    falladas.add(ReglaDeSeguimiento.YA_PAGO_SIN_OFERTA);
                    detalles.add("Dice que ya pagó: se usó el texto fijo, sin oferta");
                }
                borrador = fijo;
            }
        } else if (borrador != null) {
            // 5. El borrador: sin datos personales, de largo posible y con un evento permitido.
            if (tieneDatoPersonal(borrador)) {
                falladas.add(ReglaDeSeguimiento.BORRADOR_INVALIDO);
                detalles.add("El borrador traía un teléfono o un correo: no se propone");
                borrador = null;
            } else if (borrador.length() > LARGO_MAXIMO) {
                falladas.add(ReglaDeSeguimiento.BORRADOR_INVALIDO);
                detalles.add("El borrador pasa de " + LARGO_MAXIMO + " caracteres: no se propone");
                borrador = null;
            } else if (eventoOfrecido != null && !contexto.eventosPermitidos().contains(eventoOfrecido)) {
                falladas.add(ReglaDeSeguimiento.EVENTO_NO_PERMITIDO);
                detalles.add("Ofrecía un evento que no es de la marca o que ya se le ofreció: no se propone");
                borrador = null;
                eventoOfrecido = null;
            }
        }
        if (borrador == null || borrador.isBlank()) {
            borrador = null;
            eventoOfrecido = null;
        }

        // 6. Fuera de las 24 h solo sale la plantilla aprobada.
        Modalidad modalidad = contexto.ventanaAbierta() ? Modalidad.TEXTO : Modalidad.PLANTILLA;
        if (borrador != null && modalidad == Modalidad.PLANTILLA && !contexto.plantillaAprobada()) {
            falladas.add(ReglaDeSeguimiento.SIN_PLANTILLA_APROBADA);
            detalles.add("Pasaron las 24 h y la plantilla «" + PLANTILLA + "» no está aprobada: no se propone escribir");
            borrador = null;
            eventoOfrecido = null;
        }

        // Casos que una persona debe mirar antes de escribirles.
        for (EtiquetaValida e : etiquetas) {
            if (e.etiqueta() == Etiqueta.MOLESTO || e.etiqueta() == Etiqueta.QUIERE_HABLAR_CON_PERSONA
                    || e.etiqueta() == Etiqueta.PROBLEMA_CON_PAGO) {
                falladas.add(ReglaDeSeguimiento.REQUIERE_PERSONA);
                break;
            }
        }
        return cerrar(etiquetas, ajuste, motivoAjuste, borrador, modalidad, verificarPago, eventoOfrecido, false, null,
                falladas, detalles);
    }

    /** El texto fijo y amable de «ya pagué» (D-04). */
    public static String textoYaPago(String nombre) {
        String n = nombre == null || nombre.isBlank() ? "" : ", " + nombre.strip();
        return "¡Gracias" + n + "! Estamos validando tu pago y te confirmamos apenas se refleje.";
    }

    private static Revisado cerrar(List<EtiquetaValida> etiquetas, int ajuste, String motivoAjuste, String borrador,
                                   Modalidad modalidad, boolean verificarPago, UUID evento, boolean bloqueado,
                                   String motivoBloqueo, Set<ReglaDeSeguimiento> falladas, List<String> detalles) {
        ReglaDeSeguimiento decisiva = falladas.stream().filter(r -> r.resultado() == ResultadoValidacion.BLOQUEADO)
                .findFirst().or(() -> falladas.stream().findFirst()).orElse(null);
        ResultadoValidacion resultado = decisiva == null ? ResultadoValidacion.AUTOMATICO : decisiva.resultado();
        ReglaDeSeguimiento regla = decisiva == null ? ReglaDeSeguimiento.OK : decisiva;
        String detalle = detalles.isEmpty() ? null : String.join("; ", detalles);
        return new Revisado(etiquetas, ajuste, motivoAjuste, borrador, modalidad, verificarPago, evento, bloqueado,
                motivoBloqueo, resultado, regla, detalle);
    }

    // ----------------------------------------------------------------- frases

    /** La frase aparece, sin importar mayúsculas, tildes ni espacios de más, en algún mensaje de la persona. */
    public static boolean fraseReal(String frase, List<String> mensajesDeLaPersona) {
        if (frase == null) {
            return false;
        }
        String f = normalizar(frase);
        if (f.length() < 3) {
            return false;
        }
        for (String m : mensajesDeLaPersona) {
            if (normalizar(m).contains(f)) {
                return true;
            }
        }
        return false;
    }

    public static boolean tieneDatoPersonal(String texto) {
        if (CORREO.matcher(texto).find()) {
            return true;
        }
        var m = POSIBLE_TELEFONO.matcher(texto);
        while (m.find()) {
            if (m.group().chars().filter(Character::isDigit).count() >= 9) {
                return true;
            }
        }
        return false;
    }

    static String normalizar(String s) {
        if (s == null) {
            return "";
        }
        String sinTildes = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return sinTildes.toLowerCase(Locale.ROOT).replaceAll("[\\s\\u00a0]+", " ").strip();
    }
}
