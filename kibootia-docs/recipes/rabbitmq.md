# Publish events to RabbitMQ

- **Type:** recipe
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-04

> **Implementation:** planned. Documented, not verified: no broker is used or tested.

## Problem

Domain events are delivered inside the application, recorded in MySQL until handled ([ADR 0031](../decisions/0031-transactional-outbox-and-locked-jobs.md)). Another system that must react to them cannot.

## When to use it, and when not to

Use it when a separate application consumes events. Inside Kibootia the recorded events are enough; a broker is one more thing that can be down.

## Prerequisites and compatibility

A RabbitMQ server on the internal network and Spring Modulith's AMQP event externalization, at the version of the other Spring Modulith artifacts.

## Steps

1. Add `org.springframework.modulith:spring-modulith-events-amqp` and `spring-boot-starter-amqp`, versions from the existing bill of materials.
2. Mark the events to publish with `@Externalized("exchange::routing-key")`. Externalize only events whose content another system may see.
3. Declare the exchange, and set `spring.rabbitmq.*` from the environment and secret files.
4. Keep the golden files of those events: once another system reads them, their form is a public contract ([ADR 0059](../decisions/0059-data-integrity-in-the-database.md)).

## Configuration and secrets

`SPRING_RABBITMQ_HOST`, `SPRING_RABBITMQ_USERNAME`, and the password as a secret file named `SPRING_RABBITMQ_PASSWORD`.

## Security

An event carries identifiers of people and records. Give each consumer its own account with rights to its queue only, and require TLS beyond one server. A consumer's receipt of an identifier gives it no right to read the record.

## Testing and verification

With a Testcontainers RabbitMQ: publish, and receive; stop the broker, publish, start it, and check that the retry job delivers.

## Observability

Failed publications appear with the other failed events in the administration area and the `kibootia_events_failed` gauge.

## Removing or replacing it

Remove the annotation and the dependencies; wait for pending publications to finish first.

## Related documents

[ADR 0031](../decisions/0031-transactional-outbox-and-locked-jobs.md), [ADR 0059](../decisions/0059-data-integrity-in-the-database.md).
