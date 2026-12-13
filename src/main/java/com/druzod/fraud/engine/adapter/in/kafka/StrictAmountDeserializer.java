package com.druzod.fraud.engine.adapter.in.kafka;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;

/**
 * QA-D9(b): the wire contract says {@code amount} is a decimal <em>string</em>.
 * Jackson's default String deserializer silently coerces JSON numbers to strings;
 * this deserializer accepts only {@code VALUE_STRING} (and {@code VALUE_NULL},
 * which {@link PayloadMapper} then rejects as missing) and raises a databind
 * failure for every other token — surfaced by the listener as a malformed
 * payload routed to the DLT.
 */
public class StrictAmountDeserializer extends StdDeserializer<String> {

    public StrictAmountDeserializer() {
        super(String.class);
    }

    @Override
    public String deserialize(JsonParser parser, DeserializationContext ctxt) throws JacksonException {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_STRING) {
            return parser.getString();
        }
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        return (String) ctxt.handleUnexpectedToken(String.class, parser);
    }
}
