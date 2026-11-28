package com.renaser.crm.renaser_crm.marcas.aplicacion;

import com.renaser.crm.renaser_crm.marcas.dominio.Marca;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta.Activo;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Lo que el módulo necesita de la base. Lo implementa {@code infraestructura.MarcasJdbc}. */
public interface RepositorioDeMarcas {

    /** Los tipos de cuenta de la API: lo que va en {@code /cuentas-meta/{tipo}/{id}/marca}. */
    enum TipoDeCuenta {
        FACEBOOK("facebook"), INSTAGRAM("instagram"), WHATSAPP("whatsapp"), ANUNCIOS("anuncios");

        private final String ruta;

        TipoDeCuenta(String ruta) {
            this.ruta = ruta;
        }

        public String ruta() {
            return ruta;
        }

        public static Optional<TipoDeCuenta> deRuta(String ruta) {
            for (TipoDeCuenta t : values()) {
                if (t.ruta.equalsIgnoreCase(ruta)) return Optional.of(t);
            }
            return Optional.empty();
        }
    }

    /**
     * Una cuenta de Meta tal como la ve la consola.
     *
     * @param estado ACTIVA, PAUSADA, LIMITADA, REQUIERE_RECONEXION (por reconectar), SIN_ACCESO, CONECTADO o POR_CONECTAR
     */
    record Cuenta(TipoDeCuenta tipo, UUID id, String idExterno, String nombre, String usuario, UUID marcaId,
                  String estado, boolean compartida, String dueno) {

        public Cuenta conNombre(String nuevo, String nuevoUsuario) {
            return new Cuenta(tipo, id, idExterno, nuevo, nuevoUsuario, marcaId, estado, compartida, dueno);
        }
    }

    // ------------------------------------------------------------------ marcas

    List<Marca> marcas(boolean conArchivadas);

    Optional<Marca> marca(UUID id);

    Optional<Marca> marcaPorSlug(String slug);

    void insertar(Marca marca);

    void actualizar(Marca marca);

    /** Fija o quita (con {@code null}) la referencia al logo. El archivo queda en el almacén. */
    void guardarLogo(UUID id, Marca.Logo logo, Instant ahora);

    /** Cuántas cuentas tiene asignadas cada marca (de los cuatro tipos). */
    Map<UUID, Integer> cuentasPorMarca();

    /** Cuántos eventos (activos y archivados) organiza cada marca (V59). */
    Map<UUID, Integer> eventosPorMarca();

    /**
     * Los registros de los eventos de esa marca, uno por persona (su primera atribución), agrupados por la cuenta de Meta
     * que la trajo ({@code cuentaId} nulo = sin cuenta: el enlace general o un registro directo). Entre {@code desde}
     * (incluida) y {@code hasta} (excluida); cualquiera de las dos puede ser nula.
     */
    List<FilaDeAtribucion> atribucionDe(UUID marcaId, Instant desde, Instant hasta);

    /** @param cuentaMarcaId la marca de la cuenta que anunció, que puede ser otra que la del evento */
    record FilaDeAtribucion(UUID cuentaId, String red, String usuario, UUID cuentaMarcaId, String cuentaMarca,
                            long registros) {
    }

    // ------------------------------------------------------------------ cuentas

    /** Páginas, Instagram y cuentas de anuncios (los números de WhatsApp los trae el bot). */
    List<Cuenta> cuentasEnElCrm();

    /** {@code cuenta_id} del bot → marca. */
    Map<UUID, UUID> marcasDeNumeros();

    boolean asignarRed(UUID cuentaId, TipoDeCuenta tipo, UUID marcaId);

    boolean asignarAnuncios(UUID cuentaId, UUID marcaId);

    void asignarNumero(UUID cuentaId, UUID marcaId, Instant ahora);

    // ------------------------------------------------------------------ sincronización

    /** @return {@code true} si la cuenta es nueva («Sin asignar») */
    boolean guardarRed(String red, Activo activo, String idPortafolio, Instant ahora);

    boolean guardarAnuncios(Activo activo, String idPortafolio, Instant ahora);

    /** Las cuentas de esa red que vinieron de este portafolio y ya no aparecen: pasan a «Por reconectar». */
    int marcarRedesPerdidas(String red, String idPortafolio, Set<String> vistas, Instant ahora);

    /** Las cuentas de anuncios que ya no aparecen: pasan a «Sin acceso». */
    int marcarAnunciosPerdidos(String idPortafolio, Set<String> vistas, Instant ahora);
}
