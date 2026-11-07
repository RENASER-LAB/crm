package com.renaser.crm.renaser_crm;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.flywaydb.core.Flyway;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Las migraciones de las pruebas corren en sesiones de H2 que viven lo mismo que la JVM.
 *
 * <p>Por qué: en H2 2.x un {@code CHECK (col IN ('A', 'B'))} guarda su lista de valores en un conjunto
 * ordenado cuyo comparador es la <b>sesión</b> que creó la restricción. Si esa sesión se cierra, toda
 * inserción posterior en la tabla falla con «Check constraint invalid» (23514), causado por «The
 * database has been closed» (90098), aunque la base en memoria siga abierta ({@code DB_CLOSE_DELAY=-1}).
 *
 * <p>Sin esto, Flyway migra con el pool Hikari del primer contexto de Spring de la suite. Hay más
 * contextos distintos (39 en la suite de integración) que el máximo de la caché de contextos de las
 * pruebas (32): cuando la caché expulsa ese primer contexto, cierra su pool, y desde ahí cualquier alta
 * de campaña (y de cualquier tabla con un {@code IN} constante) falla. Que ocurra o no depende del orden en que failsafe encuentra las
 * clases, por eso fallaba en unas máquinas y en otras no.
 *
 * <p>Aquí Flyway usa un pool propio, fuera de los contextos, que nunca se cierra ni recicla sus
 * conexiones. Solo aplica a H2 en memoria: con PostgreSQL no hace nada.
 */
@AutoConfiguration
@ConditionalOnClass(Flyway.class)
public class MigracionH2DeLaJvmAutoConfiguration {

    private static final Map<String, HikariDataSource> POOLS = new ConcurrentHashMap<>();

    @Bean
    FlywayConfigurationCustomizer migracionEnSesionesDeLaJvm(Environment entorno) {
        return configuracion -> {
            String url = entorno.getProperty("spring.datasource.url");
            if (url == null || !url.startsWith("jdbc:h2:mem:")) {
                return;
            }
            String usuario = entorno.getProperty("spring.datasource.username", "sa");
            String clave = entorno.getProperty("spring.datasource.password", "");
            configuracion.dataSource(POOLS.computeIfAbsent(url + '\n' + usuario, k -> pool(url, usuario, clave)));
        };
    }

    private static HikariDataSource pool(String url, String usuario, String clave) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("flyway-h2-jvm");
        c.setJdbcUrl(url);
        c.setUsername(usuario);
        c.setPassword(clave);
        c.setMaximumPoolSize(4);
        c.setMinimumIdle(0);
        // 0 = nunca: ni por antigüedad ni por inactividad se cierra una sesión que creó restricciones.
        c.setMaxLifetime(0);
        c.setIdleTimeout(0);
        return new HikariDataSource(c);
    }
}
