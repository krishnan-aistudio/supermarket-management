package com.supermarket.platform.common.config;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.type.TypeFactory;

/**
 * Marks every field of a response as always present unless it is {@code @Nullable}, so that clients generated from the API
 * document do not have to check each one. Requests keep the rules of their validation annotations.
 */
@Component
class RequiredFields implements ModelConverter {

    private static final TypeFactory TYPES = TypeFactory.createDefaultInstance();

    @Override
    public Schema<?> resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        if (!chain.hasNext()) {
            return null;
        }
        Schema<?> schema = chain.next().resolve(type, context, chain);
        Class<?> raw = TYPES.constructType(type.getType()).getRawClass();
        if (schema != null && raw.isRecord() && !raw.getSimpleName().endsWith("Request")) {
            Schema<?> target = schema.get$ref() == null ? schema
                    : context.getDefinedModels().get(schema.get$ref().substring(schema.get$ref().lastIndexOf('/') + 1));
            if (target != null && target.getProperties() != null) {
                List<String> always = Arrays.stream(raw.getRecordComponents())
                        .filter(part -> !isNullable(part)).map(RecordComponent::getName)
                        .filter(target.getProperties()::containsKey).toList();
                target.setRequired(always);
            }
        }
        return schema;
    }

    private static boolean isNullable(RecordComponent part) {
        return part.getAnnotatedType().isAnnotationPresent(Nullable.class);
    }
}
