package com.hanium.smartglass.api.simulation.dto;

import java.util.Map;

import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public final class StrictEnumDeserializers {

    private StrictEnumDeserializers() {
    }

    public static final class InspectionIntentDeserializer
            extends StrictEnumDeserializer<InspectionIntent> {

        public InspectionIntentDeserializer() {
            super(
                    InspectionIntent.class,
                    Map.of("INSPECT", InspectionIntent.INSPECT));
        }
    }

    public static final class InspectionTargetDeserializer
            extends StrictEnumDeserializer<InspectionTarget> {

        public InspectionTargetDeserializer() {
            super(
                    InspectionTarget.class,
                    Map.of("SPINDLE_AREA", InspectionTarget.SPINDLE_AREA));
        }
    }

    public static final class SceneConditionDeserializer
            extends StrictEnumDeserializer<SceneCondition> {

        public SceneConditionDeserializer() {
            super(
                    SceneCondition.class,
                    Map.of(
                            "NOMINAL", SceneCondition.NOMINAL,
                            "KNOWN_OBSTACLE_PRESENT",
                            SceneCondition.KNOWN_OBSTACLE_PRESENT));
        }
    }

    private abstract static class StrictEnumDeserializer<E extends Enum<E>>
            extends ValueDeserializer<E> {

        private final Class<E> enumType;
        private final Map<String, E> allowedValues;

        private StrictEnumDeserializer(
                Class<E> enumType,
                Map<String, E> allowedValues
        ) {
            this.enumType = enumType;
            this.allowedValues = Map.copyOf(allowedValues);
        }

        @Override
        public E deserialize(JsonParser parser, DeserializationContext context)
                throws JacksonException {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return enumType.cast(context.handleUnexpectedToken(enumType, parser));
            }

            E value = allowedValues.get(parser.getString());
            if (value == null) {
                throw DatabindException.from(parser, "Invalid enum value");
            }
            return value;
        }
    }
}
