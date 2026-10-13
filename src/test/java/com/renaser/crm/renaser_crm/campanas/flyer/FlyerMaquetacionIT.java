package com.renaser.crm.renaser_crm.campanas.flyer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.AjustesDeBloque;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyer;
import com.renaser.crm.renaser_crm.campanas.flyer.dominio.VersionFlyerRepository;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guardar la maquetación de una versión en un formato (specs/005, T017, T018, FR-110 a FR-115,
 * FR-124, FR-126, FR-127, research R4): {@code PUT …/versiones/{versionId}/maquetaciones/{formato}}.
 */
class FlyerMaquetacionIT extends PruebaDeIntegracion {

    private static final String CONTENIDO = """
            {"antetitulo":"SESIÓN PRIVADA","titular":"Llevas años decidiendo","titularAcento":"por todos menos por ti",\
            "bajada":"Una tarde para ordenar tus prioridades.","puntos":["Un plan para 90 días"],"accion":"RESERVA TU LUGAR"}""";
    private static final String TITULAR = "{\"titular\":{\"x\":96,\"y\":410,\"escala\":1.15}}";

    @Autowired
    private VersionFlyerRepository versiones;

    @Autowired
    private PlatformTransactionManager transacciones;

    private UUID campana;
    private VersionFlyer v1;

    @BeforeEach
    void preparar() {
        campana = crearCampana(crearEvento("maquetacion-" + UUID.randomUUID().toString().substring(0, 8), 15, 30));
        v1 = versiones.save(VersionFlyer.deIa(Uuid7.nuevo(reloj), campana, 1, VersionFlyer.Angulo.ESPEJO,
                VersionFlyer.Diseno.EDITORIAL, CONTENIDO, null, false, null, UUID.randomUUID(), reloj.instant()));
    }

    private UUID crearCampana(Evento evento) {
        UUID id = UUID.randomUUID();
        OffsetDateTime cuando = OffsetDateTime.now(reloj);
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Sábado', ?, 'ACTIVA', 'prueba', ?, ?)
                """).params(id, evento.getId(), "c" + id.toString().substring(0, 8), cuando, cuando).update();
        return id;
    }

    private String url(UUID campanaId, UUID versionId, String formato) {
        return "/api/admin/campanas/" + campanaId + "/flyer/versiones/" + versionId + "/maquetaciones/" + formato;
    }

    private static String cuerpo(UUID idPeticion, int revision, String bloques, String fondo, String actor) {
        return "{\"idPeticion\":\"" + idPeticion + "\",\"revision\":" + revision + ",\"bloques\":" + bloques
                + ",\"fondo\":" + (fondo == null ? "null" : "\"" + fondo + "\"")
                + (actor == null ? "" : ",\"actor\":\"" + actor + "\"") + "}";
    }

    private ResultActions guardar(String formato, UUID idPeticion, int revision, String bloques, String fondo)
            throws Exception {
        return guardar(campana, v1.getId(), formato, cuerpo(idPeticion, revision, bloques, fondo, "Andy"));
    }

    private ResultActions guardar(UUID campanaId, UUID versionId, String formato, String cuerpo) throws Exception {
        return mvc.perform(put(url(campanaId, versionId, formato)).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private List<String> auditoria() {
        return jdbc.sql("select actor || ' | ' || detalle from crm.auditoria where accion = 'FLYER_MAQUETACION' "
                        + "and entidad_id = ? order by ocurrido_en, detalle")
                .param(v1.getId()).query(String.class).list();
    }

    private Map<String, Object> versionEnLaBase() {
        return jdbc.sql("select * from crm.flyer_version where id = ?").param(v1.getId()).query().singleRow();
    }

    @Test
    @DisplayName("el primer guardado, con la revisión 0: 200 con la revisión 1, normalizada, en la misma versión")
    void primerGuardado() throws Exception {
        Map<String, Object> antes = versionEnLaBase();

        guardar("HISTORIA", UUID.randomUUID(), 0,
                "{\"titular\":{\"y\":410.0,\"x\":96,\"escala\":1.15},\"pie\":{}}", "#14110D")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formato").value("HISTORIA"))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.bloques.titular.x").value(96))
                .andExpect(jsonPath("$.bloques.titular.escala").value(1.15))
                .andExpect(jsonPath("$.bloques.pie").doesNotExist())
                .andExpect(jsonPath("$.fondo").value("#14110d"))
                .andExpect(jsonPath("$.actualizadoPor").value("Andy"))
                .andExpect(jsonPath("$.actualizadoEn").exists());

        assertThat(jdbc.sql("select bloques from crm.flyer_maquetacion where version_id = ? and formato = 'HISTORIA'")
                .param(v1.getId()).query(String.class).single())
                .isEqualTo("{\"titular\":{\"escala\":1.15,\"x\":96,\"y\":410}}");
        // Ni versión nueva, ni cambio en la que hay (FR-113, FR-124).
        assertThat(versiones.findByCampanaIdOrderByNumeroDesc(campana)).hasSize(1);
        assertThat(versionEnLaBase()).isEqualTo(antes);
        assertThat(auditoria()).containsExactly("Andy | v1 · HISTORIA · titular (sitio, escala), fondo");
    }

    @Test
    @DisplayName("repetir el idPeticion devuelve la vigente sin guardar ni auditar otra vez")
    void peticionRepetida() throws Exception {
        UUID peticion = UUID.randomUUID();
        guardar("VERTICAL", peticion, 0, TITULAR, null).andExpect(status().isOk());

        // El mismo clic repetido, aunque ya traiga una revisión vieja y otro contenido.
        guardar("VERTICAL", peticion, 0, "{\"boton\":{\"x\":1}}", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.bloques.titular.x").value(96))
                .andExpect(jsonPath("$.bloques.boton").doesNotExist());
        assertThat(auditoria()).hasSize(1);
    }

    @Test
    @DisplayName("la misma huella con otra petición: 200 sin subir la revisión ni dejar otra fila de auditoría (FR-126)")
    void mismaHuella() throws Exception {
        guardar("CUADRADO", UUID.randomUUID(), 0, TITULAR, null).andExpect(status().isOk());

        guardar("CUADRADO", UUID.randomUUID(), 1, "{\"titular\":{\"escala\":1.15,\"y\":410,\"x\":96.0}}", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1));
        // Sin fila y sin nada que guardar, tampoco nace la fila.
        guardar("HISTORIA", UUID.randomUUID(), 0, "{}", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(0))
                .andExpect(jsonPath("$.actualizadoPor").doesNotExist());

        assertThat(auditoria()).hasSize(1);
        assertThat(jdbc.sql("select count(*) from crm.flyer_maquetacion where version_id = ?").param(v1.getId())
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("409 si la revisión no es la vigente, con la vigente en «actual» y sin guardar nada")
    void conflictoDeRevision() throws Exception {
        guardar("HISTORIA", UUID.randomUUID(), 0, TITULAR, null).andExpect(status().isOk());
        guardar("HISTORIA", UUID.randomUUID(), 1, "{\"titular\":{\"x\":120}}", null)
                .andExpect(jsonPath("$.revision").value(2));

        // Otra pestaña, que abrió en la revisión 1.
        guardar(campana, v1.getId(), "HISTORIA", cuerpo(UUID.randomUUID(), 1, "{\"boton\":{\"x\":10}}", null, "Ana"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("La maquetación cambió"))
                .andExpect(jsonPath("$.detail").value("Andy guardó la maquetación de este formato mientras la editabas (revisión 2)"))
                .andExpect(jsonPath("$.actual.formato").value("HISTORIA"))
                .andExpect(jsonPath("$.actual.revision").value(2))
                .andExpect(jsonPath("$.actual.bloques.titular.x").value(120))
                .andExpect(jsonPath("$.actual.actualizadoPor").value("Andy"));
        // Una revisión adelantada tampoco vale.
        guardar("HISTORIA", UUID.randomUUID(), 5, "{\"boton\":{\"x\":10}}", null).andExpect(status().isConflict());

        // «Quedarme con la mía»: se reenvía con la revisión nueva y pisa la otra.
        guardar(campana, v1.getId(), "HISTORIA", cuerpo(UUID.randomUUID(), 2, "{\"boton\":{\"x\":10}}", null, "Ana"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(3))
                .andExpect(jsonPath("$.actualizadoPor").value("Ana"));
        assertThat(auditoria()).hasSize(3);
    }

    @Test
    @DisplayName("409 con dos primeros guardados a la vez: el segundo choca con el único de (versión, formato)")
    void dosPrimerosGuardados() throws Exception {
        AtomicReference<MvcResult> segundo = new AtomicReference<>();
        AtomicReference<Throwable> fallo = new AtomicReference<>();
        Thread pestana = new Thread(() -> {
            try {
                segundo.set(guardar("HISTORIA", UUID.randomUUID(), 0, TITULAR, null).andReturn());
            } catch (Throwable e) {
                fallo.set(e);
            }
        });

        // La otra pestaña ya insertó su primera fila, pero todavía no la confirmó.
        new TransactionTemplate(transacciones).executeWithoutResult(estado -> {
            jdbc.sql("""
                    insert into crm.flyer_maquetacion (id, campana_id, version_id, formato, bloques, huella, revision,
                        actualizado_en, actualizado_por, creado_en)
                    values (?, ?, ?, 'HISTORIA', ?, ?, 1, ?, 'Ana', ?)
                    """).params(UUID.randomUUID(), campana, v1.getId(), "{\"boton\":{\"x\":10}}",
                    AjustesDeBloque.leer("{\"boton\":{\"x\":10}}", null).huella(), OffsetDateTime.now(reloj),
                    OffsetDateTime.now(reloj)).update();
            pestana.start();
            esperarInsertandoOTerminado(pestana);
        });
        pestana.join(15_000);

        assertThat(fallo.get()).isNull();
        assertThat(segundo.get().getResponse().getStatus()).isEqualTo(409);
        String respuesta = segundo.get().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(respuesta, "$.actual.actualizadoPor")).isEqualTo("Ana");
        assertThat((Integer) JsonPath.read(respuesta, "$.actual.revision")).isEqualTo(1);
        assertThat(jdbc.sql("select actualizado_por from crm.flyer_maquetacion where version_id = ?").param(v1.getId())
                .query(String.class).list()).containsExactly("Ana");
        assertThat(auditoria()).isEmpty();
    }

    /**
     * Hasta que la petición está insertando su fila (o ya respondió), como mucho 10 s. H2 reintenta la
     * inserción en un bucle activo mientras la otra transacción no termina, así que el hilo sigue
     * {@code RUNNABLE}: se mira su pila. La única inserción antes de la auditoría es la de la maquetación.
     */
    private static void esperarInsertandoOTerminado(Thread hilo) {
        long hasta = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < hasta && hilo.getState() != Thread.State.TERMINATED) {
            for (StackTraceElement marco : hilo.getStackTrace()) {
                if (marco.getClassName().equals("org.h2.mvstore.db.MVTable") && marco.getMethodName().equals("addRow")) {
                    return;
                }
            }
            Thread.onSpinWait();
        }
    }

    @Test
    @DisplayName("409 con la campaña archivada: se ve, pero no se cambia (FR-127)")
    void archivada() throws Exception {
        guardar("HISTORIA", UUID.randomUUID(), 0, TITULAR, null).andExpect(status().isOk());
        jdbc.sql("update crm.campana set estado = 'ARCHIVADA' where id = ?").param(campana).update();

        guardar("HISTORIA", UUID.randomUUID(), 1, "{}", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("La campaña está archivada: su flyer se puede ver y descargar, pero no cambiar"))
                .andExpect(jsonPath("$.actual").doesNotExist());
        mvc.perform(get("/api/admin/campanas/" + campana + "/flyer/versiones/" + v1.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maquetaciones[0].bloques.titular.x").value(96));
    }

    @Test
    @DisplayName("404 con una versión de otra campaña o que no existe; 400 con un formato que no existe")
    void noEncontrada() throws Exception {
        UUID otra = crearCampana(crearEvento("otra-" + UUID.randomUUID().toString().substring(0, 8), 15, 30));
        String cuerpo = cuerpo(UUID.randomUUID(), 0, TITULAR, null, null);

        guardar(otra, v1.getId(), "HISTORIA", cuerpo).andExpect(status().isNotFound());
        guardar(campana, UUID.randomUUID(), "HISTORIA", cuerpo).andExpect(status().isNotFound());
        guardar(UUID.randomUUID(), v1.getId(), "HISTORIA", cuerpo).andExpect(status().isNotFound());
        guardar(campana, v1.getId(), "PANORAMICO", cuerpo).andExpect(status().isBadRequest());
        assertThat(jdbc.sql("select count(*) from crm.flyer_maquetacion").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("422 en los límites de R1, con cada campo que falla en «fallas»; y sin la revisión o con un actor largo")
    void limites() throws Exception {
        guardar("HISTORIA", UUID.randomUUID(), 0,
                "{\"qr\":{\"x\":1},\"titular\":{\"escala\":5.5,\"x\":-3000},\"boton\":{\"colores\":[\"rojo\"]},"
                        + "\"foto\":{\"escala\":1}}", "azul")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fallas.length()").value(6))
                .andExpect(jsonPath("$.fallas[?(@.campo == 'bloques.qr')]").exists())
                .andExpect(jsonPath("$.fallas[?(@.campo == 'bloques.titular.escala')]").exists())
                .andExpect(jsonPath("$.fallas[?(@.campo == 'bloques.titular.x')]").exists())
                .andExpect(jsonPath("$.fallas[?(@.campo == 'bloques.boton.colores[0]')]").exists())
                .andExpect(jsonPath("$.fallas[?(@.campo == 'bloques.foto.escala')]").exists())
                .andExpect(jsonPath("$.fallas[?(@.campo == 'fondo')]").exists());
        guardar("HISTORIA", UUID.randomUUID(), 0,
                "{\"titular\":{\"letra\":\"" + "G".repeat(AjustesDeBloque.MAX_BYTES) + "\"}}", null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.fallas[0].campo").value("bloques"));
        guardar(campana, v1.getId(), "HISTORIA", "{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"bloques\":{}}")
                .andExpect(status().isUnprocessableContent());
        guardar(campana, v1.getId(), "HISTORIA", "{\"idPeticion\":\"" + UUID.randomUUID() + "\",\"revision\":0}")
                .andExpect(status().isUnprocessableContent());
        guardar(campana, v1.getId(), "HISTORIA", cuerpo(UUID.randomUUID(), 0, TITULAR, null, "x".repeat(61)))
                .andExpect(status().isUnprocessableContent());

        assertThat(jdbc.sql("select count(*) from crm.flyer_maquetacion").query(Long.class).single()).isZero();
        assertThat(auditoria()).isEmpty();
    }

    @Test
    @DisplayName("la auditoría dice la versión, el formato y qué cambió en cada bloque; sin actor firma «consola»")
    void detalleDeLaAuditoria() throws Exception {
        guardar("HISTORIA", UUID.randomUUID(), 0, TITULAR, null).andExpect(status().isOk());
        guardar("HISTORIA", UUID.randomUUID(), 1,
                "{\"titular\":{\"x\":96,\"y\":410,\"escala\":1.15,\"letra\":\"PLAYFAIR\"},\"boton\":{\"colores\":[\"#e0b85a\",\"#14110d\"]},"
                        + "\"foto\":{\"ancho\":540,\"alto\":1350}}", null).andExpect(status().isOk());
        guardar(campana, v1.getId(), "HISTORIA", cuerpo(UUID.randomUUID(), 2,
                "{\"titular\":{\"x\":96,\"y\":500,\"escala\":1.15,\"letra\":\"PLAYFAIR\"},\"boton\":{\"colores\":[\"#e0b85a\",\"#14110d\"]},"
                        + "\"foto\":{\"ancho\":540,\"alto\":1350}}", null, "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actualizadoPor").value("consola"));

        assertThat(auditoria()).containsExactly(
                "Andy | v1 · HISTORIA · titular (sitio, escala)",
                "Andy | v1 · HISTORIA · titular (letra), boton (color), foto (tamaño)",
                "consola | v1 · HISTORIA · titular (sitio)");
        assertThat(jdbc.sql("select entidad || ' ' || clave from crm.auditoria where accion = 'FLYER_MAQUETACION'")
                .query(String.class).list()).allMatch(f -> f.startsWith("FLYER_VERSION "));
    }

    @Test
    @DisplayName("restablecer el formato: bloques {} y fondo nulo, una revisión más y «restablecida» en la auditoría")
    void restablecer() throws Exception {
        guardar("HISTORIA", UUID.randomUUID(), 0, TITULAR, "#000000").andExpect(status().isOk());

        guardar("HISTORIA", UUID.randomUUID(), 1, "{}", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.bloques").isEmpty())
                .andExpect(jsonPath("$.fondo").doesNotExist());

        assertThat(auditoria()).last().isEqualTo("Andy | v1 · HISTORIA · restablecida");
        assertThat(jdbc.sql("select bloques from crm.flyer_maquetacion where version_id = ?").param(v1.getId())
                .query(String.class).single()).isEqualTo("{}");
    }

    @Test
    @DisplayName("cada formato tiene la suya: guardar uno no toca los otros dos (FR-112)")
    void formatosSeparados() throws Exception {
        guardar("HISTORIA", UUID.randomUUID(), 0, TITULAR, null).andExpect(status().isOk());
        guardar("VERTICAL", UUID.randomUUID(), 0, "{\"boton\":{\"x\":10}}", null).andExpect(status().isOk());
        guardar("HISTORIA", UUID.randomUUID(), 1, "{\"titular\":{\"x\":1}}", null).andExpect(status().isOk());

        mvc.perform(get("/api/admin/campanas/" + campana + "/flyer/versiones/" + v1.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maquetaciones.length()").value(2))
                .andExpect(jsonPath("$.maquetaciones[0].formato").value("VERTICAL"))
                .andExpect(jsonPath("$.maquetaciones[0].revision").value(1))
                .andExpect(jsonPath("$.maquetaciones[0].bloques.boton.x").value(10))
                .andExpect(jsonPath("$.maquetaciones[1].formato").value("HISTORIA"))
                .andExpect(jsonPath("$.maquetaciones[1].revision").value(2))
                .andExpect(jsonPath("$.maquetaciones[1].bloques.titular.x").value(1));
        assertThat(jdbc.sql("select count(*) from crm.flyer_maquetacion where formato = 'CUADRADO'")
                .query(Long.class).single()).isZero();
    }
}
