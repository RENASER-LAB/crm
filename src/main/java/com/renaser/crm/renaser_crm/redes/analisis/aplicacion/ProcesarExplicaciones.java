package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.DescargadorDeImagenes.ImagenDescargada;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.ExplicacionVista.PuntoVista;
import com.renaser.crm.renaser_crm.redes.analisis.aplicacion.PedidoDeExplicacion.PublicacionDelPedido;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Imagen;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Peticion;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Punto;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.PublicacionParaIA;
import com.renaser.crm.renaser_crm.shared.ports.AnalistaDeContenido.Resultado;

import tools.jackson.databind.ObjectMapper;

/**
 * Atiende la cola de explicaciones, <b>una</b> por vuelta (FR-031): descarga las imágenes, llama a la IA, la revisa y guarda.
 *
 * <ul>
 *   <li>Una imagen que no se puede traer no frena nada: el análisis sale con texto y cifras y {@code imagenesVistas} lo dice
 *       (FR-036, AC-16).</li>
 *   <li>Si la IA falla, o devuelve algo que {@link RevisorDeExplicacion} no acepta, queda {@code FALLIDA} o {@code BLOQUEADA}
 *       sin guardar el texto (AC-14). Nada más de la pantalla cambia.</li>
 *   <li>Nunca usa una clave pagada: un resultado de proveedor {@code CLAVE_API} se descarta.</li>
 *   <li>Nunca se registra el texto de las publicaciones ni lo que escribe la IA.</li>
 * </ul>
 */
@Service
public class ProcesarExplicaciones {

    private static final Logger log = LoggerFactory.getLogger(ProcesarExplicaciones.class);
    /** Más que el timeout de la IA (15 min) con sus descargas: pasado esto, el trabajo se cayó. */
    static final Duration INTERRUMPIDA_A_LOS = Duration.ofMinutes(30);

    private final AlmacenDeExplicaciones almacen;
    private final DescargadorDeImagenes descargador;
    private final AnalistaDeContenido analista;
    private final RevisorDeExplicacion revisor;
    private final ObjectMapper json;
    private final Clock reloj;

    public ProcesarExplicaciones(AlmacenDeExplicaciones almacen, DescargadorDeImagenes descargador, AnalistaDeContenido analista,
                                 RevisorDeExplicacion revisor, ObjectMapper json, Clock reloj) {
        this.almacen = almacen;
        this.descargador = descargador;
        this.analista = analista;
        this.revisor = revisor;
        this.json = json;
        this.reloj = reloj;
    }

    /** @return si había una explicación que atender */
    public boolean procesarSiguiente() {
        almacen.interrumpirEnCursoDesde(reloj.instant().minus(INTERRUMPIDA_A_LOS), MotivosParaPersonas.de("interrumpida"), reloj.instant());
        Optional<FilaDeExplicacion> tomada = almacen.tomarSiguiente(reloj.instant());
        if (tomada.isEmpty()) return false;
        FilaDeExplicacion fila = tomada.get();
        try {
            trabajar(fila);
        } catch (RuntimeException e) {
            log.warn("redes.analisis la explicación falló ({})", e.getClass().getSimpleName());
            almacen.terminar(fila.id(), EstadoExplicacion.FALLIDA, null, MotivosParaPersonas.de("error"), 0, null, null, reloj.instant());
        }
        return true;
    }

    private void trabajar(FilaDeExplicacion fila) {
        PedidoDeExplicacion pedido = json.readValue(fila.pedido(), PedidoDeExplicacion.class);
        List<PublicacionParaIA> paraIA = new ArrayList<>();
        int conImagen = 0;
        for (PublicacionDelPedido p : pedido.publicaciones()) {
            Optional<ImagenDescargada> imagen = p.imagenUrl() == null ? Optional.empty() : descargador.descargar(p.imagenUrl());
            if (imagen.isPresent()) conImagen++;
            paraIA.add(new PublicacionParaIA(p.ref(), p.grupo(), p.fecha(), p.texto(), p.cifras(),
                    imagen.map(i -> new Imagen(i.tipo(), i.base64())).orElse(null)));
        }
        Resultado r = analista.analizar(new Peticion(fila.id(), fila.red().name(), fila.formato().name(), pedido.cuenta(),
                pedido.desde(), pedido.hasta(), pedido.medianas(), paraIA));
        if (!r.disponible()) {
            almacen.terminar(fila.id(), EstadoExplicacion.FALLIDA, null, MotivosParaPersonas.de(r.motivo()), 0, r.proveedor(), r.modelo(), reloj.instant());
            return;
        }
        if ("CLAVE_API".equals(r.proveedor())) {
            almacen.terminar(fila.id(), EstadoExplicacion.FALLIDA, null, MotivosParaPersonas.de("sin_clave"), 0, null, null, reloj.instant());
            return;
        }
        Optional<String> problema = revisor.problema(r, pedido);
        if (problema.isPresent()) {
            // Solo la categoría: nunca el texto de la IA.
            log.warn("redes.analisis explicación bloqueada: {}", problema.get());
            almacen.terminar(fila.id(), EstadoExplicacion.BLOQUEADA, null, MotivosParaPersonas.BLOQUEADA, 0, r.proveedor(), r.modelo(), reloj.instant());
            return;
        }
        Map<String, String> ids = pedido.publicaciones().stream()
                .collect(Collectors.toMap(PublicacionDelPedido::ref, PublicacionDelPedido::publicacionId));
        TitulosEnVezDeRefs titulos = TitulosEnVezDeRefs.de(pedido);
        ResultadoGuardado guardado = new ResultadoGuardado(puntos(r.mejores(), ids, titulos), puntos(r.peores(), ids, titulos),
                puntos(r.acciones(), ids, titulos), r.suposiciones().stream().map(titulos::poner).toList());
        // Ninguna imagen vista de más de las que se mandaron.
        int vistas = Math.max(0, Math.min(r.imagenesVistas(), conImagen));
        almacen.terminar(fila.id(), EstadoExplicacion.LISTA, json.writeValueAsString(guardado), null, vistas, r.proveedor(), r.modelo(),
                reloj.instant());
    }

    private static List<PuntoVista> puntos(List<Punto> origen, Map<String, String> ids, TitulosEnVezDeRefs titulos) {
        Function<Punto, PuntoVista> convertir = p -> new PuntoVista(titulos.poner(p.texto()), p.refs().stream().map(ids::get).toList());
        return origen.stream().map(convertir).toList();
    }
}
