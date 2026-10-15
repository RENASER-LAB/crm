package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/**
 * Candados de la conversación del bot por campaña (spec 012): una versión publicada no se modifica ni se borra, y el
 * rastro de auditoría es de solo inserción. Son triggers de PostgreSQL; los tests corren las migraciones sobre H2, que
 * no entiende PL/pgSQL, por eso esto es una migración Java que solo actúa en Postgres (y sí corre en el ensayo con
 * la base 15435). Aditiva: no toca datos.
 */
public class V38_1__RecorridosInmutables extends BaseJavaMigration {
    @Override
    public void migrate(Context contexto) throws Exception {
        String producto = contexto.getConnection().getMetaData().getDatabaseProductName();
        if (!"PostgreSQL".equalsIgnoreCase(producto)) return;
        try (var s = contexto.getConnection().createStatement()) {
            s.execute("""
                    CREATE FUNCTION recorrido_version_inmutable() RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        IF TG_OP = 'DELETE' THEN
                            RAISE EXCEPTION 'recorrido_version_inmutable: una versión publicada no se borra';
                        END IF;
                        IF NEW.id IS DISTINCT FROM OLD.id OR NEW.flujo_id IS DISTINCT FROM OLD.flujo_id
                           OR NEW.numero IS DISTINCT FROM OLD.numero OR NEW.definicion IS DISTINCT FROM OLD.definicion
                           OR NEW.huella IS DISTINCT FROM OLD.huella OR NEW.aprobada_por IS DISTINCT FROM OLD.aprobada_por
                           OR NEW.aprobada_en IS DISTINCT FROM OLD.aprobada_en OR NEW.motivo IS DISTINCT FROM OLD.motivo THEN
                            RAISE EXCEPTION 'recorrido_version_inmutable: una versión publicada no se modifica';
                        END IF;
                        RETURN NEW;
                    END $$""");
            s.execute("""
                    CREATE TRIGGER tg_recorrido_version_inmutable BEFORE UPDATE OR DELETE ON recorrido_version
                    FOR EACH ROW EXECUTE FUNCTION recorrido_version_inmutable()""");
            s.execute("""
                    CREATE FUNCTION recorrido_auditoria_solo_insercion() RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'recorrido_auditoria_solo_insercion: la auditoría solo admite inserciones';
                    END $$""");
            s.execute("""
                    CREATE TRIGGER tg_recorrido_auditoria_solo_insercion BEFORE UPDATE OR DELETE ON recorrido_auditoria
                    FOR EACH ROW EXECUTE FUNCTION recorrido_auditoria_solo_insercion()""");
        }
    }
}
