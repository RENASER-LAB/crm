package com.renaser.crm.renaser_crm.integracion;

import org.springframework.test.context.DynamicPropertyRegistry;

/** Opt-in estricto para regresiones locales sin acceder al PostgreSQL del CRM existente. */
public final class BaseAislada {
    private BaseAislada() { }
    public static String url() {
        String url = System.getenv("TEST_CRM_JDBC_URL");
        if (url != null && !url.equals("jdbc:postgresql://127.0.0.1:15435/renaser_conversation_crm?currentSchema=crm")) {
            throw new IllegalArgumentException("El ensayo solo admite la base ficticia aislada del puerto 15435");
        }
        return url;
    }
    public static void configurar(DynamicPropertyRegistry r) {
        if (url() != null) {
            r.add("spring.datasource.url", BaseAislada::url);
            r.add("spring.datasource.username", () -> "conversation_crm");
            r.add("spring.datasource.password", () -> "solo-desarrollo");
            r.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        }
    }
}
