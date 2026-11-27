package com.joao.vitrify.showcase;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;

/** Os 3 modelos de vitrine do MVP (HANDOFF §4.4). Código minúsculo no banco e no JSON. */
public enum TemplateCode {
    CLASSICO("classico"),
    MODERNO("moderno"),
    MINIMAL("minimal");

    private final String code;

    TemplateCode(String code) {
        this.code = code;
    }

    @JsonValue
    public String code() {
        return code;
    }

    @JsonCreator
    public static TemplateCode fromCode(String code) {
        return Arrays.stream(values())
                .filter(t -> t.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("modelo desconhecido: " + code));
    }

    @Converter(autoApply = true)
    static class JpaConverter implements AttributeConverter<TemplateCode, String> {
        @Override
        public String convertToDatabaseColumn(TemplateCode value) {
            return value == null ? null : value.code;
        }

        @Override
        public TemplateCode convertToEntityAttribute(String code) {
            return code == null ? null : fromCode(code);
        }
    }
}
