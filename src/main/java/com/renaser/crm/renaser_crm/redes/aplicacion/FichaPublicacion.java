package com.renaser.crm.renaser_crm.redes.aplicacion;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.renaser.crm.renaser_crm.redes.aplicacion.LectorInstagram.TipoPublicacion;

/**
 * La ficha de una publicación: el panel con sus cifras y su vista previa (specs/008, data-model
 * «Lo que se lee de Meta» y los esquemas del mismo nombre en {@code contracts/redes-fichas-api.yaml}).
 *
 * <p>La regla de todo el archivo es FR-005: <b>lo que Meta no dio no es un 0</b>. Cada {@link Cifra} lleva
 * un valor <b>o</b> un {@link Motivo}, nunca los dos ni ninguno, y cada {@link Desglose} lleva sus partes o
 * su motivo. Los constructores lo comprueban, así que una ficha mal armada no llega a la API.
 *
 * <p>Las fichas van y vuelven por Jackson tal cual: es lo que guarda la copia de {@code redes_copia_detalle}
 * (research R8). Por eso los números se normalizan ({@code Long} los enteros, {@code Double} los
 * decimales): un {@code 1200} guardado vuelve como el mismo {@code 1200}.
 */
public sealed interface FichaPublicacion permits FichaPublicacion.FichaInstagram, FichaPublicacion.FichaFacebook {

    Instant generadoEn();

    /** {@code true} si es la última copia guardada porque Meta falló (FR-007). */
    boolean copia();

    /** Lo que dijo Meta, sin la clave. */
    String copiaMotivo();

    Red red();

    String id();

    /** La misma ficha, marcada como copia guardada: la enseña la caché cuando Meta falla. */
    FichaPublicacion comoCopia(String motivo);

    /**
     * Si alguna cifra o desglose quedó con {@link Motivo#FALLO_META}. Una ficha así no pisa una copia
     * completa (research R8).
     */
    boolean tieneFalloMeta();

    // ------------------------------------------------------------------ las piezas

    enum Red { INSTAGRAM, FACEBOOK }

    /** Por qué una cifra no tiene valor. El texto de cada uno lo pone la consola ({@code core/redes/ficha.ts}). */
    enum Motivo {
        /** Meta no la da para ese tipo de publicación (el perfil de un reel). */
        TIPO,
        /** Meta no la da en esa red (los guardados de Facebook). */
        RED,
        /** Publicación de más de dos años, o anterior a la cuenta profesional. */
        ANTIGUEDAD,
        /** Falta un permiso: la tarea ANALYZE de la página, o el de gestión de los reels de Facebook. */
        PERMISO,
        /** Los desgloses demográficos, que Meta solo da desde 100 personas. */
        MINIMO_PERSONAS,
        /** Un grupo de métricas falló o vino vacío; {@code detalle} lleva el mensaje de Meta sin la clave. */
        FALLO_META,
        /** Una publicación compartida de otra página (FR-023). */
        COMPARTIDA,
        /** Espectadores de una página en 14 o 30 días (FR-029). */
        PERIODO,
        /**
         * Meta responde sin el dato y es su respuesta normal: el «Fatal» 2207086 de {@code facebook_views}
         * cuando no se publicó también en Facebook, o los seguidores por país vacíos (sondeo T008).
         */
        SIN_DATO,
        /** El nombre de la cifra en Meta todavía no se vio en una respuesta real (clics en el enlace, V3). */
        SIN_CONFIRMAR
    }

    /** Lo que la ficha explica en una línea cada uno. El de menos de 48 horas lo calcula la consola. */
    enum AvisoFicha {
        ANTIGUA_SIN_ESTADISTICAS,
        COMPARTIDA,
        SIN_PERMISO_ESTADISTICAS,
        ME_GUSTA_OCULTOS,
        IMAGEN_NO_DISPONIBLE,
        REEL_SIN_PERMISO_DE_GESTION
    }

    enum TipoMedio { IMAGEN, VIDEO }

    /**
     * El tipo de una publicación de Facebook, del primer adjunto (research R9): {@code photo},
     * {@code cover_photo}, {@code profile_media} y {@code album} son FOTO; {@code video_inline}, {@code video}
     * o {@code status_type=added_video}, VIDEO; {@code event}, EVENTO; {@code share}, ENLACE; sin adjunto,
     * TEXTO; cualquier otro, OTRO. El lector real no da REEL hasta ver uno en una respuesta (sondeo V7).
     */
    enum TipoFacebook { FOTO, VIDEO, REEL, ENLACE, EVENTO, TEXTO, OTRO }

    /**
     * Una cifra: un valor <b>o</b> un motivo (FR-005).
     *
     * @param valor        entero salvo los porcentajes; los tiempos, en milisegundos
     * @param conPromocion solo Instagram (FR-015): el total con la promoción, si Meta lo da y es distinto
     * @param detalle      el mensaje de Meta sin la clave, o qué falta; solo con motivo
     */
    record Cifra(Number valor, Number conPromocion, Motivo motivo, String detalle) {

        public Cifra {
            valor = normalizar(valor);
            conPromocion = normalizar(conPromocion);
            if ((valor == null) == (motivo == null)) {
                throw new IllegalArgumentException("Una cifra lleva un valor o un motivo, nunca los dos ni ninguno.");
            }
            if (conPromocion != null && valor == null) {
                throw new IllegalArgumentException("El total con la promoción va junto al valor orgánico.");
            }
            if (detalle != null && motivo == null) {
                throw new IllegalArgumentException("El detalle explica un motivo: sin motivo no hay detalle.");
            }
        }

        public static Cifra de(Number valor) {
            return new Cifra(Objects.requireNonNull(valor, "valor"), null, null, null);
        }

        /** El orgánico y, si es distinto, el total con la promoción (FR-015). */
        public static Cifra organicoYPromocion(Number organico, Number total) {
            Number t = normalizar(total);
            return new Cifra(Objects.requireNonNull(organico, "organico"),
                    t == null || t.equals(normalizar(organico)) ? null : t, null, null);
        }

        public static Cifra noDisponible(Motivo motivo) {
            return noDisponible(motivo, null);
        }

        public static Cifra noDisponible(Motivo motivo, String detalle) {
            return new Cifra(null, null, Objects.requireNonNull(motivo, "motivo"), detalle);
        }

        /** El valor si Meta lo dio; si no, el motivo. */
        public static Cifra deOSino(Number valor, Motivo motivo, String detalle) {
            return valor != null ? de(valor) : noDisponible(motivo, detalle);
        }
    }

    /** Una parte de un desglose: {@code like}, {@code F.25-34}, {@code PE}, {@code seguidores}… */
    record Parte(String clave, Number valor) {

        public Parte {
            Objects.requireNonNull(clave, "clave");
            valor = Objects.requireNonNull(normalizar(valor), "valor");
        }
    }

    /**
     * Un desglose: sus partes de mayor a menor, o el motivo por el que no las hay. Una lista vacía sin
     * motivo quiere decir que Meta respondió y no hubo nada (por ejemplo, ninguna reacción).
     */
    record Desglose(List<Parte> partes, Motivo motivo, String detalle) {

        public Desglose {
            partes = partes == null ? List.of() : List.copyOf(partes);
            if (motivo != null && !partes.isEmpty()) {
                throw new IllegalArgumentException("Un desglose lleva sus partes o un motivo, no los dos.");
            }
            if (detalle != null && motivo == null) {
                throw new IllegalArgumentException("El detalle explica un motivo: sin motivo no hay detalle.");
            }
        }

        /** Las partes, ordenadas de mayor a menor (las iguales, en el orden en que llegan). */
        public static Desglose de(List<Parte> partes) {
            List<Parte> ordenadas = new ArrayList<>(partes);
            ordenadas.sort(Comparator.comparingDouble((Parte p) -> p.valor().doubleValue()).reversed());
            return new Desglose(ordenadas, null, null);
        }

        public static Desglose de(Map<String, ? extends Number> partes) {
            return de(partes.entrySet().stream().map(e -> new Parte(e.getKey(), e.getValue())).toList());
        }

        public static Desglose noDisponible(Motivo motivo, String detalle) {
            return new Desglose(List.of(), Objects.requireNonNull(motivo, "motivo"), detalle);
        }
    }

    /**
     * Una imagen o un video de la vista previa.
     *
     * @param url       firmada por Meta: caduca. Nula si Meta no la da (derechos de autor)
     * @param miniatura solo videos
     */
    record Medio(TipoMedio tipo, String url, String miniatura) {

        public Medio {
            Objects.requireNonNull(tipo, "tipo");
        }
    }

    /** El público de las visualizaciones (Facebook, en la ficha y en el resumen de la página). */
    record Publico(Desglose seguidoresFrenteAOtros, Desglose organicoFrenteAAnuncios) {
    }

    // ------------------------------------------------------------------ Instagram

    /**
     * {@code vistasEnFacebook} es {@code facebook_views}, en todos los tipos (decisión del dueño del 12/10: el
     * sondeo la vio responder en una imagen publicada también en Facebook). Si no se publicó allí, Meta da
     * el «Fatal» 2207086 y la cifra lleva el motivo {@link Motivo#SIN_DATO}.
     */
    record ResumenInstagram(Cifra visualizaciones, Cifra alcance, Cifra interacciones, Cifra toquesEnlaceBio,
                            Cifra seguidores, Cifra vistasEnFacebook) {
    }

    record InteraccionesInstagram(Cifra meGusta, Cifra comentarios, Cifra compartidos, Cifra guardados,
                                  Cifra reposts) {
    }

    record PerfilInstagram(Cifra visitas, Desglose acciones) {
    }

    /**
     * Solo reels. Los tiempos, en milisegundos; {@code saltadoEn3s} es un porcentaje, como lo da Meta (83.3).
     * Las vistas en Facebook ya no van aquí sino en {@link ResumenInstagram}, porque valen para todos los tipos.
     */
    record ReproduccionInstagram(Cifra tiempoMedio, Cifra tiempoTotal, Cifra saltadoEn3s) {
    }

    /**
     * La ficha de una publicación de Instagram (historia 1; FR-011 a FR-016).
     *
     * @param red          siempre {@link Red#INSTAGRAM}
     * @param texto        el texto completo; la consola lo pinta como texto
     * @param medios       uno, o los del carrusel en orden
     * @param reproduccion solo reels; nula en los demás
     */
    record FichaInstagram(
            Instant generadoEn,
            boolean copia,
            String copiaMotivo,
            Red red,
            String id,
            String igId,
            String usuario,
            TipoPublicacion tipo,
            Instant publicadaEn,
            String enlace,
            String texto,
            List<Medio> medios,
            ResumenInstagram resumen,
            InteraccionesInstagram interacciones,
            PerfilInstagram perfil,
            ReproduccionInstagram reproduccion,
            List<AvisoFicha> avisos) implements FichaPublicacion {

        public FichaInstagram {
            red = Red.INSTAGRAM;
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(tipo, "tipo");
            Objects.requireNonNull(resumen, "resumen");
            Objects.requireNonNull(interacciones, "interacciones");
            Objects.requireNonNull(perfil, "perfil");
            medios = medios == null ? List.of() : List.copyOf(medios);
            avisos = avisos == null ? List.of() : List.copyOf(avisos);
        }

        @Override
        public FichaInstagram comoCopia(String motivo) {
            return new FichaInstagram(generadoEn, true, motivo, red, id, igId, usuario, tipo, publicadaEn, enlace,
                    texto, medios, resumen, interacciones, perfil, reproduccion, avisos);
        }

        @Override
        public boolean tieneFalloMeta() {
            List<Object> todo = new ArrayList<>(Arrays.asList(resumen.visualizaciones(), resumen.alcance(),
                    resumen.interacciones(), resumen.toquesEnlaceBio(), resumen.seguidores(),
                    resumen.vistasEnFacebook(), interacciones.meGusta(), interacciones.comentarios(),
                    interacciones.compartidos(), interacciones.guardados(), interacciones.reposts(), perfil.visitas(),
                    perfil.acciones()));
            if (reproduccion != null) {
                todo.addAll(Arrays.asList(reproduccion.tiempoMedio(), reproduccion.tiempoTotal(),
                        reproduccion.saltadoEn3s()));
            }
            return algunFalloMeta(todo);
        }
    }

    // ------------------------------------------------------------------ Facebook

    /** {@code interacciones} es la suma de reacciones, comentarios y compartidos (FR-021). */
    record ResumenFacebook(Cifra visualizaciones, Cifra espectadores, Cifra interacciones, Cifra clicsEnlace,
                           Cifra clicsTotal) {
    }

    /** {@code guardados} y {@code seguidores} llevan siempre el motivo {@link Motivo#RED}. */
    record InteraccionesFacebook(Desglose reacciones, Cifra comentarios, Cifra compartidos, Cifra guardados,
                                 Cifra seguidores) {
    }

    /** Solo videos y reels. Los desgloses son de «tiempo visto» (FR-022). */
    record ReproduccionFacebook(Cifra tiempoMedio, Cifra reproducciones3s, Cifra tiempoTotal,
                                Desglose tiempoPorEdadYSexo, Desglose tiempoPorPais) {
    }

    /**
     * La ficha de una publicación de Facebook (historia 3; FR-021 a FR-023).
     *
     * @param red          siempre {@link Red#FACEBOOK}
     * @param compartida   si es una publicación compartida de otra página
     * @param reproduccion solo videos y reels; nula en los demás
     */
    record FichaFacebook(
            Instant generadoEn,
            boolean copia,
            String copiaMotivo,
            Red red,
            String id,
            String paginaId,
            String paginaNombre,
            TipoFacebook tipo,
            Instant publicadaEn,
            String enlace,
            String texto,
            List<Medio> medios,
            boolean compartida,
            ResumenFacebook resumen,
            Publico publico,
            InteraccionesFacebook interacciones,
            ReproduccionFacebook reproduccion,
            List<AvisoFicha> avisos) implements FichaPublicacion {

        public FichaFacebook {
            red = Red.FACEBOOK;
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(paginaId, "paginaId");
            Objects.requireNonNull(tipo, "tipo");
            Objects.requireNonNull(resumen, "resumen");
            Objects.requireNonNull(publico, "publico");
            Objects.requireNonNull(interacciones, "interacciones");
            medios = medios == null ? List.of() : List.copyOf(medios);
            avisos = avisos == null ? List.of() : List.copyOf(avisos);
        }

        @Override
        public FichaFacebook comoCopia(String motivo) {
            return new FichaFacebook(generadoEn, true, motivo, red, id, paginaId, paginaNombre, tipo, publicadaEn,
                    enlace, texto, medios, compartida, resumen, publico, interacciones, reproduccion, avisos);
        }

        @Override
        public boolean tieneFalloMeta() {
            List<Object> todo = new ArrayList<>(Arrays.asList(resumen.visualizaciones(), resumen.espectadores(),
                    resumen.interacciones(), resumen.clicsEnlace(), resumen.clicsTotal(),
                    publico.seguidoresFrenteAOtros(), publico.organicoFrenteAAnuncios(), interacciones.reacciones(),
                    interacciones.comentarios(), interacciones.compartidos(), interacciones.guardados(),
                    interacciones.seguidores()));
            if (reproduccion != null) {
                todo.addAll(Arrays.asList(reproduccion.tiempoMedio(), reproduccion.reproducciones3s(),
                        reproduccion.tiempoTotal(), reproduccion.tiempoPorEdadYSexo(), reproduccion.tiempoPorPais()));
            }
            return algunFalloMeta(todo);
        }
    }

    // ------------------------------------------------------------------ ayudas

    /** Si alguna de estas cifras o desgloses (los nulos no cuentan) lleva {@link Motivo#FALLO_META}. */
    private static boolean algunFalloMeta(List<Object> piezas) {
        for (Object pieza : piezas) {
            Motivo motivo = switch (pieza) {
                case Cifra c -> c.motivo();
                case Desglose d -> d.motivo();
                case null, default -> null;
            };
            if (motivo == Motivo.FALLO_META) return true;
        }
        return false;
    }

    /**
     * {@code Long} los enteros y {@code Double} los decimales, para que una cifra vaya y vuelva por Jackson
     * igual (Jackson lee un {@code 1200} como {@code Integer}). Nunca un número que no lo es.
     */
    private static Number normalizar(Number numero) {
        return switch (numero) {
            case null -> null;
            case Double d -> finito(d);
            case Float f -> finito(f.doubleValue());
            case BigDecimal b -> b.stripTrailingZeros().scale() <= 0 ? (Number) b.longValueExact() : finito(b.doubleValue());
            default -> numero.longValue();
        };
    }

    private static Double finito(double d) {
        if (!Double.isFinite(d)) throw new IllegalArgumentException("Una cifra tiene que ser un número.");
        return d;
    }
}
