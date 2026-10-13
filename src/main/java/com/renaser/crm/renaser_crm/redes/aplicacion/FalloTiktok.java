package com.renaser.crm.renaser_crm.redes.aplicacion;

/**
 * Por qué no se pudo hablar con TikTok (specs/007, research R5). El {@link #codigo()} es el de la API
 * ({@code ProblemaTiktok.codigo} del contrato) y {@code ManejadorRedes} lo responde como
 * {@code application/problem+json}.
 *
 * <p>El mensaje es para la persona y nunca lleva un secreto, un permiso ni un código de autorización: son
 * textos fijos. Lo técnico de TikTok va aparte, en {@link #codigoTiktok()} ({@code error.code} o
 * {@code error} del canje, p. ej. {@code access_token_invalid}) y {@link #logId()}, que sí se pueden
 * registrar porque no son secretos.
 */
public abstract sealed class FalloTiktok extends RuntimeException
        permits FalloTiktok.SinApp, FalloTiktok.SinConexion, FalloTiktok.Reconectar, FalloTiktok.NoDisponible,
        FalloTiktok.LimiteDeLlamadas {

    private final String codigoTiktok;
    private final String logId;

    private FalloTiktok(String mensaje, String codigoTiktok, String logId) {
        super(mensaje);
        this.codigoTiktok = codigoTiktok;
        this.logId = logId;
    }

    /** El de la API del CRM. */
    public abstract String codigo();

    /** El código de error de TikTok, si lo hubo. */
    public String codigoTiktok() {
        return codigoTiktok;
    }

    /** El {@code log_id} de TikTok, si lo hubo: con él TikTok puede buscar la llamada. */
    public String logId() {
        return logId;
    }

    /** Sin la app de TikTok en el servidor (o modo apagado): «No disponible todavía» (FR-013). */
    public static final class SinApp extends FalloTiktok {

        public SinApp() {
            super("TikTok no está disponible todavía: falta configurar la app de TikTok en el servidor.", null, null);
        }

        @Override
        public String codigo() {
            return "SIN_APP";
        }
    }

    /** Nadie ha conectado una cuenta de TikTok, o se desconectó. */
    public static final class SinConexion extends FalloTiktok {

        public SinConexion() {
            super("No hay ninguna cuenta de TikTok conectada.", null, null);
        }

        @Override
        public String codigo() {
            return "SIN_CONEXION";
        }
    }

    /**
     * TikTok ya no acepta el permiso de la cuenta (rechazó la renovación, caducó, se retiró o falta un
     * permiso): hay que pulsar «Reconectar TikTok». Con {@code access_token_invalid} en una lectura, quien
     * llama renueva antes una vez (research R3).
     */
    public static final class Reconectar extends FalloTiktok {

        public Reconectar(String mensaje, String codigoTiktok, String logId) {
            super(mensaje, codigoTiktok, logId);
        }

        public Reconectar(String mensaje) {
            this(mensaje, null, null);
        }

        @Override
        public String codigo() {
            return "RECONECTAR";
        }
    }

    /** TikTok no respondió, respondió con un 5xx tras el reintento o con un error que no es de permiso. */
    public static final class NoDisponible extends FalloTiktok {

        public NoDisponible(String mensaje, String codigoTiktok, String logId) {
            super(mensaje, codigoTiktok, logId);
        }

        public NoDisponible(String mensaje) {
            this(mensaje, null, null);
        }

        @Override
        public String codigo() {
            return "TIKTOK_NO_DISPONIBLE";
        }
    }

    /** TikTok limitó las llamadas (429, {@code rate_limit_exceeded}) también tras el reintento [F10]. */
    public static final class LimiteDeLlamadas extends FalloTiktok {

        public LimiteDeLlamadas(String logId) {
            super("TikTok limitó las llamadas por un momento. Prueba de nuevo en un minuto.", "rate_limit_exceeded",
                    logId);
        }

        @Override
        public String codigo() {
            return "LIMITE_DE_LLAMADAS";
        }
    }
}
