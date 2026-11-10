package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Activo;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Borde;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Estado;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Lectura;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Tipo;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Carga las cuentas del portafolio de Meta (spec 029, reglas 7 a 13): lista todo, deja lo nuevo «Sin asignar», marca
 * «Por reconectar» o «Sin acceso» lo que dejó de aparecer y <b>nunca borra</b>.
 *
 * <p>Meta se lee por borde. Si uno falla por permisos o por límite de uso, ese borde se detiene y los demás siguen; con
 * límite, no se vuelve a llamar a ese borde hasta que pase lo que Meta dijo ({@code estimated_time_to_regain_access}).
 * Solo cuando <b>todos</b> los bordes de un tipo se leyeron completos se marca lo que desapareció: una lectura a medias
 * jamás deja a una cuenta «sin acceso». Los registros llevan conteos y nombres de borde, nunca claves ni respuestas.
 */
@Service
public class SincronizarCuentasMeta {

    private static final Logger log = LoggerFactory.getLogger(SincronizarCuentasMeta.class);
    private static final int ESPERA_MINIMA_SEGUNDOS = 60;

    /** @param estado COMPLETA, PERMISO_FALTANTE, LIMITE, EN_ESPERA, CLAVE_INVALIDA o ERROR */
    public record ResultadoDeBorde(String borde, String ruta, String estado, String permisoFaltante, Instant esperaHasta,
                                   String mensaje, int encontrados) {
    }

    public record NumeroSinConectar(String nombre, String numero) {
    }

    public record Resultado(Instant en, int nuevas, int porReconectar, List<ResultadoDeBorde> bordes,
                            List<String> permisosFaltantes, List<NumeroSinConectar> numerosSinConectar,
                            boolean botDisponible) {
    }

    private final PortafolioMeta portafolio;
    private final RepositorioDeMarcas repositorio;
    private final NumerosWhatsApp numeros;
    private final AuditoriaService auditoria;
    private final MarcasProperties propiedades;
    private final Clock reloj;

    private final Map<Borde, Instant> esperas = new ConcurrentHashMap<>();
    private final AtomicBoolean enCurso = new AtomicBoolean();
    private final AtomicReference<Resultado> ultima = new AtomicReference<>();

    public SincronizarCuentasMeta(PortafolioMeta portafolio, RepositorioDeMarcas repositorio, NumerosWhatsApp numeros,
                                  AuditoriaService auditoria, MarcasProperties propiedades, Clock reloj) {
        this.portafolio = portafolio;
        this.repositorio = repositorio;
        this.numeros = numeros;
        this.auditoria = auditoria;
        this.propiedades = propiedades;
        this.reloj = reloj;
    }

    /** El resultado de la última sincronización de este arranque; nulo si todavía no hubo ninguna. */
    public Resultado ultima() {
        return ultima.get();
    }

    public boolean habilitada() {
        return propiedades.meta().habilitado();
    }

    public Resultado sincronizar(String actor) {
        if (!habilitada()) {
            throw new RechazoConCodigoException(409, "meta_apagado",
                    "La carga automática de cuentas está apagada. Las cuentas se siguen cargando a mano desde Redes.");
        }
        if (!portafolio.configurado()) {
            throw new RechazoConCodigoException(409, "meta_sin_clave",
                    "Falta el token del portafolio de Meta en la configuración del servidor.");
        }
        if (!enCurso.compareAndSet(false, true)) {
            throw new RechazoConCodigoException(409, "sincronizacion_en_curso", "Ya hay una sincronización en curso.");
        }
        try {
            Resultado r = correr();
            ultima.set(r);
            auditoria.registrar(actor, Acciones.CUENTAS_META_SINCRONIZADAS, "cuenta_meta", null, null,
                    "nuevas=" + r.nuevas() + ", porReconectar=" + r.porReconectar() + ", permisosFaltantes=" + r.permisosFaltantes());
            log.info("marcas.sincronizar: {} nuevas, {} por reconectar, permisos faltantes {}", r.nuevas(), r.porReconectar(),
                    r.permisosFaltantes());
            return r;
        } finally {
            enCurso.set(false);
        }
    }

    private Resultado correr() {
        Instant ahora = reloj.instant();
        String idPortafolio = portafolio.idPortafolio();
        List<ResultadoDeBorde> bordes = new ArrayList<>();
        List<String> permisos = new ArrayList<>();
        Map<Tipo, Boolean> completo = new EnumMap<>(Tipo.class);
        Map<Tipo, Set<String>> vistos = new EnumMap<>(Tipo.class);
        List<Activo> numerosDeMeta = new ArrayList<>();
        int nuevas = 0;

        for (Borde borde : Borde.values()) {
            completo.putIfAbsent(borde.tipo(), true);
            Instant espera = esperas.get(borde);
            if (espera != null && espera.isAfter(ahora)) {
                bordes.add(new ResultadoDeBorde(borde.name(), borde.ruta(), "EN_ESPERA", null, espera,
                        "Meta pidió esperar: no se vuelve a llamar hasta " + espera + ".", 0));
                completo.put(borde.tipo(), false);
                continue;
            }
            esperas.remove(borde);
            Lectura lectura = portafolio.leer(borde);
            if (lectura.esperaSegundos() > 0 || lectura.estado() == Estado.LIMITE) {
                esperas.put(borde, ahora.plusSeconds(Math.max(lectura.esperaSegundos(), ESPERA_MINIMA_SEGUNDOS)));
            }
            if (lectura.estado() != Estado.COMPLETA) completo.put(borde.tipo(), false);
            if (lectura.estado() == Estado.PERMISO_FALTANTE && lectura.permisoFaltante() != null
                    && !permisos.contains(lectura.permisoFaltante())) {
                permisos.add(lectura.permisoFaltante());
            }
            // Lo que sí llegó se guarda aunque la lectura haya quedado a medias: insertar nunca hace daño.
            for (Activo a : lectura.activos()) {
                switch (a.tipo()) {
                    case PAGINA_FACEBOOK -> {
                        nuevas += repositorio.guardarRed("FACEBOOK", a, idPortafolio, ahora) ? 1 : 0;
                        vistos.computeIfAbsent(Tipo.PAGINA_FACEBOOK, t -> new HashSet<>()).add(a.idExterno());
                    }
                    case INSTAGRAM -> {
                        nuevas += repositorio.guardarRed("INSTAGRAM", a, idPortafolio, ahora) ? 1 : 0;
                        vistos.computeIfAbsent(Tipo.INSTAGRAM, t -> new HashSet<>()).add(a.idExterno());
                    }
                    case CUENTA_ANUNCIOS -> {
                        nuevas += repositorio.guardarAnuncios(a, idPortafolio, ahora) ? 1 : 0;
                        vistos.computeIfAbsent(Tipo.CUENTA_ANUNCIOS, t -> new HashSet<>()).add(a.idExterno());
                    }
                    case NUMERO_WHATSAPP -> numerosDeMeta.add(a);
                }
            }
            bordes.add(new ResultadoDeBorde(borde.name(), borde.ruta(), lectura.estado().name(),
                    lectura.permisoFaltante(), esperas.get(borde), lectura.mensaje(), lectura.activos().size()));
        }

        int perdidas = 0;
        // Instagram sale de las páginas: si las páginas no se leyeron completas, tampoco se sabe qué Instagram falta.
        if (completo.getOrDefault(Tipo.PAGINA_FACEBOOK, false)) {
            perdidas += repositorio.marcarRedesPerdidas("FACEBOOK", idPortafolio, vistos.getOrDefault(Tipo.PAGINA_FACEBOOK, Set.of()), ahora);
            perdidas += repositorio.marcarRedesPerdidas("INSTAGRAM", idPortafolio, vistos.getOrDefault(Tipo.INSTAGRAM, Set.of()), ahora);
        }
        if (completo.getOrDefault(Tipo.CUENTA_ANUNCIOS, false)) {
            perdidas += repositorio.marcarAnunciosPerdidos(idPortafolio, vistos.getOrDefault(Tipo.CUENTA_ANUNCIOS, Set.of()), ahora);
        }

        List<NumeroSinConectar> sinConectar = new ArrayList<>();
        boolean bot = true;
        try {
            Set<String> delBot = new HashSet<>();
            for (NumerosWhatsApp.Numero n : numeros.disponibles()) {
                if (n.numeroVisible() != null) delBot.add(digitos(n.numeroVisible()));
            }
            for (Activo a : numerosDeMeta) {
                if (!delBot.contains(digitos(a.usuario()))) sinConectar.add(new NumeroSinConectar(a.nombre(), a.usuario()));
            }
        } catch (NumerosWhatsApp.NoDisponible e) {
            bot = false;
        }
        return new Resultado(ahora, nuevas, perdidas, bordes, permisos, sinConectar, bot);
    }

    private static String digitos(String numero) {
        return numero == null ? "" : numero.replaceAll("\\D", "");
    }
}
