package com.renaser.crm.renaser_crm.redes.analisis.aplicacion;

import java.time.Instant;
import java.util.List;

import com.renaser.crm.renaser_crm.redes.analisis.dominio.Formato;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Medida;
import com.renaser.crm.renaser_crm.redes.analisis.dominio.Red;

/**
 * Las formas de {@code /api/admin/redes/analisis}, campo por campo las de {@code contracts/consola.ts} de la spec 050. Lo que
 * Meta no dio es nulo y no viene en el JSON ({@code default-property-inclusion: non_null}): la consola dice «No disponible»,
 * nunca 0. {@code vistasVideo} es la única adición al contrato: FR-018 y AC-02 piden la mediana de vistas por video.
 */
public interface Vistas {

    record MarcaVista(String id, String nombre) {
    }

    record FalloVista(Red red, String cuentaId, String nombre, String motivo, Instant ultimaBuena) {
    }

    /**
     * @param problema   por qué el último intento falló entero, para personas y sin la clave; nulo si leyó algo. Sale también si ya
     *                   hay datos guardados (FR-029)
     * @param avisoClave que la clave falta, no vale, es temporal o no tiene un permiso necesario; guardado al hacer la lectura:
     *                   la pantalla nunca consulta a Meta (FR-006, FR-030)
     */
    record LecturaVista(boolean enCurso, Instant ultimaCompleta, List<FalloVista> fallos, String problema, String avisoClave) {
    }

    record FilaCuenta(Red red, String cuentaId, String nombre, MarcaVista marca, Long seguidores, int publicaciones,
                      Medida interesVideo, Medida interesFlyer, Medida alcanceVideo, Medida alcanceFlyer, Medida vistasVideo,
                      Integer diasSinPublicar) {
    }

    record Tablero(int dias, LecturaVista lectura, List<FilaCuenta> cuentas) {
    }

    record PublicacionVista(String id, Formato formato, String tipo, Instant publicadaEn, String primeraLinea, String enlace,
                            String imagen, Double interes, Double vecesLoNormal, Long alcance, Long vistas, Long guardados,
                            Long compartidos, Long comentarios, Double multiploVistas, Double salida3s, Double segundosVistos,
                            boolean reciente, boolean pocaGente, boolean yaNoEsta) {
    }

    record DetalleFormato(Formato formato, int publicaciones, Medida interes, Medida alcance,
                          List<PublicacionVista> mejores, List<PublicacionVista> peores, List<PublicacionVista> todas,
                          int comparables, boolean sePuedeExplicar) {
    }

    record RitmoFormatoVista(Formato formato, double porSemana, double porMes) {
    }

    record RitmoVista(double porSemana, Integer huecoMasLargoDias, Integer diasSinPublicar, String diaConMas,
                      List<RitmoFormatoVista> porFormato) {
    }

    record MesVista(String mes, int reels, Double medianaVistas) {
    }

    record DetalleCuenta(int dias, LecturaVista lectura, FilaCuenta cuenta, Double vecesVideoSobreFlyer,
                         List<DetalleFormato> formatos, RitmoVista ritmo, List<MesVista> evolucion) {
    }
}
