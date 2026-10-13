package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.aplicacion.ArchivoRechazadoException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FotoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Subir, encuadrar y leer la foto del flyer (specs/003, T030), con el almacén en disco. */
class FotoFlyerIT extends PruebaDeIntegracion {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    @Autowired
    private FotoFlyer fotos;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private AlmacenLandings almacen;

    private UUID campana;

    @BeforeEach
    void preparar() {
        Evento evento = crearEvento("foto-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
    }

    /** Una «foto» JPEG distinta en cada llamada: la firma y bytes al azar. */
    private static byte[] jpeg(int bytes) {
        byte[] b = new byte[bytes];
        new java.util.Random().nextBytes(b);
        b[0] = (byte) 0xFF;
        b[1] = (byte) 0xD8;
        b[2] = (byte) 0xFF;
        return b;
    }

    private long auditorias(String accion) {
        return jdbc.sql("select count(*) from crm.auditoria where accion = ? and entidad_id = ?")
                .params(accion, campana).query(Long.class).single();
    }

    @Test
    @DisplayName("sube un PNG: queda en el almacén bajo campanas/<campaña>/flyer/, en la base y en la auditoría")
    void sube() {
        Flyer flyer = fotos.subir(campana, PNG);

        assertThat(flyer.getFotoTipo()).isEqualTo("image/png");
        assertThat(flyer.getFotoBytes()).isEqualTo(PNG.length);
        assertThat(flyer.getFotoClave()).startsWith("campanas/" + campana + "/flyer/foto-").endsWith(".png");
        assertThat(flyer.getFotoFoco()).isEqualTo(Flyer.Foco.CENTRO);
        assertThat(almacen.leer(flyer.getFotoClave())).isEqualTo(PNG);
        assertThat(auditorias("FLYER_FOTO")).isEqualTo(1);

        FotoFlyer.Foto leida = fotos.leer(campana);
        assertThat(leida.tipo()).isEqualTo("image/png");
        assertThat(leida.contenido()).isEqualTo(PNG);
    }

    @Test
    @DisplayName("la misma foto otra vez no cambia nada ni deja otro rastro (FR-033)")
    void mismaFoto() {
        Flyer primera = fotos.subir(campana, PNG);
        Flyer otra = fotos.subir(campana, PNG);

        assertThat(otra.getFotoClave()).isEqualTo(primera.getFotoClave());
        assertThat(auditorias("FLYER_FOTO")).isEqualTo(1);
    }

    @Test
    @DisplayName("reemplazarla vuelve al encuadre centrado y no borra la anterior del almacén")
    void reemplaza() {
        Flyer primera = fotos.subir(campana, PNG);
        String claveAnterior = primera.getFotoClave();
        fotos.enfocar(campana, Flyer.Foco.DERECHA);

        byte[] nueva = jpeg(2_000);
        Flyer flyer = fotos.subir(campana, nueva);

        assertThat(flyer.getFotoTipo()).isEqualTo("image/jpeg");
        assertThat(flyer.getFotoClave()).endsWith(".jpg").isNotEqualTo(claveAnterior);
        assertThat(flyer.getFotoFoco()).isEqualTo(Flyer.Foco.CENTRO);
        assertThat(almacen.leer(claveAnterior)).isEqualTo(PNG);
        assertThat(fotos.leer(campana).contenido()).isEqualTo(nueva);
        assertThat(auditorias("FLYER_FOTO")).isEqualTo(2);
    }

    @Test
    @DisplayName("7 MB y 1 byte: 413, y la foto anterior queda intacta")
    void demasiadoGrande() {
        String anterior = fotos.subir(campana, PNG).getFotoClave();

        ArchivoRechazadoException e = catchThrowableOfType(ArchivoRechazadoException.class,
                () -> fotos.subir(campana, jpeg(Flyer.FOTO_MAX_BYTES + 1)));

        assertThat(e.demasiadoGrande()).isTrue();
        assertThat(e.getMessage()).contains("7.1 MB").contains("7 MB");
        assertThat(flyers.findById(campana).orElseThrow().getFotoClave()).isEqualTo(anterior);
    }

    @Test
    @DisplayName("justo 7 MB se acepta")
    void justoElMaximo() {
        assertThat(fotos.subir(campana, jpeg(Flyer.FOTO_MAX_BYTES)).getFotoBytes()).isEqualTo(Flyer.FOTO_MAX_BYTES);
    }

    @Test
    @DisplayName("un PDF renombrado: 415 explicando que es un PDF, y la foto anterior queda intacta")
    void pdf() {
        String anterior = fotos.subir(campana, PNG).getFotoClave();
        byte[] pdf = "%PDF-1.7\n1 0 obj".getBytes(StandardCharsets.ISO_8859_1);

        ArchivoRechazadoException e = catchThrowableOfType(ArchivoRechazadoException.class,
                () -> fotos.subir(campana, pdf));

        assertThat(e.demasiadoGrande()).isFalse();
        assertThat(e.getMessage()).startsWith("Es un PDF");
        assertThat(flyers.findById(campana).orElseThrow().getFotoClave()).isEqualTo(anterior);
        assertThat(auditorias("FLYER_FOTO")).isEqualTo(1);
    }

    @Test
    @DisplayName("un archivo vacío: 415")
    void vacio() {
        assertThat(catchThrowableOfType(ArchivoRechazadoException.class, () -> fotos.subir(campana, new byte[0])))
                .hasMessage("El archivo está vacío");
    }

    @Test
    @DisplayName("el encuadre cambia sin volver a subir la foto; el mismo otra vez no deja otro rastro")
    void encuadre() {
        String clave = fotos.subir(campana, PNG).getFotoClave();

        Flyer flyer = fotos.enfocar(campana, Flyer.Foco.IZQUIERDA);
        fotos.enfocar(campana, Flyer.Foco.IZQUIERDA);

        assertThat(flyer.getFotoFoco()).isEqualTo(Flyer.Foco.IZQUIERDA);
        assertThat(flyer.getFotoClave()).isEqualTo(clave);
        assertThat(auditorias("FLYER_FOTO_ENCUADRE")).isEqualTo(1);
    }

    @Test
    @DisplayName("sin foto no hay nada que encuadrar (409) ni que leer (404)")
    void sinFoto() {
        assertThatThrownBy(() -> fotos.enfocar(campana, Flyer.Foco.DERECHA))
                .isInstanceOf(OperacionNoPermitidaException.class);
        assertThatThrownBy(() -> fotos.leer(campana)).isInstanceOf(RecursoNoEncontradoException.class);
        assertThatThrownBy(() -> fotos.leer(UUID.randomUUID())).isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    @DisplayName("con la campaña archivada no se sube ni se encuadra (409), pero la foto se sigue viendo")
    void archivada() {
        fotos.subir(campana, PNG);
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();

        assertThatThrownBy(() -> fotos.subir(campana, jpeg(500))).isInstanceOf(OperacionNoPermitidaException.class);
        assertThatThrownBy(() -> fotos.enfocar(campana, Flyer.Foco.DERECHA))
                .isInstanceOf(OperacionNoPermitidaException.class);
        assertThat(fotos.leer(campana).contenido()).isEqualTo(PNG);
    }

    @Test
    @DisplayName("una campaña que no existe: 404")
    void noExiste() {
        assertThatThrownBy(() -> fotos.subir(UUID.randomUUID(), PNG)).isInstanceOf(RecursoNoEncontradoException.class);
    }

    // ---- specs/005, T043: la foto y la imagen con IA (FR-130)

    /** Un fondo con IA ya generado, sin pasar por el generador. */
    private void conFondo() {
        java.time.Instant ahora = reloj.instant();
        Flyer flyer = flyers.findById(campana).orElseGet(() -> new Flyer(campana, ahora));
        flyer.ponerFondo("campanas/" + campana + "/flyer/fondo-x.png", "Un auditorio en penumbra", ahora);
        flyers.save(flyer);
    }

    @Test
    @DisplayName("subir una foto la elige aunque haya imagen con IA, que se conserva")
    void subirEligeLaFoto() {
        conFondo();
        assertThat(flyers.findById(campana).orElseThrow().getImagen()).isEqualTo(Flyer.Imagen.FONDO);

        Flyer flyer = fotos.subir(campana, PNG);

        assertThat(flyer.getImagen()).isEqualTo(Flyer.Imagen.FOTO);
        assertThat(flyers.findById(campana).orElseThrow()).satisfies(f -> {
            assertThat(f.getImagen()).isEqualTo(Flyer.Imagen.FOTO);
            assertThat(f.tieneFondo()).isTrue();
        });
    }

    @Test
    @DisplayName("la misma foto otra vez con la imagen con IA elegida: vuelve a elegir la foto, sin otra subida")
    void mismaFotoVuelveALaFoto() {
        fotos.subir(campana, PNG);
        conFondo();

        Flyer flyer = fotos.subir(campana, PNG);

        assertThat(flyer.getImagen()).isEqualTo(Flyer.Imagen.FOTO);
        assertThat(flyers.findById(campana).orElseThrow().getImagen()).isEqualTo(Flyer.Imagen.FOTO);
        assertThat(auditorias("FLYER_FOTO")).isEqualTo(1);
        assertThat(auditorias("FLYER_IMAGEN")).isEqualTo(1);
        // Ya con la foto elegida, la misma foto no deja otro rastro.
        fotos.subir(campana, PNG);
        assertThat(auditorias("FLYER_IMAGEN")).isEqualTo(1);
    }
}
