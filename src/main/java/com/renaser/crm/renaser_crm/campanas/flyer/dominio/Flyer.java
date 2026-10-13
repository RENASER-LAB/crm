package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import com.renaser.crm.renaser_crm.shared.EntidadBase;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * El flyer de una campaña (specs/003, data-model.md): uno por campaña, con lo que no cambia de
 * versión a versión. La foto, el fondo, los días anunciados, el ponente y la última descarga. Desde
 * V22, también el rol de quien da la sesión, los cupos y la modalidad, que pinta el diseño dorado
 * (FR-039). Desde V25, la imagen que usa: la foto subida o la imagen con IA (specs/005, FR-130).
 *
 * <p>Las reglas que también guarda V21 como {@code CHECK} se comprueban aquí antes, para que el
 * error diga qué falla en vez de llegar como una violación de la base. Lo que depende de otras
 * tablas (que los días sean de la campaña, que la versión en uso no esté bloqueada) lo comprueban
 * los servicios.
 */
@Entity
@Table(name = "flyer")
@AttributeOverride(name = "id", column = @Column(name = "campana_id"))
public class Flyer extends EntidadBase {

    /** Dónde se centra la foto al recortarla para cada formato. */
    public enum Foco { IZQUIERDA, CENTRO, DERECHA }

    /** Cómo es el evento, para la tarjeta del diseño dorado (FR-039). */
    public enum Modalidad { PRESENCIAL, VIRTUAL }

    /** La imagen que usa el flyer (specs/005, FR-130): la foto subida o el fondo con IA. */
    public enum Imagen { FOTO, FONDO }

    public static final int PONENTE_MAX = 60;
    public static final int ROL_MAX = 60;
    public static final int ESCENA_MAX = 500;
    /** 7 MB. */
    public static final int FOTO_MAX_BYTES = 7_340_032;
    public static final Set<String> TIPOS_FOTO = Set.of("image/png", "image/jpeg", "image/webp");

    @Column(name = "version_en_uso_id")
    private UUID versionEnUsoId;

    /** {@code null}: todos los días de la campaña (FR-027). */
    @Convert(converter = IdsJson.class)
    @Column(name = "dias_anunciados")
    private List<UUID> diasAnunciados;

    @Column(name = "nombre_ponente")
    private String nombrePonente;

    @Column(name = "rol_ponente")
    private String rolPonente;

    private Integer cupos;

    @Enumerated(EnumType.STRING)
    private Modalidad modalidad;

    @Column(name = "foto_clave")
    private String fotoClave;

    @Column(name = "foto_tipo")
    private String fotoTipo;

    @Column(name = "foto_bytes")
    private Integer fotoBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "foto_foco", nullable = false)
    private Foco fotoFoco;

    @Column(name = "fondo_clave")
    private String fondoClave;

    @Column(name = "fondo_escena")
    private String fondoEscena;

    /** {@code null}: la regla de antes, la foto si la hay y si no el fondo (FR-130). */
    @Enumerated(EnumType.STRING)
    private Imagen imagen;

    @Column(name = "ultima_descarga_huella")
    private String ultimaDescargaHuella;

    @Column(name = "ultima_descarga_en")
    private Instant ultimaDescargaEn;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    @Column(name = "actualizado_en", nullable = false)
    private Instant actualizadoEn;

    protected Flyer() {
    }

    /** El flyer nace vacío, con la foto centrada, la primera vez que se toca algo de él. */
    public Flyer(UUID campanaId, Instant ahora) {
        super(campanaId);
        this.fotoFoco = Foco.CENTRO;
        this.creadoEn = ahora;
        this.actualizadoEn = ahora;
    }

    public void ponerEnUso(UUID versionId, Instant ahora) {
        this.versionEnUsoId = Objects.requireNonNull(versionId, "versionId");
        tocar(ahora);
    }

    /** La campaña se queda sin versión en uso: la que estaba se marcó «no sirve» (entrevista de T037). */
    public void quitarDeUso(Instant ahora) {
        this.versionEnUsoId = null;
        tocar(ahora);
    }

    /** {@code null} vuelve a anunciar todos los días; una lista vacía no anuncia ninguno, y eso no vale. */
    public void anunciarDias(List<UUID> dias, Instant ahora) {
        if (dias != null && dias.isEmpty()) {
            throw new IllegalArgumentException("El flyer tiene que anunciar al menos un día");
        }
        this.diasAnunciados = dias == null ? null : List.copyOf(dias.stream().distinct().toList());
        tocar(ahora);
    }

    /** En blanco se quita. */
    public void cambiarPonente(String nombre, Instant ahora) {
        String limpio = nombre == null ? "" : nombre.strip();
        if (limpio.length() > PONENTE_MAX) {
            throw new IllegalArgumentException("El nombre del ponente admite hasta " + PONENTE_MAX + " caracteres");
        }
        this.nombrePonente = limpio.isEmpty() ? null : limpio;
        tocar(ahora);
    }

    /**
     * Los datos del diseño dorado (FR-039). Cada uno es opcional: {@code null}, o un rol en blanco, lo
     * quita y su fila no sale. Que el rol no lleve datos de contacto lo comprueba el servicio, como
     * con el ponente.
     */
    public void cambiarDetalles(String rol, Integer cupos, Modalidad modalidad, Instant ahora) {
        String limpio = rol == null ? "" : rol.strip();
        if (limpio.length() > ROL_MAX) {
            throw new IllegalArgumentException("El rol admite hasta " + ROL_MAX + " caracteres");
        }
        if (cupos != null && cupos < 1) {
            throw new IllegalArgumentException("Los cupos tienen que ser al menos 1");
        }
        this.rolPonente = limpio.isEmpty() ? null : limpio;
        this.cupos = cupos;
        this.modalidad = modalidad;
        tocar(ahora);
    }

    /**
     * El tipo ya viene decidido por los primeros bytes (FotoFlyer); aquí solo se comprueba que sea uno de los tres.
     * Una foto nueva pasa a ser la imagen del flyer (FR-130).
     */
    public void ponerFoto(String clave, String tipo, int bytes, Instant ahora) {
        if (clave == null || clave.isBlank()) {
            throw new IllegalArgumentException("La foto necesita su clave en el almacén");
        }
        if (!TIPOS_FOTO.contains(tipo)) {
            throw new IllegalArgumentException("La foto tiene que ser PNG, JPEG o WebP");
        }
        if (bytes < 1 || bytes > FOTO_MAX_BYTES) {
            throw new IllegalArgumentException("La foto puede pesar hasta 7 MB");
        }
        this.fotoClave = clave;
        this.fotoTipo = tipo;
        this.fotoBytes = bytes;
        this.imagen = Imagen.FOTO;
        tocar(ahora);
    }

    public void enfocar(Foco foco, Instant ahora) {
        this.fotoFoco = Objects.requireNonNull(foco, "foco");
        tocar(ahora);
    }

    /** Un fondo nuevo pasa a ser la imagen del flyer, aunque haya foto (FR-130). */
    public void ponerFondo(String clave, String escena, Instant ahora) {
        if (clave == null || clave.isBlank()) {
            throw new IllegalArgumentException("El fondo necesita su clave en el almacén");
        }
        String limpia = escena == null ? "" : escena.strip();
        if (limpia.length() > ESCENA_MAX) {
            throw new IllegalArgumentException("La descripción del fondo admite hasta " + ESCENA_MAX + " caracteres");
        }
        this.fondoClave = clave;
        this.fondoEscena = limpia.isEmpty() ? null : limpia;
        this.imagen = Imagen.FONDO;
        tocar(ahora);
    }

    /** Si el fondo era el elegido, la elección vuelve a nula: la regla de antes, que usa la foto si la hay. */
    public void quitarFondo(Instant ahora) {
        this.fondoClave = null;
        this.fondoEscena = null;
        if (imagen == Imagen.FONDO) {
            this.imagen = null;
        }
        tocar(ahora);
    }

    /**
     * Elegir la imagen que usa el flyer (FR-130). Las dos se conservan: elegir una no quita la otra.
     *
     * @throws IllegalStateException si se elige la foto sin foto o el fondo sin fondo
     */
    public void elegirImagen(Imagen elegida, Instant ahora) {
        Objects.requireNonNull(elegida, "imagen");
        if (elegida == Imagen.FOTO && !tieneFoto()) {
            throw new IllegalStateException("El flyer no tiene foto subida");
        }
        if (elegida == Imagen.FONDO && !tieneFondo()) {
            throw new IllegalStateException("El flyer no tiene imagen con IA");
        }
        this.imagen = elegida;
        tocar(ahora);
    }

    /**
     * La imagen que usa el flyer de verdad: la elegida si existe; si no, la regla de antes (la foto si
     * la hay, si no el fondo); {@code null} si no hay ninguna.
     */
    public Imagen imagenEfectiva() {
        if (imagen == Imagen.FOTO && tieneFoto() || imagen == Imagen.FONDO && tieneFondo()) {
            return imagen;
        }
        return tieneFoto() ? Imagen.FOTO : tieneFondo() ? Imagen.FONDO : null;
    }

    /** La huella de los datos de la campaña en este momento: si cambian después, se avisa (R11). */
    public void registrarDescarga(String huella, Instant ahora) {
        this.ultimaDescargaHuella = Objects.requireNonNull(huella, "huella");
        this.ultimaDescargaEn = ahora;
        tocar(ahora);
    }

    public boolean tieneFoto() {
        return fotoClave != null;
    }

    public boolean tieneFondo() {
        return fondoClave != null;
    }

    private void tocar(Instant ahora) {
        this.actualizadoEn = Objects.requireNonNull(ahora, "ahora");
    }

    public UUID getCampanaId() { return getId(); }
    public UUID getVersionEnUsoId() { return versionEnUsoId; }
    /** {@code null}: todos los días de la campaña. */
    public List<UUID> getDiasAnunciados() { return diasAnunciados; }
    public String getNombrePonente() { return nombrePonente; }
    public String getRolPonente() { return rolPonente; }
    public Integer getCupos() { return cupos; }
    public Modalidad getModalidad() { return modalidad; }
    public String getFotoClave() { return fotoClave; }
    public String getFotoTipo() { return fotoTipo; }
    public Integer getFotoBytes() { return fotoBytes; }
    public Foco getFotoFoco() { return fotoFoco; }
    public String getFondoClave() { return fondoClave; }
    public String getFondoEscena() { return fondoEscena; }
    /** La elegida, {@code null} sin elección; la que se usa, {@link #imagenEfectiva()}. */
    public Imagen getImagen() { return imagen; }
    public String getUltimaDescargaHuella() { return ultimaDescargaHuella; }
    public Instant getUltimaDescargaEn() { return ultimaDescargaEn; }
    public Instant getCreadoEn() { return creadoEn; }
    public Instant getActualizadoEn() { return actualizadoEn; }
}
