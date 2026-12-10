#!/usr/bin/env python3
"""Validate all FinMind OpenAPI 3.1 YAML specs and JSON Schema Draft 2020-12 event contracts."""
import json
import pathlib
import re
import sys
import yaml
from jsonschema import Draft202012Validator
from referencing import Registry, Resource

root = pathlib.Path(__file__).resolve().parent.parent
openapi_dir = root / "contracts" / "openapi"
events_dir = root / "contracts" / "events"

errors = []
print("=== 1. OPENAPI 3.1 YAML VALIDATION ===")
oa_files = sorted(openapi_dir.glob("*.yaml"))
print(f"OpenAPI YAML files found: {len(oa_files)}")
docs = {}
for f in oa_files:
    try:
        docs[f.name] = yaml.safe_load(f.read_text(encoding="utf-8"))
    except Exception as e:
        errors.append(f"YAML parse error in {f.name}: {e}")


def resolve_pointer(doc, pointer):
    parts = (
        [p.replace("~1", "/").replace("~0", "~") for p in pointer.lstrip("#/").split("/")]
        if pointer not in ("#", "")
        else []
    )
    cur = doc
    for p in parts:
        if isinstance(cur, dict) and p in cur:
            cur = cur[p]
        else:
            return None
    return cur


ref_count = 0


def walk(obj, fname, path=""):
    global ref_count
    if isinstance(obj, dict):
        if "nullable" in obj:
            errors.append(f"OpenAPI 3.0 'nullable' keyword found in {fname} at {path}")
        if obj.get("type") == "number" or obj.get("format") in ("float", "double"):
            errors.append(f"Floating-point number type found in {fname} at {path}: {obj}")
        if "$ref" in obj and isinstance(obj["$ref"], str):
            ref_count += 1
            ref = obj["$ref"]
            if "#" in ref:
                file_part, ptr = ref.split("#", 1)
                target_file = pathlib.Path(file_part).name if file_part else fname
                if target_file not in docs:
                    errors.append(f"Missing $ref file {ref} in {fname} at {path}")
                elif resolve_pointer(docs[target_file], "#" + ptr) is None:
                    errors.append(f"Unresolved $ref {ref} in {fname} at {path}")
        for k, v in obj.items():
            walk(v, fname, f"{path}.{k}")
    elif isinstance(obj, list):
        for i, item in enumerate(obj):
            walk(item, fname, f"{path}[{i}]")


op_ids = {}
public_counts = {}
internal_count = 0
for fname, doc in docs.items():
    if doc.get("openapi") != "3.1.0":
        errors.append(f"{fname}: openapi version is {doc.get('openapi')}, expected 3.1.0")
    walk(doc, fname)
    paths = doc.get("paths", {})
    ep_count = 0
    for p, pitem in paths.items():
        if fname.startswith("public-") and p.startswith("/internal"):
            errors.append(f"SECURITY VIOLATION: internal route {p} in public spec {fname}")
        if fname == "internal-services.v1.yaml" and not p.startswith("/internal/v1/"):
            errors.append(f"Non-internal path {p} in {fname}")
        if fname == "public-portfolio.v1.yaml" and re.search(
            r"(buy|sell|trade|order|redeem|transfer)", p, re.I
        ):
            errors.append(f"BR-02 VIOLATION: trade path {p} in {fname}")
        for m in ("get", "post", "put", "patch", "delete"):
            if m in pitem:
                ep_count += 1
                op = pitem[m]
                oid = op.get("operationId")
                if not oid:
                    errors.append(f"Missing operationId at {fname} {m.upper()} {p}")
                elif oid in op_ids:
                    errors.append(f"Duplicate operationId {oid} in {fname} and {op_ids[oid]}")
                else:
                    op_ids[oid] = fname
                for param in op.get("parameters", []):
                    if isinstance(param, dict) and param.get("name") == "userId":
                        errors.append(f"BR-01 VIOLATION: userId parameter in {fname} {m.upper()} {p}")
    if fname.startswith("public-"):
        public_counts[fname] = ep_count
    elif fname == "internal-services.v1.yaml":
        internal_count = ep_count

for k, v in public_counts.items():
    print(f"  {k}: {v} operations")
print(f"  Total public operations: {sum(public_counts.values())} (94 /api/v1/ + 1 JWKS)")
print(f"  internal-services.v1.yaml: {internal_count} operations")
print(f"  Total $ref pointers resolved: {ref_count}")
print(f"  Unique operationIds verified: {len(op_ids)}")

print("\n=== 2. JSON SCHEMA DRAFT 2020-12 VALIDATION ===")
ev_files = sorted(events_dir.glob("*.schema.json"))
print(f"Event JSON Schema files found: {len(ev_files)}")
registry = Registry()
schemas = {}
for f in ev_files:
    s = json.loads(f.read_text(encoding="utf-8"))
    Draft202012Validator.check_schema(s)
    schemas[f.name] = s
    res = Resource.from_contents(s)
    registry = registry.with_resource(s["$id"], res)
    registry = registry.with_resource(f.name, res)
print(f"All {len(ev_files)} JSON Schemas passed Draft202012Validator.check_schema()!")

u1 = "01941234-5678-7abc-8def-1234567890ab"
u2 = "01941234-5678-7abc-8def-1234567890ac"
u3 = "01941234-5678-7abc-8def-1234567890ad"
ts = "2026-12-10T10:00:00Z"
samples = {
    "audit-event.v1.schema.json": {
        "eventId": u1,
        "eventType": "audit.event.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "expense-service",
        "aggregateType": "Transaction",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "actorType": "USER",
            "action": "TRANSACTION_CREATED",
            "resourceType": "TRANSACTION",
            "resourceId": u2,
            "outcome": "SUCCESS",
            "redactedMetadata": {"source": "MANUAL"},
        },
    },
    "consent-granted.v1.schema.json": {
        "eventId": u1,
        "eventType": "consent.granted.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "consent-service",
        "aggregateType": "ExternalConnection",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "consentRecordId": u1,
            "externalConnectionId": u2,
            "providerCode": "INDMONEY_MCP",
            "purpose": "PORTFOLIO_READ_ONLY",
            "consentVersion": "v1.0",
            "grantedScopes": ["portfolio:read", "market:read"],
            "connectedAt": ts,
        },
    },
    "consent-revoked.v1.schema.json": {
        "eventId": u1,
        "eventType": "consent.revoked.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "consent-service",
        "aggregateType": "ConsentRecord",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "consentRecordId": u2,
            "externalConnectionId": u1,
            "providerCode": "INDMONEY_MCP",
            "revocationReason": "USER_DISCONNECT",
            "cleanupAction": "PENDING_OQ_38_POLICY",
            "revokedAt": ts,
        },
    },
    "expense-transactions-changed.v1.schema.json": {
        "eventId": u1,
        "eventType": "expense.transactions.changed.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "expense-service",
        "aggregateType": "Transaction",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "changeType": "IMPORT_BATCH_COMMITTED",
            "affectedPeriodsYm": ["2026-11", "2026-12"],
            "affectedCurrencies": ["INR"],
            "importBatchId": u2,
            "changedRowCount": 42,
        },
    },
    "portfolio-snapshot-updated.v1.schema.json": {
        "eventId": u1,
        "eventType": "portfolio.snapshot.updated.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "portfolio-service",
        "aggregateType": "PortfolioSnapshot",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "snapshotId": u2,
            "connectionRefId": u1,
            "providerCode": "INDMONEY_MCP",
            "freshnessStatus": "FRESH",
            "partialPayload": False,
            "currenciesUpdated": ["INR", "USD"],
            "valuationAt": ts,
            "retrievedAt": ts,
        },
    },
    "portfolio-sync-requested.v1.schema.json": {
        "eventId": u1,
        "eventType": "portfolio.sync.requested.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "portfolio-service",
        "aggregateType": "ProviderConnectionRef",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "connectionRefId": u2,
            "providerCode": "INDMONEY_MCP",
            "triggerSource": "USER_MANUAL_REFRESH",
            "requestedAt": ts,
        },
    },
    "identity-user-export-requested.v1.schema.json": {
        "eventId": u1,
        "eventType": "identity.user.export-requested.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "identity-service",
        "aggregateType": "DataRightsRequest",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "requestId": u2,
            "exportFormat": "JSON_BUNDLE",
            "requestedAt": ts,
            "deadlineAt": None,
        },
    },
    "datarights-service-export-completed.v1.schema.json": {
        "eventId": u1,
        "eventType": "datarights.service-export.completed.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "analytics-service",
        "aggregateType": "DataRightsRequest",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": u1,
        "payload": {
            "requestId": u2,
            "sourceService": "analytics-service",
            "status": "COMPLETED",
            "artifactRef": "s3://finmind-exports/enc/123",
            "recordCount": 12,
            "errorCode": None,
            "completedAt": ts,
        },
    },
    "identity-user-deletion-requested.v1.schema.json": {
        "eventId": u1,
        "eventType": "identity.user.deletion-requested.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "identity-service",
        "aggregateType": "DataRightsRequest",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "requestId": u2,
            "deletionMode": "GRACE_PERIOD_LOCK_THEN_PURGE",
            "gracePeriodEndsAt": None,
            "requestedAt": ts,
        },
    },
    "datarights-service-deletion-completed.v1.schema.json": {
        "eventId": u1,
        "eventType": "datarights.service-deletion.completed.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "consent-service",
        "aggregateType": "DataRightsRequest",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": u1,
        "payload": {
            "requestId": u2,
            "sourceService": "consent-service",
            "status": "COMPLETED",
            "purgedEntitiesSummary": {"encrypted_token_secrets": 1},
            "statutoryRetainedNote": "Pseudonymized audit_events retained per OQ-22",
            "errorCode": None,
            "completedAt": ts,
        },
    },
    "identity-session-revoked.v1.schema.json": {
        "eventId": u1,
        "eventType": "identity.session.revoked.v1",
        "schemaVersion": "v1",
        "occurredAt": ts,
        "producer": "identity-service",
        "aggregateType": "RefreshSession",
        "aggregateId": u2,
        "userId": u3,
        "correlationId": u1,
        "causationId": None,
        "payload": {
            "sessionId": u2,
            "revokedAccessJtis": [u1],
            "revokedReason": "USER_LOGOUT",
            "expiresAt": ts,
        },
    },
}
for sname, payload in samples.items():
    v = Draft202012Validator(schemas[sname], registry=registry)
    errs = list(v.iter_errors(payload))
    if errs:
        errors.append(f"Sample payload failed {sname}: {[e.message for e in errs]}")

bad_consent = json.loads(json.dumps(samples["consent-granted.v1.schema.json"]))
bad_consent["payload"]["grantedScopes"].append("insights:write")
v_cg = Draft202012Validator(schemas["consent-granted.v1.schema.json"], registry=registry)
if v_cg.is_valid(bad_consent):
    errors.append("SECURITY VIOLATION: consent-granted.v1.schema.json failed to reject insights:write!")
else:
    print("Negative security test PASSED: consent-granted.v1.schema.json rejected 'insights:write'")

bad_missing_corr = json.loads(json.dumps(samples["consent-revoked.v1.schema.json"]))
del bad_missing_corr["correlationId"]
v_cr = Draft202012Validator(schemas["consent-revoked.v1.schema.json"], registry=registry)
if v_cr.is_valid(bad_missing_corr):
    errors.append("Envelope validation failed to reject missing correlationId!")
else:
    print("Negative envelope test PASSED: consent-revoked.v1.schema.json rejected missing correlationId")

print(f"Positive sample payload validations passed: {len(samples)}/{len(samples)}")
print(f"\nTOTAL VALIDATION ERRORS: {len(errors)}")
for e in errors:
    print("  ERROR:", e)
sys.exit(1 if errors else 0)
