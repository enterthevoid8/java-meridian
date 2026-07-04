package com.meridian.adapters.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.meridian.domain.account.Account;
import com.meridian.domain.account.AccountEvent;
import com.meridian.domain.ports.EventEnvelope;
import org.springframework.stereotype.Component;

/**
 * Single choke-point for JSON (de)serialization of events, envelopes and
 * snapshots. Polymorphism is handled by the {@code @JsonTypeInfo/@JsonSubTypes}
 * annotations on {@link AccountEvent}, which pin each event to a stable wire
 * name — the stored JSON survives Java class renames.
 *
 * <p>Serialization failures here indicate a programming error (an event type
 * missing its Jackson registration), so they surface as unchecked
 * {@link SerializationException} rather than polluting every caller with
 * checked exceptions.</p>
 */
@Component
public class EventSerializer {

    private final ObjectMapper objectMapper;

    public EventSerializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String eventToJson(AccountEvent event) {
        return write(event);
    }

    public AccountEvent eventFromJson(String json) {
        return read(json, AccountEvent.class);
    }

    public String envelopeToJson(EventEnvelope envelope) {
        return write(envelope);
    }

    public EventEnvelope envelopeFromJson(String json) {
        return read(json, EventEnvelope.class);
    }

    public String snapshotToJson(Account account) {
        return write(account);
    }

    public Account snapshotFromJson(String json) {
        return read(json, Account.class);
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new SerializationException("Failed to serialize " + value.getClass().getSimpleName(), e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new SerializationException("Failed to deserialize " + type.getSimpleName(), e);
        }
    }

    public static final class SerializationException extends RuntimeException {
        public SerializationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
