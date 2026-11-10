package com.renaser.crm.renaser_crm.api.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/** Todo lo que la pantalla de un evento muestra y edita. */
public record EventoDetalle(UUID id, String slug, String nombre, String descripcion, boolean publicado,
                            Lugar lugar, List<Dia> dias, Mensajeria mensajeria, List<Info> info,
                            Plantillas plantillas, String enlaceRegistro, boolean inscripcionWhatsapp,
                            String quienDirige, String quienDirigeRol, List<Numero> numeros,
                            boolean archivado, UUID marcaId, String marcaNombre) {

    /** Sin la marca (V59, spec 029): la forma de antes de la fase 2. */
    public EventoDetalle(UUID id, String slug, String nombre, String descripcion, boolean publicado, Lugar lugar,
                         List<Dia> dias, Mensajeria mensajeria, List<Info> info, Plantillas plantillas,
                         String enlaceRegistro, boolean inscripcionWhatsapp, String quienDirige,
                         String quienDirigeRol, List<Numero> numeros, boolean archivado) {
        this(id, slug, nombre, descripcion, publicado, lugar, dias, mensajeria, info, plantillas, enlaceRegistro,
                inscripcionWhatsapp, quienDirige, quienDirigeRol, numeros, archivado, null, null);
    }

    /** Sin el dato de archivado (V57, spec 030): un evento activo. */
    public EventoDetalle(UUID id, String slug, String nombre, String descripcion, boolean publicado, Lugar lugar,
                         List<Dia> dias, Mensajeria mensajeria, List<Info> info, Plantillas plantillas,
                         String enlaceRegistro, boolean inscripcionWhatsapp, String quienDirige,
                         String quienDirigeRol, List<Numero> numeros) {
        this(id, slug, nombre, descripcion, publicado, lugar, dias, mensajeria, info, plantillas, enlaceRegistro,
                inscripcionWhatsapp, quienDirige, quienDirigeRol, numeros, false);
    }

    /** Sin números: la forma de antes de V51. */
    public EventoDetalle(UUID id, String slug, String nombre, String descripcion, boolean publicado, Lugar lugar,
                         List<Dia> dias, Mensajeria mensajeria, List<Info> info, Plantillas plantillas,
                         String enlaceRegistro, boolean inscripcionWhatsapp, String quienDirige,
                         String quienDirigeRol) {
        this(id, slug, nombre, descripcion, publicado, lugar, dias, mensajeria, info, plantillas, enlaceRegistro,
                inscripcionWhatsapp, quienDirige, quienDirigeRol, List.of(), false);
    }

    /**
     * Un número de WhatsApp que atiende el evento (V51, specs/025), en su orden; el primero es el de los enlaces. Sin
     * ninguno, el evento es del principal.
     */
    public record Numero(UUID cuentaId, String nombre, String numeroVisible) {
    }

    /** Sin quién dirige: la forma de antes de V37 (specs/011). */
    public EventoDetalle(UUID id, String slug, String nombre, String descripcion, boolean publicado, Lugar lugar,
                         List<Dia> dias, Mensajeria mensajeria, List<Info> info, Plantillas plantillas,
                         String enlaceRegistro, boolean inscripcionWhatsapp) {
        this(id, slug, nombre, descripcion, publicado, lugar, dias, mensajeria, info, plantillas, enlaceRegistro,
                inscripcionWhatsapp, null, null, List.of(), false);
    }

    public record Lugar(String sede, String direccion, String mapsUrl, Double lat, Double lng) {
    }

    /**
     * {@code sede}…{@code lng}: el lugar propio del día tal como se cargó ({@code null} si no tiene y
     * es en el del evento). {@code lugarPropio} lo dice sin tener que mirar los campos.
     */
    public record Dia(UUID id, LocalDate fecha,
                      @JsonFormat(pattern = "HH:mm") LocalTime inicio,
                      @JsonFormat(pattern = "HH:mm") LocalTime fin,
                      long inscritos, String sede, String direccion, String mapsUrl, Double lat, Double lng,
                      boolean lugarPropio) {

        public Dia(UUID id, LocalDate fecha, LocalTime inicio, LocalTime fin, long inscritos) {
            this(id, fecha, inicio, fin, inscritos, null, null, null, null, null, false);
        }
    }

    /**
     * @param origen               de dónde sale hoy: {@code CRM}, {@code VAULT} o {@code DEFECTO}
     * @param recordarSinConfirmar recordatorios, ubicación y encuesta también para quien tiene entrada y no confirmó
     */
    public record Mensajeria(List<Integer> recordatoriosMin, int qrMin, int encuestaPostMin,
                             int topeMensajesDia, int cierreRegistroMin, String origen,
                             boolean recordarSinConfirmar) {
    }

    public record Info(String tipo, String texto) {
    }

    public record Plantillas(String confirmacion, String recordatorio, String ubicacion, String qr,
                             String encuesta) {
    }
}
