package com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion;

import java.util.Map;

/** Los errores de dominio de las automatizaciones, con palabras llanas y sin credenciales. */
public final class ErroresRedes {

    private ErroresRedes() {
    }

    /** 422: un mensaje por campo; no se guardó nada. */
    public static class Invalido extends RuntimeException {
        private final Map<String, String> campos;

        public Invalido(Map<String, String> campos) {
            super("Revisa lo marcado: no se guardó nada.");
            this.campos = Map.copyOf(campos);
        }

        public Invalido(String campo, String mensaje) {
            this(Map.of(campo, mensaje));
        }

        public Map<String, String> campos() {
            return campos;
        }
    }

    /** 409 con su código ({@code clave_reutilizada}, {@code cuenta_ya_conectada}, {@code telefono_ya_vinculado}…). */
    public static class Conflicto extends RuntimeException {
        private final String codigo;

        public Conflicto(String codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }

        public String codigo() {
            return codigo;
        }
    }

    /** 401/403 del portero: credencial de servicio ausente o equivocada. */
    public static class NoAutorizado extends RuntimeException {
        private final int estado;

        public NoAutorizado(int estado) {
            super(estado == 401 ? "Falta la credencial de servicio." : "Esa credencial no alcanza.");
            this.estado = estado;
        }

        public int estado() {
            return estado;
        }
    }

    /** 503: el portero o Meta no respondieron. */
    public static class NoDisponible extends RuntimeException {
        public NoDisponible(String mensaje) {
            super(mensaje);
        }
    }
}
