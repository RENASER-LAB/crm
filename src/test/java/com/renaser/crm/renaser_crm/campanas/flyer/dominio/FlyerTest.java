package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** El flyer de cada campaña (T008), sin base de datos (specs/003). */
class FlyerTest {

    private static final Instant AHORA = Instant.parse("2026-10-02T15:00:00Z");
    private static final Instant DESPUES = AHORA.plusSeconds(60);

    private final Flyer flyer = new Flyer(UUID.randomUUID(), AHORA);

    @Test
    @DisplayName("nace con la foto centrada, sin días elegidos (todos) y sin versión en uso")
    void nace() {
        assertThat(flyer.getFotoFoco()).isEqualTo(Flyer.Foco.CENTRO);
        assertThat(flyer.getDiasAnunciados()).isNull();
        assertThat(flyer.getVersionEnUsoId()).isNull();
        assertThat(flyer.tieneFoto()).isFalse();
        assertThat(flyer.getCreadoEn()).isEqualTo(AHORA);
    }

    @Test
    @DisplayName("los días: null vuelve a todos, sin repetidos, y nunca una lista vacía")
    void dias() {
        UUID d1 = UUID.randomUUID();
        flyer.anunciarDias(List.of(d1, d1), DESPUES);
        assertThat(flyer.getDiasAnunciados()).containsExactly(d1);
        assertThat(flyer.getActualizadoEn()).isEqualTo(DESPUES);
        flyer.anunciarDias(null, DESPUES);
        assertThat(flyer.getDiasAnunciados()).isNull();
        assertThatThrownBy(() -> flyer.anunciarDias(List.of(), DESPUES)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("el ponente: hasta 60 caracteres, y en blanco se quita")
    void ponente() {
        flyer.cambiarPonente("  Ana Torres ", DESPUES);
        assertThat(flyer.getNombrePonente()).isEqualTo("Ana Torres");
        flyer.cambiarPonente("   ", DESPUES);
        assertThat(flyer.getNombrePonente()).isNull();
        assertThatThrownBy(() -> flyer.cambiarPonente("x".repeat(61), DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("la foto: PNG, JPEG o WebP, de 7 MB como mucho")
    void foto() {
        flyer.ponerFoto("flyers/c/f.jpg", "image/jpeg", Flyer.FOTO_MAX_BYTES, DESPUES);
        assertThat(flyer.tieneFoto()).isTrue();
        assertThatThrownBy(() -> flyer.ponerFoto("flyers/c/f.gif", "image/gif", 10, DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> flyer.ponerFoto("flyers/c/f.png", "image/png", Flyer.FOTO_MAX_BYTES + 1, DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> flyer.ponerFoto(" ", "image/png", 10, DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("el fondo: escena de hasta 500 caracteres; quitarlo borra clave y escena")
    void fondo() {
        flyer.ponerFondo("flyers/c/fondo.png", "Auditorio en penumbra", DESPUES);
        assertThat(flyer.tieneFondo()).isTrue();
        flyer.quitarFondo(DESPUES);
        assertThat(flyer.getFondoClave()).isNull();
        assertThat(flyer.getFondoEscena()).isNull();
        assertThatThrownBy(() -> flyer.ponerFondo("k", "x".repeat(501), DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("los datos del dorado (T055): rol de hasta 60 caracteres, cupos desde 1 y modalidad; null o en blanco los quita")
    void detalles() {
        flyer.cambiarDetalles("  Arquitecta de empresarios y creadores  ", 30, Flyer.Modalidad.PRESENCIAL, DESPUES);
        assertThat(flyer.getRolPonente()).isEqualTo("Arquitecta de empresarios y creadores");
        assertThat(flyer.getCupos()).isEqualTo(30);
        assertThat(flyer.getModalidad()).isEqualTo(Flyer.Modalidad.PRESENCIAL);
        assertThat(flyer.getActualizadoEn()).isEqualTo(DESPUES);

        flyer.cambiarDetalles("   ", null, null, DESPUES);
        assertThat(flyer.getRolPonente()).isNull();
        assertThat(flyer.getCupos()).isNull();
        assertThat(flyer.getModalidad()).isNull();

        assertThatThrownBy(() -> flyer.cambiarDetalles("x".repeat(61), null, null, DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> flyer.cambiarDetalles(null, 0, null, DESPUES))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("la imagen (FR-130): sin elección, la foto si la hay y si no el fondo; ninguna, null")
    void imagenSinEleccion() {
        assertThat(flyer.getImagen()).isNull();
        assertThat(flyer.imagenEfectiva()).isNull();
        // Como un flyer de antes de V25: la columna llega nula.
        org.springframework.test.util.ReflectionTestUtils.setField(flyer, "fondoClave", "flyers/c/fondo.png");
        assertThat(flyer.imagenEfectiva()).isEqualTo(Flyer.Imagen.FONDO);
        org.springframework.test.util.ReflectionTestUtils.setField(flyer, "fotoClave", "flyers/c/f.jpg");
        assertThat(flyer.getImagen()).isNull();
        assertThat(flyer.imagenEfectiva()).isEqualTo(Flyer.Imagen.FOTO);
    }

    @Test
    @DisplayName("la imagen (FR-130): la nueva pasa a usarse; se elige entre las dos y las dos se conservan")
    void imagenElegida() {
        flyer.ponerFoto("flyers/c/f.jpg", "image/jpeg", 10, DESPUES);
        assertThat(flyer.getImagen()).isEqualTo(Flyer.Imagen.FOTO);
        flyer.ponerFondo("flyers/c/fondo.png", "Auditorio en penumbra", DESPUES);
        assertThat(flyer.getImagen()).isEqualTo(Flyer.Imagen.FONDO);
        assertThat(flyer.imagenEfectiva()).isEqualTo(Flyer.Imagen.FONDO);

        flyer.elegirImagen(Flyer.Imagen.FOTO, DESPUES);
        assertThat(flyer.imagenEfectiva()).isEqualTo(Flyer.Imagen.FOTO);
        assertThat(flyer.tieneFondo()).isTrue();
        flyer.elegirImagen(Flyer.Imagen.FONDO, DESPUES);
        assertThat(flyer.imagenEfectiva()).isEqualTo(Flyer.Imagen.FONDO);
        assertThat(flyer.tieneFoto()).isTrue();
    }

    @Test
    @DisplayName("la imagen (FR-130): no se elige la que no existe; quitar el fondo elegido vuelve a la regla de antes")
    void imagenQueNoExiste() {
        assertThatThrownBy(() -> flyer.elegirImagen(Flyer.Imagen.FOTO, DESPUES)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> flyer.elegirImagen(Flyer.Imagen.FONDO, DESPUES)).isInstanceOf(IllegalStateException.class);

        flyer.ponerFoto("flyers/c/f.jpg", "image/jpeg", 10, DESPUES);
        flyer.ponerFondo("flyers/c/fondo.png", "Auditorio en penumbra", DESPUES);
        flyer.quitarFondo(DESPUES);
        assertThat(flyer.getImagen()).isNull();
        assertThat(flyer.imagenEfectiva()).isEqualTo(Flyer.Imagen.FOTO);

        // Quitar el fondo con la foto elegida no cambia la elección.
        flyer.ponerFondo("flyers/c/fondo.png", "Auditorio en penumbra", DESPUES);
        flyer.elegirImagen(Flyer.Imagen.FOTO, DESPUES);
        flyer.quitarFondo(DESPUES);
        assertThat(flyer.getImagen()).isEqualTo(Flyer.Imagen.FOTO);
    }
}
