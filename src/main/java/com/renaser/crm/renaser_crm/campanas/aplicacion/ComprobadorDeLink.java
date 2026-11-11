package com.renaser.crm.renaser_crm.campanas.aplicacion;

/**
 * Abre el link de una landing desde el servidor (specs/033, paso 6): la comprobación «Se abrió en …» de una landing
 * del generador, que no manda la visita «entró» al CRM. Real: {@code ComprobadorDeLinkHttp}; en {@code dev} y en las
 * pruebas, uno falso que dice que abrió.
 */
public interface ComprobadorDeLink {

    enum Resultado { ABRIO, NO_ES_LA_PAGINA, NO_RESPONDE }

    /**
     * @param url    el link completo, {@code https://<dominio>/<ruta>}
     * @param codigo el código de la variante: la página que responde tiene que llevarlo
     */
    Resultado abrir(String url, String codigo);
}
