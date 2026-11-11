package com.renaser.crm.renaser_crm.campanas.aplicacion;

import com.renaser.crm.renaser_crm.campanas.aplicacion.CampanaBloqueadaException.Motivo;
import com.renaser.crm.renaser_crm.campanas.dominio.Revision;
import com.renaser.crm.renaser_crm.campanas.dominio.Variante;
import com.renaser.crm.renaser_crm.campanas.dominio.VarianteRepository;
import com.renaser.crm.renaser_crm.campanas.dominio.Version;
import com.renaser.crm.renaser_crm.campanas.medicion.EtapasMeta;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionDelGenerador;
import com.renaser.crm.renaser_crm.campanas.medicion.MedicionVariantes;
import com.renaser.crm.renaser_crm.shared.OperacionNoPermitidaException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.PruebasDeLanding;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Landings por pasos (specs/Done/033-landings-por-pasos): los seis pasos en orden y «Publicada» solo cuando el CRM
 * comprobó, en la página real y en su dirección, que abre, que Meta recibe la visita y que una inscripción de prueba
 * llega.
 *
 * <p>Los pasos 1 a 3 no se guardan: salen de la versión vigente, su revisión ({@link Situaciones}) y la medición. Se
 * guarda lo que el CRM no puede deducir ({@code crm.campana_paso}): la dirección de una landing subida, cuándo se
 * aprobó, las tres comprobaciones y la publicación.
 */
@Service
public class PasosDeLanding implements PruebasDeLanding {

    static final String ACTOR = GestionCampanas.ACTOR;
    static final String POR_EL_CRM = "CRM";
    /** El parámetro que lleva la marca de prueba en el enlace del paso 6. */
    public static final String PARAMETRO_PRUEBA = "renaser_prueba";
    static final Duration VIGENCIA_PRUEBA = Duration.ofHours(24);
    private static final SecureRandom AZAR = new SecureRandom();

    public static final String SUBIDA = "SUBIDA";
    public static final String GENERADOR = "GENERADOR";

    /** Dónde vive una landing subida: en otra web (Systeme.io) con su dirección, o en el link del CRM. */
    public enum Modo { OTRA_WEB, LINK_DEL_CRM }

    public enum EstadoPaso { HECHO, ACTUAL, BLOQUEADO }

    /**
     * @param estado     {@code ARCHIVADA}, {@code PREPARANDO}, {@code APROBADA} (falta comprobar) o {@code PUBLICADA}
     * @param etiqueta   cómo se dice el estado: «Paso 4 de 6», «Aprobada · falta comprobar» o «Publicada»
     * @param pasoActual el primero sin terminar (1…6); 6 también cuando ya está Publicada
     */
    public record Pasos(UUID varianteId, String origen, String estado, String etiqueta, int pasoActual,
                       List<Paso> pasos, Direccion direccion, List<Comprobacion> comprobaciones,
                       boolean publicadaAntes, Instant publicadaEn, Instant aprobadaEn) {
    }

    public record Paso(int n, String clave, String titulo, EstadoPaso estado, String nota) {
    }

    /**
     * El paso 4.
     *
     * @param modo        {@code null} hasta que se elige; en el generador siempre {@code LINK_DEL_CRM}
     * @param direccion   lo que se guardó para una landing en otra web
     * @param dominio     el dominio de la dirección (o del link del CRM)
     * @param habilitado  ese dominio puede inscribir; {@code null} si todavía no hay dominio
     * @param link        el link del CRM ({@code https://<dominio>/<ruta>}) si tiene «Ruta URL»
     */
    public record Direccion(Modo modo, String direccion, String dominio, Boolean habilitado, String link) {
    }

    /** @param clave {@code ABRIO}, {@code META} o {@code PRUEBA} */
    public record Comprobacion(String clave, boolean ok, String titulo, String detalle) {
    }

    /** Lo que devuelve «Abrir la página para probar». */
    public record EnlaceDePrueba(String url, Instant venceEn) {
    }

    private record Guardado(String direccion, String direccionDominio, Instant aprobadaEn, Instant seAbrioEn,
                            String otroDominio, Instant metaEntroEn, String metaEntroPor, Instant pruebaEn,
                            Instant publicadaEn, String publicadaPor, boolean publicadaAntes) {

        static final Guardado VACIO = new Guardado(null, null, null, null, null, null, null, null, null, null, false);
    }

    private final VarianteRepository variantes;
    private final Situaciones situaciones;
    private final MedicionVariantes medicion;
    private final DominioLandings dominioLandings;
    private final DominiosHabilitados habilitados;
    private final ComprobadorDeLink comprobador;
    private final JdbcClient jdbc;
    private final AuditoriaService auditoria;
    private final Clock reloj;
    /** El origen del CRM: sin dominio de landings configurado, un sitio del generador se abre en {@code <aquí>/l/<código>/}. */
    private final String apiBase;
    /**
     * {@code renaser.campanas.pasos-obligatorios}: los pasos 3 y 4 frenan la aprobación y «Lista»/«Publicada» esperan a
     * las comprobaciones. Encendido por defecto; las pruebas anteriores a la spec 033 lo apagan.
     */
    private final boolean obligatorios;

    public PasosDeLanding(VarianteRepository variantes, Situaciones situaciones, MedicionVariantes medicion,
                          DominioLandings dominioLandings, DominiosHabilitados habilitados,
                          ComprobadorDeLink comprobador, JdbcClient jdbc, AuditoriaService auditoria, Clock reloj,
                          @Value("${renaser.campanas.api-base:}") String apiBase,
                          @Value("${renaser.campanas.pasos-obligatorios:true}") boolean obligatorios) {
        this.obligatorios = obligatorios;
        this.apiBase = apiBase == null ? "" : apiBase.strip().replaceAll("/+$", "");
        this.variantes = variantes;
        this.situaciones = situaciones;
        this.medicion = medicion;
        this.dominioLandings = dominioLandings;
        this.habilitados = habilitados;
        this.comprobador = comprobador;
        this.jdbc = jdbc;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    // ------------------------------------------------------------------ leer

    /**
     * Los pasos de una landing. Si Meta ya registró «Entró» después de aprobarla, la comprobación se marca aquí
     * (y, con las otras dos, la publica): lo que el CRM ya leyó no tiene que marcarlo una persona.
     */
    @Transactional
    public Pasos de(UUID varianteId) {
        Variante variante = variantes.findById(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        Situaciones.Situacion s = situaciones.de(variante);
        Guardado g = guardado(varianteId);
        if (g.aprobadaEn() != null && g.metaEntroEn() == null && g.publicadaEn() == null
                && aprobadaVigente(s) && metaYaLoRecibio(s, g.aprobadaEn())) {
            jdbc.sql("update crm.campana_paso set meta_entro_en = :t, meta_entro_por = :p, actualizado_en = :t "
                            + "where variante_id = :v and meta_entro_en is null")
                    .param("t", Timestamp.from(reloj.instant())).param("p", POR_EL_CRM).param("v", varianteId).update();
            auditoria.registrar(ACTOR, Acciones.VARIANTE_COMPROBADA, "VARIANTE", varianteId, null,
                    "{\"comprobacion\":\"META\",\"por\":\"CRM\"}");
            intentarPublicar(varianteId, POR_EL_CRM);
            g = guardado(varianteId);
        }
        return armar(s, g);
    }

    /** Solo la etiqueta, para las listas: «Paso 4 de 6», «Aprobada · falta comprobar», «Publicada» o «Archivada». */
    @Transactional(readOnly = true)
    public String etiqueta(Situaciones.Situacion s) {
        return armar(s, guardado(s.variante().getId())).etiqueta();
    }

    /**
     * La etiqueta de las listas y del detalle con los pasos: «Publicada», «Aprobada · falta comprobar», «Paso N de 6»
     * cuando la revisión ya está bien pero faltan la medición o la dirección, y si no la de siempre («Con hallazgos»,
     * «En revisión»…), que dice más que un número de paso.
     */
    @Transactional(readOnly = true)
    public String etiquetaConPasos(Situaciones.Situacion s) {
        if (!obligatorios || s.archivada() || s.vigente().isEmpty()) {
            return s.etiqueta();
        }
        Guardado g = guardado(s.variante().getId());
        Integer aprobada = s.variante().getVersionAprobada();
        int vigente = s.vigente().get().getNumero();
        if (g.publicadaEn() != null) {
            return aprobada != null && aprobada != vigente ? "Publicada v" + aprobada + " · v" + vigente + " sin aprobar"
                    : "Publicada";
        }
        if (aprobada != null && aprobada == vigente) {
            return "Aprobada · falta comprobar";
        }
        String deSiempre = s.etiqueta();
        if ("Lista para aprobar".equals(deSiempre) && !motivosParaAprobar(s).isEmpty()) {
            return armar(s, g).etiqueta();
        }
        return deSiempre;
    }

    /** Ya pasó las tres comprobaciones (o ya estaba aprobada antes de los pasos). */
    @Transactional(readOnly = true)
    public boolean publicada(UUID varianteId) {
        return !obligatorios || guardado(varianteId).publicadaEn() != null;
    }

    // ------------------------------------------------------------------ aprobar (pasos 3, 4 y 5)

    /**
     * Lo que le falta para poder aprobarla por los pasos 3 y 4. Vacío si ya está Publicada: una versión nueva de una
     * landing publicada sigue el camino de siempre (los cambios después de publicar son de la spec 034).
     */
    @Transactional(readOnly = true)
    public List<Motivo> motivosParaAprobar(Situaciones.Situacion s) {
        Guardado g = guardado(s.variante().getId());
        if (!obligatorios || g.publicadaEn() != null || s.vigente().isEmpty()) {
            return List.of();
        }
        List<Motivo> motivos = new ArrayList<>();
        if (!medicionLista(s)) {
            motivos.add(Motivo.MEDICION_PENDIENTE);
        }
        Direccion d = direccion(s, g);
        if (d.dominio() == null) {
            motivos.add(Motivo.DIRECCION_PENDIENTE);
        } else if (!Boolean.TRUE.equals(d.habilitado())) {
            motivos.add(Motivo.DOMINIO_NO_HABILITADO);
        }
        return motivos;
    }

    /**
     * Se aprobó la vigente: las comprobaciones empiezan de cero desde ahora (las de antes, si las había, eran de otra
     * versión). En la misma transacción que la aprobación.
     */
    @Transactional
    public void alAprobar(UUID varianteId) {
        Guardado g = guardado(varianteId);
        if (g.publicadaEn() != null) {
            return;
        }
        Timestamp ahora = Timestamp.from(reloj.instant());
        asegurarFila(varianteId);
        jdbc.sql("update crm.campana_paso set aprobada_en = :t, se_abrio_en = null, otro_dominio = null, "
                        + "meta_entro_en = null, meta_entro_por = null, prueba_en = null, actualizado_en = :t "
                        + "where variante_id = :v")
                .param("t", ahora).param("v", varianteId).update();
    }

    // ------------------------------------------------------------------ paso 4

    /**
     * La dirección donde vivirá una landing subida en otra web ({@code https://renaser.systeme.io/arequipa-ig}).
     * Vacía la quita (y la landing pasa a usar su link del CRM, si tiene). Si ya estaba aprobada, las comprobaciones
     * 1 y 3 empiezan de nuevo: las de antes eran de otro sitio.
     */
    @Transactional
    public Pasos fijarDireccion(UUID varianteId, String escrita) {
        Variante variante = variantes.bloquear(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        variante.exigirActiva();
        Situaciones.Situacion s = situaciones.de(variante);
        if (s.vigente().isPresent() && s.vigente().get().esSitio()) {
            throw new OperacionNoPermitidaException("Una landing del generador se abre en su link del CRM: elige su "
                    + "«Ruta URL»");
        }
        Guardado g = guardado(varianteId);
        if (g.publicadaEn() != null) {
            throw new OperacionNoPermitidaException("La landing ya está publicada: cambiar su dirección llegará con la "
                    + "spec 034");
        }
        String direccion = null;
        String dominio = null;
        if (escrita != null && !escrita.isBlank()) {
            URI uri = direccionValida(escrita.strip());
            direccion = uri.toString();
            dominio = uri.getHost().toLowerCase(Locale.ROOT);
        }
        Timestamp ahora = Timestamp.from(reloj.instant());
        asegurarFila(varianteId);
        boolean cambio = !java.util.Objects.equals(direccion, g.direccion());
        jdbc.sql("update crm.campana_paso set direccion = :d, direccion_dominio = :dom, actualizado_en = :t"
                        + (cambio ? ", se_abrio_en = null, otro_dominio = null, prueba_en = null" : "")
                        + " where variante_id = :v")
                .param("d", direccion).param("dom", dominio).param("t", ahora).param("v", varianteId).update();
        auditoria.registrar(ACTOR, Acciones.VARIANTE_DIRECCION_GUARDADA, "VARIANTE", varianteId, null,
                direccion == null ? "{\"direccion\":null}" : "{\"dominio\":\"" + dominio + "\"}");
        return armar(s, guardado(varianteId));
    }

    /**
     * Cambió su «Ruta URL». Si estaba aprobada y sin publicar, las comprobaciones 1 y 3 empiezan de nuevo: las de antes
     * eran de otro link.
     */
    @Transactional
    public void linkCambiado(UUID varianteId) {
        jdbc.sql("update crm.campana_paso set se_abrio_en = null, otro_dominio = null, prueba_en = null, "
                        + "actualizado_en = :t where variante_id = :v and publicada_en is null and direccion is null")
                .param("t", Timestamp.from(reloj.instant())).param("v", varianteId).update();
    }

    /** Una dirección https completa, con dominio y sin espacios. 422 si no. */
    static URI direccionValida(String escrita) {
        if (escrita.length() > 500 || escrita.chars().anyMatch(Character::isWhitespace)) {
            throw new DatoInvalidoException("La dirección no puede tener espacios. Cópiala tal cual de la barra del "
                    + "navegador, por ejemplo https://renaser.systeme.io/arequipa-ig");
        }
        try {
            URI uri = new URI(escrita);
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                throw new DatoInvalidoException("La dirección tiene que empezar con https://, por ejemplo "
                        + "https://renaser.systeme.io/arequipa-ig");
            }
            String host = uri.getHost();
            if (host == null || !host.contains(".") || host.startsWith(".") || host.endsWith(".")) {
                throw new DatoInvalidoException("A la dirección le falta el dominio, por ejemplo "
                        + "https://renaser.systeme.io/arequipa-ig");
            }
            return new URI("https", null, host.toLowerCase(Locale.ROOT), uri.getPort(), uri.getPath(), uri.getQuery(),
                    null);
        } catch (URISyntaxException e) {
            throw new DatoInvalidoException("Esa dirección no se puede abrir. Cópiala tal cual de la barra del "
                    + "navegador, por ejemplo https://renaser.systeme.io/arequipa-ig");
        }
    }

    // ------------------------------------------------------------------ paso 6

    /** «Abrir la página para probar»: su dirección con una marca de prueba que vale 24 horas. */
    @Transactional
    public EnlaceDePrueba enlaceDePrueba(UUID varianteId) {
        Variante variante = variantes.findById(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        variante.exigirActiva();
        Situaciones.Situacion s = situaciones.de(variante);
        Guardado g = guardado(varianteId);
        if (!aprobadaVigente(s)) {
            throw new OperacionNoPermitidaException("Primero apruébala: la prueba se hace con la página aprobada");
        }
        String base = abrirEn(s, g);
        if (base == null) {
            throw new OperacionNoPermitidaException("Falta decir dónde vive la página (paso 4)");
        }
        byte[] bytes = new byte[18];
        AZAR.nextBytes(bytes);
        String marca = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant ahora = reloj.instant();
        Instant vence = ahora.plus(VIGENCIA_PRUEBA);
        jdbc.sql("insert into crm.campana_marca_prueba (marca, variante_id, pedida_por, vence_en, creada_en) "
                        + "values (:m, :v, :p, :vence, :t)")
                .param("m", marca).param("v", varianteId).param("p", ACTOR).param("vence", Timestamp.from(vence))
                .param("t", Timestamp.from(ahora)).update();
        auditoria.registrar(ACTOR, Acciones.VARIANTE_PRUEBA_PEDIDA, "VARIANTE", varianteId, null, null);
        return new EnlaceDePrueba(base + (base.contains("?") ? "&" : "?") + PARAMETRO_PRUEBA + "=" + marca, vence);
    }

    /** «Ya lo vi en Meta»: la persona confirma que Meta recibió «Entró». */
    @Transactional
    public Pasos vistoEnMeta(UUID varianteId) {
        Variante variante = variantes.bloquear(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        variante.exigirActiva();
        Situaciones.Situacion s = situaciones.de(variante);
        if (!aprobadaVigente(s) || guardado(varianteId).aprobadaEn() == null) {
            throw new OperacionNoPermitidaException("Primero apruébala y ábrela en su dirección");
        }
        int cambiadas = jdbc.sql("update crm.campana_paso set meta_entro_en = :t, meta_entro_por = :p, "
                        + "actualizado_en = :t where variante_id = :v and meta_entro_en is null")
                .param("t", Timestamp.from(reloj.instant())).param("p", ACTOR).param("v", varianteId).update();
        if (cambiadas > 0) {
            auditoria.registrar(ACTOR, Acciones.VARIANTE_COMPROBADA, "VARIANTE", varianteId, null,
                    "{\"comprobacion\":\"META\",\"por\":\"persona\"}");
            intentarPublicar(varianteId, ACTOR);
        }
        return armar(s, guardado(varianteId));
    }

    /**
     * Abre su link desde el servidor (comprobación 1 de una landing del generador, o de una subida que vive en el
     * link del CRM y todavía no recibió visitas). No se marca si no responde o responde otra página.
     */
    @Transactional
    public Pasos comprobarLink(UUID varianteId) {
        Variante variante = variantes.findById(varianteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la variante " + varianteId));
        variante.exigirActiva();
        Situaciones.Situacion s = situaciones.de(variante);
        Guardado g = guardado(varianteId);
        if (!aprobadaVigente(s) || g.aprobadaEn() == null) {
            throw new OperacionNoPermitidaException("Primero apruébala");
        }
        Direccion d = direccion(s, g);
        if (d.modo() != Modo.LINK_DEL_CRM || d.link() == null) {
            throw new OperacionNoPermitidaException("Esta landing vive en otra web: se comprueba al abrirla allí");
        }
        ComprobadorDeLink.Resultado r = comprobador.abrir(d.link(), variante.getCodigo());
        Timestamp ahora = Timestamp.from(reloj.instant());
        if (r == ComprobadorDeLink.Resultado.ABRIO) {
            int cambiadas = jdbc.sql("update crm.campana_paso set se_abrio_en = :t, otro_dominio = null, "
                            + "actualizado_en = :t where variante_id = :v and se_abrio_en is null")
                    .param("t", ahora).param("v", varianteId).update();
            if (cambiadas > 0) {
                auditoria.registrar(ACTOR, Acciones.VARIANTE_COMPROBADA, "VARIANTE", varianteId, null,
                        "{\"comprobacion\":\"ABRIO\",\"por\":\"CRM\"}");
                intentarPublicar(varianteId, ACTOR);
            }
            return armar(s, guardado(varianteId));
        }
        throw new OperacionNoPermitidaException(r == ComprobadorDeLink.Resultado.NO_ES_LA_PAGINA
                ? "El link responde, pero no con esta landing. Revisa que la «Ruta URL» sea la de esta landing."
                : "No pudimos abrir el link. Revisa tu conexión o vuelve a intentarlo en un minuto.");
    }

    /**
     * Llegó una visita «entró» desde {@code dominio} (la cuenta {@code medicion.js}). Si la landing está aprobada y es
     * su dominio, marca la comprobación 1; si es otro, lo deja anotado para decírselo a la persona.
     */
    @Transactional
    public void visita(UUID varianteId, String dominio) {
        if (dominio == null) {
            return;
        }
        Guardado g = guardado(varianteId);
        if (g.aprobadaEn() == null || g.publicadaEn() != null) {
            return;
        }
        Variante variante = variantes.findById(varianteId).orElse(null);
        if (variante == null || variante.archivada()) {
            return;
        }
        Situaciones.Situacion s = situaciones.de(variante);
        String suyo = direccion(s, g).dominio();
        String llegado = sinPuerto(dominio.strip().toLowerCase(Locale.ROOT));
        Timestamp ahora = Timestamp.from(reloj.instant());
        if (suyo != null && suyo.equals(llegado)) {
            int cambiadas = jdbc.sql("update crm.campana_paso set se_abrio_en = :t, otro_dominio = null, "
                            + "actualizado_en = :t where variante_id = :v and se_abrio_en is null")
                    .param("t", ahora).param("v", varianteId).update();
            if (cambiadas > 0) {
                auditoria.registrar(ACTOR, Acciones.VARIANTE_COMPROBADA, "VARIANTE", varianteId, null,
                        "{\"comprobacion\":\"ABRIO\",\"por\":\"visita\"}");
                intentarPublicar(varianteId, POR_EL_CRM);
            }
        } else if (g.seAbrioEn() == null) {
            jdbc.sql("update crm.campana_paso set otro_dominio = :d, actualizado_en = :t where variante_id = :v")
                    .param("d", llegado.length() > 253 ? llegado.substring(0, 253) : llegado).param("t", ahora)
                    .param("v", varianteId).update();
        }
    }

    /** {@link PruebasDeLanding}: la inscripción de prueba del paso 6. */
    @Override
    @Transactional
    public boolean recibir(String marca, String codigo, String dominio) {
        if (marca == null || marca.isBlank() || marca.length() > 64) {
            return false;
        }
        Optional<Object[]> fila = jdbc.sql("select variante_id, vence_en from crm.campana_marca_prueba where marca = :m")
                .param("m", marca.strip())
                .query((rs, n) -> new Object[] {rs.getObject("variante_id", UUID.class),
                        rs.getTimestamp("vence_en").toInstant()})
                .optional();
        if (fila.isEmpty()) {
            return false;
        }
        UUID varianteId = (UUID) fila.get()[0];
        Instant vence = (Instant) fila.get()[1];
        Variante variante = variantes.findById(varianteId).orElse(null);
        Instant ahora = reloj.instant();
        boolean deOtra = variante == null || (codigo != null && !codigo.isBlank()
                && !codigo.strip().equalsIgnoreCase(variante.getCodigo()));
        if (deOtra || !ahora.isBefore(vence)) {
            // Se procesa como un registro normal: no se puede saber si lo era. Queda el rastro (constitución VI).
            auditoria.registrarSiempre("landing", Acciones.VARIANTE_PRUEBA_NO_VALIDA, "VARIANTE", varianteId, null,
                    deOtra ? "{\"motivo\":\"OTRA_LANDING\"}" : "{\"motivo\":\"VENCIDA\"}");
            return false;
        }
        String llegado = dominio == null ? null : sinPuerto(dominioDe(dominio));
        jdbc.sql("insert into crm.campana_prueba_recibida (id, variante_id, marca, dominio, recibida_en) "
                        + "values (:id, :v, :m, :d, :t)")
                .param("id", Uuid7.nuevo()).param("v", varianteId).param("m", marca.strip()).param("d", llegado)
                .param("t", Timestamp.from(ahora)).update();
        asegurarFila(varianteId);
        int cambiadas = jdbc.sql("update crm.campana_paso set prueba_en = :t, actualizado_en = :t "
                        + "where variante_id = :v and prueba_en is null and aprobada_en is not null "
                        + "and publicada_en is null")
                .param("t", Timestamp.from(ahora)).param("v", varianteId).update();
        auditoria.registrar("landing", Acciones.VARIANTE_PRUEBA_RECIBIDA, "VARIANTE", varianteId, null,
                llegado == null ? null : "{\"dominio\":\"" + llegado.replace("\"", "") + "\"}");
        if (cambiadas > 0) {
            intentarPublicar(varianteId, POR_EL_CRM);
        }
        return true;
    }

    // ------------------------------------------------------------------ internos

    /** Las tres en verde → Publicada. Una sola vez aunque lleguen dos señales a la vez. */
    private void intentarPublicar(UUID varianteId, String por) {
        Timestamp ahora = Timestamp.from(reloj.instant());
        int publicada = jdbc.sql("update crm.campana_paso set publicada_en = :t, publicada_por = :p, actualizado_en = :t "
                        + "where variante_id = :v and publicada_en is null and se_abrio_en is not null "
                        + "and meta_entro_en is not null and prueba_en is not null")
                .param("t", ahora).param("p", por).param("v", varianteId).update();
        if (publicada > 0) {
            auditoria.registrar(ACTOR, Acciones.VARIANTE_PUBLICADA, "VARIANTE", varianteId, null, null);
        }
    }

    private void asegurarFila(UUID varianteId) {
        jdbc.sql("insert into crm.campana_paso (variante_id, actualizado_en) select :v, :t "
                        + "where not exists (select 1 from crm.campana_paso where variante_id = :v)")
                .param("v", varianteId).param("t", Timestamp.from(reloj.instant())).update();
    }

    private Guardado guardado(UUID varianteId) {
        return jdbc.sql("select direccion, direccion_dominio, aprobada_en, se_abrio_en, otro_dominio, meta_entro_en, "
                        + "meta_entro_por, prueba_en, publicada_en, publicada_por, publicada_antes "
                        + "from crm.campana_paso where variante_id = :v")
                .param("v", varianteId)
                .query((rs, n) -> new Guardado(rs.getString("direccion"), rs.getString("direccion_dominio"),
                        instante(rs.getTimestamp("aprobada_en")), instante(rs.getTimestamp("se_abrio_en")),
                        rs.getString("otro_dominio"), instante(rs.getTimestamp("meta_entro_en")),
                        rs.getString("meta_entro_por"), instante(rs.getTimestamp("prueba_en")),
                        instante(rs.getTimestamp("publicada_en")), rs.getString("publicada_por"),
                        rs.getBoolean("publicada_antes")))
                .optional().orElse(Guardado.VACIO);
    }

    private static Instant instante(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static boolean esSitio(Situaciones.Situacion s) {
        return s.vigente().map(Version::esSitio).orElse(false);
    }

    private static boolean aprobadaVigente(Situaciones.Situacion s) {
        Integer aprobada = s.variante().getVersionAprobada();
        return aprobada != null && s.vigente().isPresent() && aprobada == s.vigente().get().getNumero();
    }

    /** Paso 2: revisada, al día con el evento y sin nada que bloquee. */
    private static boolean revisada(Situaciones.Situacion s) {
        return s.vigente().isPresent() && s.revision() != null && s.revision().getEstado() != Revision.Estado.EN_CURSO
                && !s.desactualizada() && !s.bloqueantesAbiertos();
    }

    private MedicionVariantes.Vista vistaMedicion(Situaciones.Situacion s) {
        return medicion.vista(s.variante(), s.campana(), s.evento().nombre(), s.vigente());
    }

    /** Paso 3: subida, Pixel y etapas guardados en el CRM; generador, la medición que trajo la página. */
    private boolean medicionLista(Situaciones.Situacion s) {
        if (s.vigente().isEmpty()) {
            return false;
        }
        MedicionVariantes.Vista m = vistaMedicion(s);
        if (esSitio(s)) {
            return m.configurada() && m.pixelId() != null;
        }
        return m.configurada() && m.pixelId() != null && !m.etapas().isEmpty();
    }

    private Direccion direccion(Situaciones.Situacion s, Guardado g) {
        Variante v = s.variante();
        String link = dominioLandings.enlace(v.getDominioUrl(), v.getRutaUrl());
        if (!esSitio(s) && g.direccion() != null) {
            return new Direccion(Modo.OTRA_WEB, g.direccion(), g.direccionDominio(),
                    habilitados.habilitado(g.direccionDominio()), link);
        }
        if (link != null) {
            String dominio = dominioLandings.conectado(v.getDominioUrl());
            return new Direccion(Modo.LINK_DEL_CRM, null, dominio, dominio == null ? null : habilitados.habilitado(dominio),
                    link);
        }
        if (esSitio(s) && dominioLandings.dominio().isEmpty() && !apiBase.isEmpty()) {
            // Sin dominio de landings (un CRM sin subdominio): el sitio se abre en el propio CRM, que siempre inscribe.
            String propio = URI.create(apiBase).getHost();
            return new Direccion(Modo.LINK_DEL_CRM, null, propio, Boolean.TRUE, apiBase + "/l/" + v.getCodigo() + "/");
        }
        return new Direccion(esSitio(s) ? Modo.LINK_DEL_CRM : null, null, null, null, null);
    }

    /** Dónde se abre la página para probarla: su dirección en otra web o su link del CRM. */
    private String abrirEn(Situaciones.Situacion s, Guardado g) {
        Direccion d = direccion(s, g);
        return d.modo() == Modo.OTRA_WEB ? d.direccion() : d.link();
    }

    /** Meta registró «Entró» de su Pixel en la hora de la aprobación o después. */
    private boolean metaYaLoRecibio(Situaciones.Situacion s, Instant aprobadaEn) {
        MedicionVariantes.Vista m = vistaMedicion(s);
        String pixel = m.pixelId();
        if (pixel == null) {
            return false;
        }
        String evento = null;
        if (esSitio(s)) {
            MedicionDelGenerador gen = m.generador();
            if (gen == null || !gen.real()) {
                return false;
            }
            evento = gen.etapas().stream().filter(e -> "entro".equals(e.disparador())).map(MedicionDelGenerador.Etapa::evento)
                    .findFirst().orElse(null);
        } else {
            evento = m.etapas().stream().filter(e -> "entro".equals(e.disparador()))
                    .map(e -> EtapasMeta.evento(m.prefijo(), e.nombre())).findFirst().orElse(null);
        }
        if (evento == null) {
            return false;
        }
        Instant desde = aprobadaEn.truncatedTo(ChronoUnit.HOURS);
        return jdbc.sql("select count(*) from crm.meta_pixel_conteo where pixel_id = :p and evento = :e "
                        + "and hora >= :h and conteo > 0")
                .param("p", pixel).param("e", evento).param("h", Timestamp.from(desde)).query(Long.class).single() > 0;
    }

    private Pasos armar(Situaciones.Situacion s, Guardado g) {
        UUID id = s.variante().getId();
        boolean sitio = esSitio(s);
        String origen = s.vigente().isEmpty() ? null : sitio ? GENERADOR : SUBIDA;
        Direccion d = s.vigente().isEmpty() ? new Direccion(null, g.direccion(), g.direccionDominio(), null, null)
                : direccion(s, g);
        List<Comprobacion> comprobaciones = comprobaciones(s, g, d);
        if (s.archivada()) {
            return new Pasos(id, origen, "ARCHIVADA", "Archivada", 1, List.of(), d, comprobaciones,
                    g.publicadaAntes(), g.publicadaEn(), g.aprobadaEn());
        }
        boolean publicada = g.publicadaEn() != null;
        MedicionVariantes.Vista m = s.vigente().isPresent() ? vistaMedicion(s) : null;
        boolean[] hecho = {
                s.vigente().isPresent(),
                revisada(s),
                m != null && medicionLista(s),
                d.dominio() != null && Boolean.TRUE.equals(d.habilitado()),
                aprobadaVigente(s) && g.aprobadaEn() != null,
                publicada
        };
        int actual = 6;
        if (!publicada) {
            for (int i = 0; i < hecho.length; i++) {
                if (!hecho[i]) {
                    actual = i + 1;
                    break;
                }
            }
        }
        String[] titulos = {"Página", "Revisión", "Medición", sitio ? "Link" : "Dirección", "Aprobar", "Comprobar"};
        String[] claves = {"PAGINA", "REVISION", "MEDICION", "DIRECCION", "APROBAR", "COMPROBAR"};
        List<Paso> pasos = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            int n = i + 1;
            EstadoPaso estado = publicada || n < actual ? EstadoPaso.HECHO : n == actual ? EstadoPaso.ACTUAL
                    : EstadoPaso.BLOQUEADO;
            String nota = estado == EstadoPaso.BLOQUEADO ? "Después del paso " + (n - 1)
                    : estado == EstadoPaso.HECHO ? notaHecha(n, s, m, d, g, comprobaciones) : notaActual(n, s, d,
                    comprobaciones);
            pasos.add(new Paso(n, claves[i], titulos[i], estado, nota));
        }
        String estado;
        String etiqueta;
        if (publicada) {
            estado = "PUBLICADA";
            etiqueta = "Publicada";
        } else if (actual == 6) {
            estado = "APROBADA";
            etiqueta = "Aprobada · falta comprobar";
        } else {
            estado = "PREPARANDO";
            etiqueta = "Paso " + actual + " de 6";
        }
        return new Pasos(id, origen, estado, etiqueta, actual, pasos, d, comprobaciones, g.publicadaAntes(),
                g.publicadaEn(), g.aprobadaEn());
    }

    private String notaHecha(int n, Situaciones.Situacion s, MedicionVariantes.Vista m, Direccion d, Guardado g,
                             List<Comprobacion> comprobaciones) {
        boolean sitio = esSitio(s);
        return switch (n) {
            case 1 -> (sitio ? "Hecha en el generador" : "Código subido") + " · v"
                    + s.vigente().map(Version::getNumero).orElse(0);
            case 2 -> "Todo coincide con la campaña";
            case 3 -> m == null ? "" : (m.pixelNombre() != null ? m.pixelNombre() : "Pixel " + m.pixelId()) + " · "
                    + m.etapas().size() + (m.etapas().size() == 1 ? " etapa" : " etapas");
            case 4 -> d.modo() == Modo.OTRA_WEB ? d.dominio() + " · habilitado" : d.link() == null ? ""
                    : d.link().replaceFirst("^https://", "");
            case 5 -> "Aprobada";
            default -> g.publicadaAntes() ? "Publicada antes de los pasos" : "Publicada";
        };
    }

    private static String notaActual(int n, Situaciones.Situacion s, Direccion d, List<Comprobacion> comprobaciones) {
        return switch (n) {
            case 1 -> "Sube o pega la página";
            case 2 -> s.revision() == null || s.revision().getEstado() == Revision.Estado.EN_CURSO ? "Revisando…"
                    : s.desactualizada() ? "Cambió la campaña: vuelve a revisar" : "Hay algo que corregir";
            case 3 -> "Elige el Pixel y las etapas";
            case 4 -> d.dominio() != null && !Boolean.TRUE.equals(d.habilitado()) ? d.dominio() + " · falta habilitarlo"
                    : esSitio(s) ? "Elige el link" : "Di dónde vivirá la página";
            case 5 -> "Toca ahora";
            default -> comprobaciones.stream().filter(Comprobacion::ok).count() + " de 3 comprobadas";
        };
    }

    private List<Comprobacion> comprobaciones(Situaciones.Situacion s, Guardado g, Direccion d) {
        String dominio = d.dominio() == null ? "su dirección" : d.dominio();
        Comprobacion abrio = g.seAbrioEn() != null
                ? new Comprobacion("ABRIO", true, "Se abrió en " + dominio,
                d.modo() == Modo.LINK_DEL_CRM && esSitio(s) ? "El CRM abrió el link y respondió esta landing"
                        : "Llegó una visita desde " + dominio)
                : new Comprobacion("ABRIO", false, "Se abrió en " + dominio,
                g.otroDominio() != null ? "La página se abrió en " + g.otroDominio() + ", no en " + dominio
                        : d.modo() == Modo.LINK_DEL_CRM && esSitio(s) ? "Falta: el CRM abre el link al llegar aquí"
                        : "Falta: abre la página desde «Abrir la página para probar»");
        MedicionVariantes.Vista m = s.vigente().isPresent() && g.aprobadaEn() != null ? vistaMedicion(s) : null;
        String pixel = m == null ? "su Pixel" : m.pixelNombre() != null ? m.pixelNombre()
                : m.pixelId() != null ? "el Pixel " + m.pixelId() : "su Pixel";
        Comprobacion meta = g.metaEntroEn() != null
                ? new Comprobacion("META", true, "Meta recibió «Entró» con " + pixel,
                POR_EL_CRM.equals(g.metaEntroPor()) ? "El CRM lo leyó en el Pixel" : "Lo confirmó una persona en Meta")
                : new Comprobacion("META", false, "Meta recibió «Entró» con " + pixel,
                "Falta: míralo en el Administrador de eventos de Meta y confírmalo aquí");
        Comprobacion prueba = g.pruebaEn() != null
                ? new Comprobacion("PRUEBA", true, "Una inscripción de prueba llegó al CRM",
                "No cuenta en los números ni le escribe a nadie")
                : new Comprobacion("PRUEBA", false, "Falta: una inscripción de prueba",
                "Llena el formulario de la página que abriste desde aquí");
        return List.of(abrio, meta, prueba);
    }

    private static String sinPuerto(String host) {
        int dos = host.indexOf(':');
        return dos >= 0 ? host.substring(0, dos) : host;
    }

    /** {@code https://renaser.systeme.io} (la cabecera Origin) → {@code renaser.systeme.io}. */
    private static String dominioDe(String origen) {
        String o = origen.strip().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "");
        int barra = o.indexOf('/');
        o = barra >= 0 ? o.substring(0, barra) : o;
        return o.length() > 253 ? o.substring(0, 253) : o;
    }
}
