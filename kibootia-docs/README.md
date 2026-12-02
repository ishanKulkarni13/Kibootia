# Kibootia Documentation

- **Type:** reference
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (index).

Kibootia is a reusable Spring Boot and Next.js application starter. These docs describe what it is intended to be, which decisions have been taken, and what currently exists in the repository. They are kept in step with the code (see [living documentation](meta/living-documentation.md)).

The documentation conventions (areas, naming, headers, status values, ADRs, links and portability across forks) are defined in [documentation standards](meta/documentation-standards.md). Earlier versions relied on a separate `STRUCTURE.md`; that file was removed, see [ADR 0022](decisions/0022-maintain-own-documentation-standards.md).

## How to read the status of a statement

Every document says whether it describes a decision, a requirement, a plan, observed code or verified behavior. The vocabulary is defined in [living documentation](meta/living-documentation.md). In short: a document being `accepted` or an ADR being accepted never means the behavior exists. Check [implementation status](product/roadmap/implementation-status.md) for that.

## Map

| Area | What it holds |
|---|---|
| [meta/](meta/README.md) | [Documentation standards](meta/documentation-standards.md), how docs are kept current, plus templates |
| [product/](product/README.md) | Vision, goals and non-goals, [requirements](product/requirements/README.md), milestones, implementation status |
| [shared/](shared/README.md) | Glossary of terms used across documents |
| [architecture/](architecture/README.md) | System design: boundaries, identity, data, API, communication |
| [technology/](technology/README.md) | Technology catalogue: tier, selection and reasoning, including technologies not selected |
| [engineering/](engineering/README.md) | Local setup, conventions, guides (adding a feature), testing and verification |
| [recipes/](recipes/README.md) | Removing or switching off what ships by default, and optional integrations |
| [operations/](operations/README.md) | Configuration, deployment, monitoring, secrets, threat model |
| [decisions/](decisions/README.md) | Architecture decision records, the [central ADR index](decisions/INDEX.md) and [open questions](decisions/open-questions.md) |
| [audits/](audits/README.md) | Dated audits, one folder each: what exists, how good it is, what is wrong |

## Where to start

- New to the project: [vision](product/vision.md), then [architecture overview](architecture/overview.md).
- Want to run it and see it work: [start and check](engineering/getting-started/start-and-check.md).
- Wondering what works today: [implementation status](product/roadmap/implementation-status.md).
- Want a plain-language picture of the project and its authorization, with the problems found: the newest folder in [audits/](audits/README.md).
- Wondering how sound the structure is, where data lives and who owns what: the [architecture assessment](architecture/architecture-assessment.md), the [module catalogue](architecture/module-catalogue.md) and the [data inventory](architecture/data/data-inventory.md).
- Why something is the way it is: [ADR index](decisions/INDEX.md).
- What is still undecided: [open questions](decisions/open-questions.md).
- What authorization must become, and how far the code is: [authorization requirements](product/requirements/authorization/README.md) and their [traceability](product/requirements/authorization/traceability.md).
- Whether implementation can start: [implementation readiness review](temp/kibootia-implementation-readiness.md).

## Non-authoritative material

`temp/` holds working material: [`kibootia-project-definition.md`](temp/kibootia-project-definition.md) is the source of the first version of these docs (marked historical), [`kibootia-ideation-decisions.md`](temp/kibootia-ideation-decisions.md) is the brief that started the 2026-10-28 interview, [`kibootia-decision-log.md`](temp/kibootia-decision-log.md) records the decisions of both interview rounds, and [`kibootia-implementation-readiness.md`](temp/kibootia-implementation-readiness.md) assesses whether implementation planning can start. [`milestone-5-handover.md`](temp/milestone-5-handover.md) is a session handover note. [`authz-srs.md`](temp/authz-srs.md) and [`authz-new-srs.md`](temp/authz-new-srs.md) are the two drafts from which the [authorization requirements](product/requirements/authorization/README.md) were derived, [`authorization-review.md`](temp/authorization-review.md) is the review of 2026-11-11 that derived them, and [`authorization-security-review.md`](temp/authorization-security-review.md) is its security and engineering-quality companion. None is part of the permanent set or kept in step with changes. When one of them and a document here disagree, the document here, together with the ADRs, wins. The project definition predates those decisions; its exclusions of object storage, a full observability stack and user administration no longer apply.
