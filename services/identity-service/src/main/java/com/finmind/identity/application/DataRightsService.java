package com.finmind.identity.application;

import com.finmind.common.messaging.EventEnvelope;
import com.finmind.common.security.CurrentUserContext;
import com.finmind.common.web.FinMindApiException;
import com.finmind.identity.domain.AuthIdentityEntity;
import com.finmind.identity.domain.AuthProviderType;
import com.finmind.identity.domain.DataRightsRequestEntity;
import com.finmind.identity.domain.DataRightsServiceTaskEntity;
import com.finmind.identity.domain.IdentityOutboxEventEntity;
import com.finmind.identity.repository.AuthIdentityRepository;
import com.finmind.identity.repository.DataRightsRequestRepository;
import com.finmind.identity.repository.DataRightsServiceTaskRepository;
import com.finmind.identity.repository.IdentityOutboxEventRepository;
import com.finmind.identity.security.PasswordPolicyService;
import com.github.f4b6a3.uuid.UuidCreator;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gated IAM-06 User Data Rights foundation (M3 Gate 4).
 * Registers and tracks user export/deletion requests with strict user isolation, idempotency,
 * RabbitMQ event initiation, and centralized audit trail emission while keeping actual multi-DB export
 * packaging and irreversible account deletion strictly GATED until OQ-20, OQ-21, and OQ-22 are approved.
 */
@Service
public class DataRightsService {

    public static final String REQUEST_TYPE_EXPORT = "EXPORT";
    public static final String REQUEST_TYPE_DELETION = "DELETION";
    public static final String DELETION_CONFIRMATION_PHRASE = "DELETE MY ACCOUNT";
    private static final Set<String> ALLOWED_EXPORT_FORMATS = Set.of("JSON_BUNDLE", "CSV_ZIP");
    private static final List<String> DOWNSTREAM_DATA_SERVICES = List.of(
            "consent-service",
            "expense-service",
            "analytics-service",
            "portfolio-service",
            "news-service",
            "ai-cfo-service");

    private static final Logger log = LoggerFactory.getLogger(DataRightsService.class);

    private final DataRightsRequestRepository requestRepository;
    private final DataRightsServiceTaskRepository taskRepository;
    private final IdentityOutboxEventRepository outboxRepository;
    private final AuthIdentityRepository authIdentityRepository;
    private final PasswordPolicyService passwordPolicyService;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public DataRightsService(
            DataRightsRequestRepository requestRepository,
            DataRightsServiceTaskRepository taskRepository,
            IdentityOutboxEventRepository outboxRepository,
            AuthIdentityRepository authIdentityRepository,
            PasswordPolicyService passwordPolicyService,
            JsonMapper jsonMapper,
            Clock clock) {
        this.requestRepository = requestRepository;
        this.taskRepository = taskRepository;
        this.outboxRepository = outboxRepository;
        this.authIdentityRepository = authIdentityRepository;
        this.passwordPolicyService = passwordPolicyService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional
    public DataRightsRequestResponse createExportRequest(
            CurrentUserContext user, String requestedFormat, UUID idempotencyKey, UUID correlationId) {
        String format = (requestedFormat == null || requestedFormat.isBlank())
                ? "JSON_BUNDLE"
                : requestedFormat.trim().toUpperCase();
        if (!ALLOWED_EXPORT_FORMATS.contains(format)) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "exportFormat must be JSON_BUNDLE or CSV_ZIP.",
                    false);
        }

        Optional<DataRightsRequestEntity> existing = requestRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            DataRightsRequestEntity e = existing.get();
            if (!e.getUserId().equals(user.userId())
                    || !REQUEST_TYPE_EXPORT.equals(e.getRequestType())
                    || !format.equals(e.getExportFormat())) {
                throw new FinMindApiException(
                        HttpStatus.CONFLICT,
                        "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency-Key was already used for a different data-rights request.",
                        false);
            }
            return toResponse(e, taskRepository.findByRequestIdOrderByTargetServiceAsc(e.getId()));
        }

        Instant now = clock.instant();
        UUID requestId = UuidCreator.getTimeOrderedEpoch();
        DataRightsRequestEntity entity = new DataRightsRequestEntity(
                requestId, user.userId(), REQUEST_TYPE_EXPORT, idempotencyKey, format, now);
        requestRepository.save(entity);

        List<DataRightsServiceTaskEntity> tasks = DOWNSTREAM_DATA_SERVICES.stream()
                .map(svc -> taskRepository.save(
                        new DataRightsServiceTaskEntity(UuidCreator.getTimeOrderedEpoch(), requestId, svc, now)))
                .toList();

        Map<String, Object> exportPayload = new LinkedHashMap<>();
        exportPayload.put("requestId", requestId);
        exportPayload.put("exportFormat", format);
        exportPayload.put("requestedAt", now);
        exportPayload.put("deadlineAt", null);
        enqueueOutbox(
                "identity.user.export-requested.v1",
                "DataRightsRequest",
                requestId,
                user.userId(),
                correlationId,
                exportPayload,
                now);

        enqueueAuditOutbox(
                user.userId(),
                "DATA_RIGHTS_WORKFLOW_INITIATED",
                requestId.toString(),
                correlationId,
                Map.of("requestType", REQUEST_TYPE_EXPORT, "exportFormat", format, "executionGated", true),
                now);

        log.info("Registered gated IAM-06 export request (requestId={}, format={})", requestId, format);
        return toResponse(entity, tasks);
    }

    @Transactional(readOnly = true)
    public DataRightsRequestListResponse listExportRequests(CurrentUserContext user) {
        List<DataRightsRequestResponse> items = requestRepository
                .findByUserIdAndRequestTypeOrderByRequestedAtDesc(user.userId(), REQUEST_TYPE_EXPORT)
                .stream()
                .map(r -> toResponse(r, taskRepository.findByRequestIdOrderByTargetServiceAsc(r.getId())))
                .toList();
        return new DataRightsRequestListResponse(items);
    }

    @Transactional(readOnly = true)
    public DataRightsRequestResponse getExportRequest(CurrentUserContext user, UUID requestId) {
        DataRightsRequestEntity entity = requestRepository
                .findByIdAndUserIdAndRequestType(requestId, user.userId(), REQUEST_TYPE_EXPORT)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Export request not found.", false));
        return toResponse(entity, taskRepository.findByRequestIdOrderByTargetServiceAsc(entity.getId()));
    }

    @Transactional
    public DataRightsRequestResponse createDeletionRequest(
            CurrentUserContext user,
            String confirmationText,
            String currentPassword,
            UUID idempotencyKey,
            UUID correlationId) {
        if (confirmationText == null || !DELETION_CONFIRMATION_PHRASE.equals(confirmationText.trim())) {
            throw new FinMindApiException(
                    HttpStatus.BAD_REQUEST,
                    "VALIDATION_ERROR",
                    "confirmationText must equal '" + DELETION_CONFIRMATION_PHRASE + "'.",
                    false);
        }

        Optional<DataRightsRequestEntity> existing = requestRepository.findByIdempotencyKey(idempotencyKey);
        if (existing.isPresent()) {
            DataRightsRequestEntity e = existing.get();
            if (!e.getUserId().equals(user.userId()) || !REQUEST_TYPE_DELETION.equals(e.getRequestType())) {
                throw new FinMindApiException(
                        HttpStatus.CONFLICT,
                        "IDEMPOTENCY_KEY_CONFLICT",
                        "Idempotency-Key was already used for a different data-rights request.",
                        false);
            }
            return toResponse(e, taskRepository.findByRequestIdOrderByTargetServiceAsc(e.getId()));
        }

        // Verify password re-authentication for LOCAL_PASSWORD accounts without performing irreversible deletion (Gate 4)
        Optional<AuthIdentityEntity> localIdentity =
                authIdentityRepository.findByUserIdAndProvider(user.userId(), AuthProviderType.LOCAL_PASSWORD);
        if (localIdentity.isPresent()) {
            if (currentPassword == null
                    || currentPassword.isBlank()
                    || !passwordPolicyService.matches(currentPassword, localIdentity.get().getPasswordHash())) {
                throw new FinMindApiException(
                        HttpStatus.UNAUTHORIZED,
                        "INVALID_CREDENTIALS",
                        "Current password verification failed.",
                        false);
            }
        }

        Instant now = clock.instant();
        UUID requestId = UuidCreator.getTimeOrderedEpoch();
        DataRightsRequestEntity entity = new DataRightsRequestEntity(
                requestId, user.userId(), REQUEST_TYPE_DELETION, idempotencyKey, null, now);
        requestRepository.save(entity);

        List<DataRightsServiceTaskEntity> tasks = DOWNSTREAM_DATA_SERVICES.stream()
                .map(svc -> taskRepository.save(
                        new DataRightsServiceTaskEntity(UuidCreator.getTimeOrderedEpoch(), requestId, svc, now)))
                .toList();

        Map<String, Object> deletionPayload = new LinkedHashMap<>();
        deletionPayload.put("requestId", requestId);
        deletionPayload.put("deletionMode", "GRACE_PERIOD_LOCK_THEN_PURGE");
        deletionPayload.put("gracePeriodEndsAt", null);
        deletionPayload.put("requestedAt", now);
        enqueueOutbox(
                "identity.user.deletion-requested.v1",
                "DataRightsRequest",
                requestId,
                user.userId(),
                correlationId,
                deletionPayload,
                now);

        enqueueAuditOutbox(
                user.userId(),
                "DATA_RIGHTS_WORKFLOW_INITIATED",
                requestId.toString(),
                correlationId,
                Map.of("requestType", REQUEST_TYPE_DELETION, "executionGated", true),
                now);

        log.info("Registered gated IAM-06 deletion request (requestId={}, executionGated=true)", requestId);
        return toResponse(entity, tasks);
    }

    @Transactional(readOnly = true)
    public DataRightsRequestListResponse listDeletionRequests(CurrentUserContext user) {
        List<DataRightsRequestResponse> items = requestRepository
                .findByUserIdAndRequestTypeOrderByRequestedAtDesc(user.userId(), REQUEST_TYPE_DELETION)
                .stream()
                .map(r -> toResponse(r, taskRepository.findByRequestIdOrderByTargetServiceAsc(r.getId())))
                .toList();
        return new DataRightsRequestListResponse(items);
    }

    @Transactional(readOnly = true)
    public DataRightsRequestResponse getDeletionRequest(CurrentUserContext user, UUID requestId) {
        DataRightsRequestEntity entity = requestRepository
                .findByIdAndUserIdAndRequestType(requestId, user.userId(), REQUEST_TYPE_DELETION)
                .orElseThrow(() -> new FinMindApiException(
                        HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Deletion request not found.", false));
        return toResponse(entity, taskRepository.findByRequestIdOrderByTargetServiceAsc(entity.getId()));
    }

    private void enqueueOutbox(
            String eventType,
            String aggregateType,
            UUID aggregateId,
            UUID userId,
            UUID correlationId,
            Map<String, Object> payload,
            Instant now) {
        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                UuidCreator.getTimeOrderedEpoch(),
                eventType,
                EventEnvelope.SCHEMA_VERSION_V1,
                now,
                "identity-service",
                aggregateType,
                aggregateId,
                userId,
                correlationId,
                null,
                null,
                payload);
        outboxRepository.save(new IdentityOutboxEventEntity(
                envelope.eventId(),
                aggregateType,
                aggregateId,
                eventType,
                eventType,
                EventEnvelope.SCHEMA_VERSION_V1,
                correlationId,
                userId,
                jsonMapper.writeValueAsString(envelope),
                now));
    }

    private void enqueueAuditOutbox(
            UUID userId, String action, String resourceId, UUID correlationId, Map<String, Object> metadata, Instant now) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("actorType", "USER");
        payload.put("action", action);
        payload.put("resourceType", "DATA_RIGHTS_REQUEST");
        payload.put("resourceId", resourceId);
        payload.put("outcome", "SUCCESS");
        payload.put("redactedMetadata", metadata);
        enqueueOutbox("audit.event.v1", "DATA_RIGHTS_REQUEST", UUID.fromString(resourceId), userId, correlationId, payload, now);
    }

    private static DataRightsRequestResponse toResponse(
            DataRightsRequestEntity entity, List<DataRightsServiceTaskEntity> tasks) {
        List<String> policyRefs = REQUEST_TYPE_EXPORT.equals(entity.getRequestType())
                ? List.of("OQ-20", "OQ-22")
                : List.of("OQ-21", "OQ-22");
        List<ServiceTaskDto> taskDtos = tasks.stream()
                .map(t -> new ServiceTaskDto(t.getTargetService(), t.getStatus(), t.getErrorCode(), t.getUpdatedAt()))
                .toList();
        return new DataRightsRequestResponse(
                entity.getId(),
                entity.getRequestType(),
                entity.getStatus(),
                entity.getExportFormat(),
                true,
                policyRefs,
                "Request registered and tracked; automated multi-service execution remains gated pending legal/retention policy approval ("
                        + String.join(", ", policyRefs)
                        + ").",
                taskDtos,
                entity.getRequestedAt(),
                entity.getCompletedAt(),
                null,
                entity.getExpiresAt());
    }

    public record ServiceTaskDto(String targetService, String status, String errorCode, Instant updatedAt) {}

    public record DataRightsRequestResponse(
            UUID requestId,
            String requestType,
            String status,
            String exportFormat,
            boolean executionGated,
            List<String> policyRefs,
            String gateDisclosure,
            List<ServiceTaskDto> serviceTasks,
            Instant requestedAt,
            Instant completedAt,
            String downloadUrl,
            Instant expiresAt) {}

    public record DataRightsRequestListResponse(List<DataRightsRequestResponse> items) {}
}
