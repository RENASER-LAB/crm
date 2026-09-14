package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Lee la configuración del evento desde {@code vault/eventos/<slug>.md}
 * (frontmatter de {@code contracts/vault-schema.md}).
 *
 * <p>Implementa <b>P2</b> ({@code attendee/VaultEventConfigSource}). Consumen <b>P1</b>
 * {@code scheduling/} (para calcular los envíos) y <b>P2</b> ({@code intake/}, {@code policy/}).
 *
 * <p>La nota es la fuente de verdad de los offsets: editarla se refleja sin reiniciar
 * (caché invalidada por {@code lastModified}).
 */
public interface EventConfigSource {

    /**
     * @throws IllegalArgumentException si no existe la nota del slug o el frontmatter es inválido.
     */
    EventConfig load(String slug);
}
