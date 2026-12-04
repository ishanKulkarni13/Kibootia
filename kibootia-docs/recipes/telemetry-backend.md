# Send telemetry to a production backend

- **Type:** recipe
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** planned. Documented, not verified against any production backend. Export over OTLP to the local development container is verified.

## Problem

The reference deployment collects no traces or metrics. The all-in-one container used locally keeps its data in one place without access control and is not for production ([ADR 0030](../decisions/0030-otlp-telemetry-and-local-lgtm.md)).

## When to use it, and when not to

Any installation people depend on should have it. Without it you have container logs and health checks only.

## Prerequisites and compatibility

A backend that accepts OTLP over HTTP: a hosted service, or Grafana, Tempo, Loki and a metrics store you operate, usually behind an OpenTelemetry Collector.

## Steps

1. Run an OpenTelemetry Collector on the internal network, holding the backend's credentials.
2. In `deploy/compose.production.yaml`, for `backend` set `KIBOOTIA_OBSERVABILITY_ENABLED=true`, `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT=http://collector:4318/v1/traces` and `MANAGEMENT_OTLP_METRICS_EXPORT_URL=http://collector:4318/v1/metrics`; for `frontend` set `KIBOOTIA_OBSERVABILITY_ENABLED=true` and `OTEL_EXPORTER_OTLP_ENDPOINT=http://collector:4318`.
3. Collect the container logs with the collector's file or Docker receiver: logs are not exported by the application.
4. Import `infra/grafana/kibootia.json` into Grafana and add alerts for failed events, refused requests, storage and Keycloak errors, and readiness.

## Configuration and secrets

The backend's credentials belong in the collector's configuration, not in the applications.

## Security

Telemetry names users by ID and carries no tokens or secrets ([observability baseline](../operations/monitoring/observability-baseline.md)). Restrict who may read it all the same. Publish no collector port.

## Testing and verification

Sign in, then find the trace and the metrics in the backend.

## Observability

This is it. Watch the collector's own error log.

## Removing or replacing it

Set the switch back to `false`.

## Related documents

[Observability baseline](../operations/monitoring/observability-baseline.md), [disable observability](disable-observability.md).
