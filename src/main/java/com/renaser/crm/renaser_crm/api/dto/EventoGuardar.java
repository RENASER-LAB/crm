package com.renaser.crm.renaser_crm.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;

/**
 * Alta o edición de un evento. Para crear basta el {@code nombre}: sin {@code slug} sale del nombre,
 * sin {@code mensajeria} toma la secuencia por defecto (y en la edición deja la que había), y los
 * días y el lugar pueden llegar después (o con las campañas).
 *
 * <p> En la edición se ignoran {@code slug} y {@code dias}: el slug está en
 * enlaces ya repartidos y los días tienen sus propias rutas.
 *
 * <p>{@code publicado} ausente: al crear, sin publicar; al editar, como estaba.
 *
 * <p>{@code plantillas} ausente deja las que había.
 *
 * <p>{@code inscripcionWhatsapp} ausente deja lo que había: una consola vieja (en caché de la PWA) que no
 * conoce el campo no puede apagarla sin querer, ni recibir un 400 al guardar.
 *
 * <p>{@code quienDirige} y {@code quienDirigeRol} (V37, specs/011): ausentes, como estaban.
 *
 * <p>{@code numeros} (V51, specs/025): los números de WhatsApp que atienden el evento, el primero es el de los
 * enlaces. Ausente deja los que había (una consola vieja no los borra sin querer); vacía es 400
 * {@code evento_sin_numeros}; un id que el bot no conoce, 422 {@code numero_desconocido}. Al crear sin {@code numeros},
 * se proponen los de la marca (spec 029) y, si no tiene, queda el principal.
 *
 * <p>{@code marcaId} (V59, spec 029): la marca organizadora, solo al crear; ausente = Paraíso Renaser (la consola
 * siempre la manda). En la edición se ignora. 422 {@code marca_desconocida} si no existe; 409 {@code marca_archivada}.
 */
public record EventoGuardar(String slug, @NotBlank String nombre, String descripcion, Boolean publicado,
                            @Valid Lugar lugar, @Valid Mensajeria mensajeria,
                            List<Info> info, @Valid List<DiaGuardar> dias, Boolean inscripcionWhatsapp,
                            Plantillas plantillas, String quienDirige, String quienDirigeRol,
                            List<UUID> numeros, UUID marcaId) {

    /** Sin marca (spec 029): la forma de antes de la fase 2; el evento nace en Paraíso Renaser. */
    public EventoGuardar(String slug, String nombre, String descripcion, Boolean publicado, Lugar lugar,
                         Mensajeria mensajeria, List<Info> info, List<DiaGuardar> dias, Boolean inscripcionWhatsapp,
                         Plantillas plantillas, String quienDirige, String quienDirigeRol, List<UUID> numeros) {
        this(slug, nombre, descripcion, publicado, lugar, mensajeria, info, dias, inscripcionWhatsapp, plantillas,
                quienDirige, quienDirigeRol, numeros, null);
    }

    /** Sin números: la forma de antes de V51. */
    public EventoGuardar(String slug, String nombre, String descripcion, Boolean publicado, Lugar lugar,
                         Mensajeria mensajeria, List<Info> info, List<DiaGuardar> dias, Boolean inscripcionWhatsapp,
                         Plantillas plantillas, String quienDirige, String quienDirigeRol) {
        this(slug, nombre, descripcion, publicado, lugar, mensajeria, info, dias, inscripcionWhatsapp, plantillas,
                quienDirige, quienDirigeRol, null, null);
    }

    /** Las cinco de antes, para quien construye la petición sin plantillas. */
    public EventoGuardar(String slug, String nombre, String descripcion, Boolean publicado, Lugar lugar,
                         Mensajeria mensajeria, List<Info> info, List<DiaGuardar> dias, Boolean inscripcionWhatsapp) {
        this(slug, nombre, descripcion, publicado, lugar, mensajeria, info, dias, inscripcionWhatsapp, null);
    }

    /** Sin quién dirige: la forma de antes de V37. */
    public EventoGuardar(String slug, String nombre, String descripcion, Boolean publicado, Lugar lugar,
                         Mensajeria mensajeria, List<Info> info, List<DiaGuardar> dias, Boolean inscripcionWhatsapp,
                         Plantillas plantillas) {
        this(slug, nombre, descripcion, publicado, lugar, mensajeria, info, dias, inscripcionWhatsapp, plantillas,
                null, null, null);
    }

    /**
     * La plantilla de cada paso del flujo (V19). Un paso ausente se queda como estaba; en blanco
     * vuelve a la de siempre. Solo vale una plantilla APROBADA en Meta con las variables que ese paso
     * rellena (confirmación 3, recordatorio 4, ubicación 2, entrada 2 con imagen, encuesta 2): si no,
     * {@code 422}.
     */
    public record Plantillas(String confirmacion, String recordatorio, String ubicacion, String qr,
                             String encuesta) {
    }

    public record Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
    }

    /** @param recordarSinConfirmar recordar también a quien tiene entrada y no confirmó; ausente = sin cambios */
    public record Mensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                             int topeMensajesDia, int cierreRegistroMin, Boolean recordarSinConfirmar) {
    }

    public record Info(@NotBlank String tipo, String texto) {
    }
}
