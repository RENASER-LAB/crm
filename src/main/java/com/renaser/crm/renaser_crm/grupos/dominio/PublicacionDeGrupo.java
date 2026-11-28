package com.renaser.crm.renaser_crm.grupos.dominio;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Una publicación del calendario de un grupo (spec 044, G1): campaña, grupo, hora, tipo, de 1 a 3 redacciones (G9) y, si no es texto, la
 * pieza de la biblioteca. {@code revision} sube en cada cambio; el bot informa el avance con las fechas de entrega, recordatorio, aviso
 * al jefe y publicación.
 */
public record PublicacionDeGrupo(UUID id, UUID campanaId, UUID grupoId, Instant programadaPara, TipoDePublicacion tipo,
                                 List<String> redacciones, UUID materialId, EstadoDePublicacion estado, Instant entregadaEn,
                                 Instant recordadaEn, Instant avisadaJefeEn, Instant publicadaEn, String publicadaPor,
                                 String creadaPor, long revision) {

    public static final int REDACCIONES_MAX = 3;
    public static final int LARGO_MAX = 1024;

    public PublicacionDeGrupo {
        redacciones = List.copyOf(redacciones);
    }

    /** Lo que no vale, un mensaje en llano por campo; vacío si todo está bien. Es la única puerta de entrada de estos datos. */
    public static Map<String, String> errores(TipoDePublicacion tipo, List<String> redacciones, UUID materialId, Instant hora) {
        Map<String, String> errores = new LinkedHashMap<>();
        if (hora == null) {
            errores.put("programadaPara", "Elige el día y la hora de la publicación.");
        }
        if (tipo == null) {
            errores.put("tipo", "Elige qué se publica: texto, imagen o audio.");
        } else if (tipo.llevaPieza() && materialId == null) {
            errores.put("materialId", "Elige la " + (tipo == TipoDePublicacion.IMAGEN ? "imagen" : "nota de voz") + " de la biblioteca.");
        } else if (!tipo.llevaPieza() && materialId != null) {
            errores.put("materialId", "Un texto no lleva archivo: quita la pieza o cambia el tipo.");
        }
        if (redacciones == null || redacciones.isEmpty() || redacciones.size() > REDACCIONES_MAX) {
            errores.put("redacciones", "Escribe de 1 a 3 redacciones del mensaje.");
        } else if (redacciones.stream().anyMatch(r -> r == null || r.isBlank())) {
            errores.put("redacciones", "Ninguna redacción puede quedar en blanco.");
        } else if (redacciones.stream().anyMatch(r -> r.codePointCount(0, r.length()) > LARGO_MAX)) {
            errores.put("redacciones", "Cada redacción puede tener hasta 1 024 letras.");
        }
        return errores;
    }

    /** El avance del bot no es válido desde el estado que tiene la publicación (por ejemplo, {@code PUBLICADA} no vuelve a {@code ENTREGADA}). */
    public static class TransicionInvalida extends RuntimeException {
        public TransicionInvalida(String mensaje) {
            super(mensaje);
        }
    }

    /**
     * Aplica lo que el bot informa. Vacío = ya estaba registrado (repetir no cambia nada); lanza {@link TransicionInvalida} si el
     * avance no cabe en el estado actual. {@code RECORDADA} y {@code AVISADA_JEFE} solo sellan la hora: la publicación sigue
     * {@code ENTREGADA} hasta que alguien la marca.
     */
    public Optional<PublicacionDeGrupo> avanzar(AvanceDePublicacion avance, Instant ocurrioEn, String por) {
        return switch (avance) {
            case ENTREGADA -> cambiarEstado(EstadoDePublicacion.ENTREGADA, ocurrioEn, null, ocurrioEn, null, null, null);
            case PUBLICADA -> cambiarEstado(EstadoDePublicacion.PUBLICADA, ocurrioEn, por, entregadaEn, recordadaEn, avisadaJefeEn,
                    ocurrioEn);
            case FALLIDA -> cambiarEstado(EstadoDePublicacion.FALLIDA, ocurrioEn, null, entregadaEn, recordadaEn, avisadaJefeEn, null);
            case RECORDADA -> sellar(recordadaEn, ocurrioEn, true);
            case AVISADA_JEFE -> sellar(avisadaJefeEn, ocurrioEn, false);
        };
    }

    private Optional<PublicacionDeGrupo> cambiarEstado(EstadoDePublicacion nuevo, Instant ocurrioEn, String por, Instant entregada,
                                                      Instant recordada, Instant avisada, Instant publicada) {
        if (estado == nuevo) {
            return Optional.empty();
        }
        if (!estado.puedePasarA(nuevo)) {
            throw new TransicionInvalida("Una publicación " + estado + " no puede pasar a " + nuevo + ".");
        }
        return Optional.of(new PublicacionDeGrupo(id, campanaId, grupoId, programadaPara, tipo, redacciones, materialId, nuevo,
                entregada == null ? entregadaEn : entregada, recordada == null ? recordadaEn : recordada,
                avisada == null ? avisadaJefeEn : avisada, publicada == null ? publicadaEn : publicada,
                por == null ? publicadaPor : por, creadaPor, revision + 1));
    }

    private Optional<PublicacionDeGrupo> sellar(Instant yaSellada, Instant ocurrioEn, boolean recordatorio) {
        if (estado != EstadoDePublicacion.ENTREGADA && yaSellada == null) {
            throw new TransicionInvalida("Solo se recuerda o se avisa de una publicación entregada y sin marcar.");
        }
        if (yaSellada != null) {
            return Optional.empty();
        }
        return Optional.of(new PublicacionDeGrupo(id, campanaId, grupoId, programadaPara, tipo, redacciones, materialId, estado,
                entregadaEn, recordatorio ? ocurrioEn : recordadaEn, recordatorio ? avisadaJefeEn : ocurrioEn, publicadaEn,
                publicadaPor, creadaPor, revision + 1));
    }
}
