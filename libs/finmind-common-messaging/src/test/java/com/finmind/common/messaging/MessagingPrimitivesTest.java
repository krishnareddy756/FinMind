package com.finmind.common.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import tools.jackson.databind.json.JsonMapper;

class MessagingPrimitivesTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void eventEnvelopeSerializesAndValidatesAgainstDraft202012Schema() {
        UUID aggId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID corrId = UUID.randomUUID();
        EventEnvelope<Map<String, Object>> env = EventEnvelope.createV1(
                "audit.event.v1",
                "expense-service",
                "Transaction",
                aggId,
                userId,
                corrId,
                null,
                null,
                Map.of(
                        "actorType", "USER",
                        "action", "TRANSACTION_CREATED",
                        "resourceType", "TRANSACTION",
                        "resourceId", aggId.toString(),
                        "outcome", "SUCCESS",
                        "redactedMetadata", Map.of("source", "MANUAL")));

        String json = jsonMapper.writeValueAsString(env);
        FinMindMessagingSupport.assertNoForbiddenSecretFields(json);

        Path schemaDir = Path.of("").toAbsolutePath().resolve("../../contracts/events").normalize();
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012, builder ->
                builder.schemaMappers(mappers ->
                        mappers.mapPrefix("https://schemas.finmind.app/events/", schemaDir.toUri().toString())));
        JsonSchema schema = factory.getSchema(SchemaLocation.of("https://schemas.finmind.app/events/audit-event.v1.schema.json"));
        Set<ValidationMessage> errors = schema.validate(json, InputFormat.JSON);
        assertThat(errors).isEmpty();
    }

    @Test
    void consentGrantedSchemaRejectsInsightsWriteScope() {
        UUID id = UUID.randomUUID();
        EventEnvelope<Map<String, Object>> badEnv = EventEnvelope.createV1(
                "consent.granted.v1",
                "consent-service",
                "ExternalConnection",
                id,
                id,
                id,
                null,
                null,
                Map.of(
                        "consentRecordId", id.toString(),
                        "externalConnectionId", id.toString(),
                        "providerCode", "INDMONEY_MCP",
                        "purpose", "PORTFOLIO_READ_ONLY",
                        "consentVersion", "v1.0",
                        "grantedScopes", List.of("portfolio:read", "insights:write"),
                        "connectedAt", "2026-12-10T10:00:00Z"));
        String json = jsonMapper.writeValueAsString(badEnv);

        Path schemaDir = Path.of("").toAbsolutePath().resolve("../../contracts/events").normalize();
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012, builder ->
                builder.schemaMappers(mappers ->
                        mappers.mapPrefix("https://schemas.finmind.app/events/", schemaDir.toUri().toString())));
        JsonSchema schema = factory.getSchema(SchemaLocation.of("https://schemas.finmind.app/events/consent-granted.v1.schema.json"));
        assertThat(schema.validate(json, InputFormat.JSON)).isNotEmpty();
    }

    @Test
    void headerPropagationAndSecretGuardWork() {
        UUID corrId = UUID.randomUUID();
        UUID causeId = UUID.randomUUID();
        EventEnvelope<Map<String, String>> env = EventEnvelope.createV1(
                "audit.event.v1", "identity-service", "User", UUID.randomUUID(), UUID.randomUUID(),
                corrId, causeId, null, Map.of("k", "v"));

        MessageProperties props = new MessageProperties();
        FinMindMessagingSupport.populateHeaders(props, env);
        assertThat((String) props.getHeader(MessagingConstants.HEADER_CORRELATION_ID)).isEqualTo(corrId.toString());
        assertThat((String) props.getHeader(MessagingConstants.HEADER_CAUSATION_ID)).isEqualTo(causeId.toString());

        FinMindMessagingSupport.restoreMdc(new Message(new byte[0], props));
        assertThat(MDC.get("correlationId")).isEqualTo(corrId.toString());
        assertThat(MDC.get("causationId")).isEqualTo(causeId.toString());
        FinMindMessagingSupport.clearMdc();
        assertThat(MDC.get("correlationId")).isNull();

        assertThatThrownBy(() -> FinMindMessagingSupport.assertNoForbiddenSecretFields("{\"accessToken\":\"abc\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A-SEC-10");
    }
}
