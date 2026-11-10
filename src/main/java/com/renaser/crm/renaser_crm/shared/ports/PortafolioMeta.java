package com.renaser.crm.renaser_crm.shared.ports;

import java.util.List;

/**
 * Lo que el portafolio comercial de Meta (el de Renaser Lab) tiene conectado: páginas de Facebook, Instagram, números de
 * WhatsApp y cuentas de anuncios (spec 029). Solo lectura. Lo implementa {@code marcas.infraestructura}: un adaptador de la
 * Graph API y un falso para dev y pruebas.
 *
 * <p>Se lee por <b>borde</b> (una lista de la Graph API): si Meta pone límite o falta un permiso en uno, ese borde se
 * detiene y los demás siguen. Nunca devuelve ni registra la clave.
 */
public interface PortafolioMeta {

    enum Tipo { PAGINA_FACEBOOK, INSTAGRAM, NUMERO_WHATSAPP, CUENTA_ANUNCIOS }

    /**
     * Bordes del portafolio ({@code GET /{business-id}/<ruta>}) y el permiso que cada uno necesita.
     * Documentación: https://developers.facebook.com/docs/marketing-api/reference/business/
     */
    enum Borde {
        PAGINAS_PROPIAS("owned_pages", "pages_show_list", Tipo.PAGINA_FACEBOOK, false),
        PAGINAS_COMPARTIDAS("client_pages", "pages_show_list", Tipo.PAGINA_FACEBOOK, true),
        WHATSAPP_PROPIAS("owned_whatsapp_business_accounts", "business_management", Tipo.NUMERO_WHATSAPP, false),
        WHATSAPP_COMPARTIDAS("client_whatsapp_business_accounts", "business_management", Tipo.NUMERO_WHATSAPP, true),
        ANUNCIOS_PROPIOS("owned_ad_accounts", "ads_read", Tipo.CUENTA_ANUNCIOS, false),
        ANUNCIOS_COMPARTIDOS("client_ad_accounts", "ads_read", Tipo.CUENTA_ANUNCIOS, true);

        private final String ruta;
        private final String permiso;
        private final Tipo tipo;
        private final boolean compartido;

        Borde(String ruta, String permiso, Tipo tipo, boolean compartido) {
            this.ruta = ruta;
            this.permiso = permiso;
            this.tipo = tipo;
            this.compartido = compartido;
        }

        public String ruta() { return ruta; }
        public String permiso() { return permiso; }
        public Tipo tipo() { return tipo; }
        public boolean compartido() { return compartido; }
    }

    /**
     * @param idExterno id en Meta (página, usuario de Instagram, número o {@code act_…})
     * @param usuario   el {@code @usuario} de Instagram o el número visible de WhatsApp; puede ser nulo
     * @param idPagina  de una cuenta de Instagram, la página de Facebook a la que está vinculada
     * @param dueno     nombre del portafolio dueño cuando es compartida; nulo si es propia
     */
    record Activo(Tipo tipo, String idExterno, String nombre, String usuario, String idPagina, boolean compartida,
                  String dueno) {
    }

    enum Estado { COMPLETA, PERMISO_FALTANTE, LIMITE, CLAVE_INVALIDA, ERROR }

    /**
     * @param permisoFaltante con {@code PERMISO_FALTANTE}, el permiso que hay que pedir en la revisión de la app
     * @param esperaSegundos  con {@code LIMITE}, lo que Meta dice que hay que esperar ({@code estimated_time_to_regain_access})
     * @param mensaje         texto para la consola, sin la clave
     */
    record Lectura(Borde borde, Estado estado, List<Activo> activos, String permisoFaltante, int esperaSegundos,
                   String mensaje) {

        public Lectura {
            activos = activos == null ? List.of() : List.copyOf(activos);
        }

        public static Lectura completa(Borde borde, List<Activo> activos) {
            return new Lectura(borde, Estado.COMPLETA, activos, null, 0, null);
        }
    }

    /** El id del portafolio que se lee (el de Renaser Lab). */
    String idPortafolio();

    /** {@code false} si no hay clave: la sincronización lo dice sin llamar a nadie. */
    boolean configurado();

    Lectura leer(Borde borde);
}
