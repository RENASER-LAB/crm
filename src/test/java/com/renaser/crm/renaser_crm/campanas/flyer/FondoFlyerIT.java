package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.AjustesFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.ConsultaFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FondoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FondoNoDisponibleException;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.FotoFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos.Resultado;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.Flyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.FlyerRepository;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIa;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.UsoIaRepository;
import com.renaser.crm.renaser_crm.campanas.infraestructura.AlmacenLandings;
import com.renaser.crm.renaser_crm.shared.DatoNoProcesableException;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Pedir, quitar y leer el fondo con IA (specs/003, T043), con el generador simulado. Y desde specs/005
 * (T043, FR-130), cómo elige la imagen del flyer.
 */
class FondoFlyerIT extends PruebaDeIntegracion {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
    private static final String ESCENA = "Un pasillo con luz cálida al atardecer";
    private static final GeneradorFondos.Uso USO = new GeneradorFondos.Uso("gpt-image-1-mini", 50, 0, 1056);

    @MockitoBean
    private GeneradorFondos generador;

    @Autowired
    private FondoFlyer fondos;

    @Autowired
    private ConsultaFlyer consulta;

    @Autowired
    private FlyerRepository flyers;

    @Autowired
    private UsoIaRepository usos;

    @Autowired
    private AlmacenLandings almacen;

    private UUID campana;

    @BeforeEach
    void preparar() {
        reset(generador);
        when(generador.disponible()).thenReturn(true);
        when(generador.generar(anyString())).thenReturn(Resultado.lista(PNG, USO));
        Evento evento = crearEvento("fondo-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        campana = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(campana, evento.getId(), "c" + campana.toString().substring(0, 8), cuando, cuando).update();
    }

    private List<UsoIa> usosDeFondo() {
        return usos.findAll().stream().filter(u -> u.getCampanaId().equals(campana)).toList();
    }

    @Test
    @DisplayName("pide el fondo: queda en el almacén y en el flyer, con su costo calculado y auditado")
    void pide() {
        UUID peticion = UUID.randomUUID();
        FondoFlyer.Pedido p = fondos.pedir(campana, peticion, "  " + ESCENA + "  ");

        assertThat(p.nuevo()).isTrue();
        assertThat(p.flyer().getFondoClave()).isEqualTo("campanas/" + campana + "/flyer/fondo-" + peticion + ".png");
        assertThat(p.flyer().getFondoEscena()).isEqualTo(ESCENA);
        assertThat(almacen.leer(p.flyer().getFondoClave())).isEqualTo(PNG);
        assertThat(usosDeFondo()).singleElement().satisfies(u -> {
            assertThat(u.getTipo()).isEqualTo(UsoIa.Tipo.FONDO_FLYER);
            assertThat(u.getVersionId()).isNull();
            // 50 de entrada a 2,00 y 1056 de salida a 8,00 por millón: la tarifa oficial de gpt-image-1-mini.
            assertThat(u.getCosto()).isEqualByComparingTo("0.008548");
        });
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'FLYER_FONDO' and entidad_id = ?")
                .param(campana).query(String.class).single()).isEqualTo(ESCENA);

        FondoFlyer.Fondo leido = fondos.leer(campana);
        assertThat(leido.contenido()).isEqualTo(PNG);
        assertThat(leido.tipo()).isEqualTo("image/png");
        assertThat(consulta.de(campana).fondo()).isNotNull();
        assertThat(consulta.de(campana).fondosDisponibles()).isTrue();
    }

    @Test
    @DisplayName("la misma petición dos veces: el mismo fondo, sin otra llamada ni otro costo")
    void idempotente() {
        UUID peticion = UUID.randomUUID();
        fondos.pedir(campana, peticion, ESCENA);
        FondoFlyer.Pedido otra = fondos.pedir(campana, peticion, ESCENA);

        assertThat(otra.nuevo()).isFalse();
        verify(generador, times(1)).generar(anyString());
        assertThat(usosDeFondo()).hasSize(1);
    }

    @Test
    @DisplayName("mientras se genera un fondo, otra petición de la misma campaña da 409: un doble clic no paga dos")
    void enCurso() {
        AtomicReference<Throwable> segunda = new AtomicReference<>();
        when(generador.generar(anyString())).thenAnswer(inv -> {
            segunda.set(catchThrowableOfType(OperacionNoPermitidaException.class,
                    () -> fondos.pedir(campana, UUID.randomUUID(), ESCENA)));
            return Resultado.lista(PNG, USO);
        });

        fondos.pedir(campana, UUID.randomUUID(), ESCENA);

        assertThat(segunda.get()).isNotNull().hasMessageContaining("Ya se está generando");
        verify(generador, times(1)).generar(anyString());
    }

    @Test
    @DisplayName("apagado o sin clave: 503, sin llamar y sin costo; fondosDisponibles es falso")
    void apagado() {
        when(generador.disponible()).thenReturn(false);

        assertThatThrownBy(() -> fondos.pedir(campana, UUID.randomUUID(), ESCENA)).isInstanceOf(FondoNoDisponibleException.class);
        verify(generador, never()).generar(anyString());
        assertThat(usosDeFondo()).isEmpty();
        assertThat(consulta.de(campana).fondosDisponibles()).isFalse();
    }

    @Test
    @DisplayName("si el servicio falla tras recibir la petición: 503 con su motivo y el uso registrado con costo desconocido")
    void falla() {
        when(generador.generar(anyString())).thenReturn(Resultado.noDisponible("El servicio de imágenes no respondió", null));

        FondoNoDisponibleException e = catchThrowableOfType(FondoNoDisponibleException.class,
                () -> fondos.pedir(campana, UUID.randomUUID(), ESCENA));

        assertThat(e.motivo()).isEqualTo("El servicio de imágenes no respondió");
        assertThat(usosDeFondo()).singleElement().satisfies(u -> assertThat(u.getCosto()).isNull());
        assertThat(flyers.findById(campana).map(f -> f.getFondoClave()).orElse(null)).isNull();
    }

    @Test
    @DisplayName("sin conexión: 503 y ningún uso; una respuesta que no es imagen: 503 y el uso registrado")
    void sinConexionYNoImagen() {
        when(generador.generar(anyString())).thenReturn(Resultado.sinLlamada("El servicio de imágenes no responde"));
        assertThatThrownBy(() -> fondos.pedir(campana, UUID.randomUUID(), ESCENA)).isInstanceOf(FondoNoDisponibleException.class);
        assertThat(usosDeFondo()).isEmpty();

        when(generador.generar(anyString())).thenReturn(Resultado.lista("no es una imagen".getBytes(), USO));
        assertThatThrownBy(() -> fondos.pedir(campana, UUID.randomUUID(), ESCENA))
                .isInstanceOf(FondoNoDisponibleException.class).hasMessageContaining("no es una imagen");
        assertThat(usosDeFondo()).hasSize(1);
    }

    @Test
    @DisplayName("una escena de menos de 10 o más de 500 caracteres: 422, sin llamar")
    void escena() {
        assertThatThrownBy(() -> fondos.pedir(campana, UUID.randomUUID(), "Corta")).isInstanceOf(DatoNoProcesableException.class);
        assertThatThrownBy(() -> fondos.pedir(campana, UUID.randomUUID(), "x".repeat(501)))
                .isInstanceOf(DatoNoProcesableException.class);
        verify(generador, never()).generar(anyString());
    }

    @Test
    @DisplayName("quitar: el flyer se queda sin fondo, se audita y quitarlo otra vez no hace nada; el almacén lo conserva")
    void quitar() {
        String clave = fondos.pedir(campana, UUID.randomUUID(), ESCENA).flyer().getFondoClave();

        fondos.quitar(campana);
        fondos.quitar(campana);

        assertThat(flyers.findById(campana).orElseThrow().tieneFondo()).isFalse();
        assertThat(almacen.leer(clave)).isEqualTo(PNG);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'FLYER_FONDO_QUITADO' and entidad_id = ?")
                .param(campana).query(Long.class).single()).isEqualTo(1);
        assertThatThrownBy(() -> fondos.leer(campana)).isInstanceOf(RecursoNoEncontradoException.class);
    }

    @Test
    @DisplayName("archivada: 409 al pedir y al quitar, pero el fondo se sigue viendo")
    void archivada() {
        fondos.pedir(campana, UUID.randomUUID(), ESCENA);
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();

        assertThatThrownBy(() -> fondos.pedir(campana, UUID.randomUUID(), ESCENA)).isInstanceOf(OperacionNoPermitidaException.class);
        assertThatThrownBy(() -> fondos.quitar(campana)).isInstanceOf(OperacionNoPermitidaException.class);
        assertThat(fondos.leer(campana).contenido()).isEqualTo(PNG);
    }

    // ---- specs/005, T043: la foto y la imagen con IA (FR-130)

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x10, 0x20};

    @Autowired
    private FotoFlyer fotos;

    @Autowired
    private AjustesFlyer ajustes;

    @Test
    @DisplayName("con foto también se genera, y el fondo nuevo pasa a usarse; la foto se conserva")
    void conFoto() {
        fotos.subir(campana, JPEG);
        assertThat(consulta.de(campana).imagen()).isEqualTo(Flyer.Imagen.FOTO);

        FondoFlyer.Pedido p = fondos.pedir(campana, UUID.randomUUID(), ESCENA);

        assertThat(p.nuevo()).isTrue();
        assertThat(p.flyer().tieneFoto()).isTrue();
        ConsultaFlyer.FlyerVista vista = consulta.de(campana);
        assertThat(vista.imagen()).isEqualTo(Flyer.Imagen.FONDO);
        assertThat(vista.foto()).isNotNull();
        assertThat(vista.fondo()).isNotNull();
    }

    @Test
    @DisplayName("repetir la petición no cambia la elección; uno nuevo vuelve a elegir el fondo")
    void repetidaNoElige() {
        fotos.subir(campana, JPEG);
        UUID peticion = UUID.randomUUID();
        fondos.pedir(campana, peticion, ESCENA);
        ajustes.elegirImagen(campana, Flyer.Imagen.FOTO, "Andy");

        fondos.pedir(campana, peticion, ESCENA);
        assertThat(consulta.de(campana).imagen()).isEqualTo(Flyer.Imagen.FOTO);

        fondos.pedir(campana, UUID.randomUUID(), ESCENA);
        assertThat(consulta.de(campana).imagen()).isEqualTo(Flyer.Imagen.FONDO);
    }

    @Test
    @DisplayName("quitar el fondo elegido: la elección vuelve a nula y el flyer usa la foto; sin foto, ninguna")
    void quitarElElegido() {
        fondos.pedir(campana, UUID.randomUUID(), ESCENA);
        fondos.quitar(campana);
        assertThat(flyers.findById(campana).orElseThrow().getImagen()).isNull();
        assertThat(consulta.de(campana).imagen()).isNull();

        fotos.subir(campana, JPEG);
        fondos.pedir(campana, UUID.randomUUID(), ESCENA);
        fondos.quitar(campana);
        assertThat(flyers.findById(campana).orElseThrow().getImagen()).isNull();
        assertThat(consulta.de(campana).imagen()).isEqualTo(Flyer.Imagen.FOTO);
    }
}
