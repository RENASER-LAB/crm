package com.renaser.crm.renaser_crm.campanas.flyer.dominio;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Una lista de ids como JSON en una columna de texto ({@code ["…", "…"]}): H2 no tiene {@code jsonb}
 * y los ids no llevan nada que escapar, así que no hace falta Jackson. {@code null} sigue siendo
 * {@code null}: en {@code flyer.dias_anunciados} quiere decir «todos los días de la campaña».
 */
@Converter
public class IdsJson implements AttributeConverter<List<UUID>, String> {

    private static final Pattern ID = Pattern.compile(
            "\"([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\"");

    @Override
    public String convertToDatabaseColumn(List<UUID> ids) {
        if (ids == null) {
            return null;
        }
        List<String> partes = ids.stream().map(id -> "\"" + id + "\"").toList();
        return "[" + String.join(",", partes) + "]";
    }

    @Override
    public List<UUID> convertToEntityAttribute(String json) {
        if (json == null) {
            return null;
        }
        List<UUID> ids = new ArrayList<>();
        Matcher m = ID.matcher(json);
        while (m.find()) {
            ids.add(UUID.fromString(m.group(1)));
        }
        return List.copyOf(ids);
    }
}
