# 0070 Dated audit folders

- **Type:** adr
- **Module:** platform
- **Status:** accepted
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** observed (documentation): `audits/` and the audit template.

## Context

The owner asked on 2026-11-30 for a place in the documentation to keep audits, with sub-folders that are flexible and that allow several audits on one day, on different branches. The existing reviews were written wherever they fitted: `architecture/architecture-assessment.md` and two files in `temp/`.

[Documentation standards](../meta/documentation-standards.md) say that file and folder names describe a topic, never a date (section 1), and that every folder has an index listing its children (section 4). An audit is the opposite of a topic document: its date and branch are what identify it, and many branches add one at the same time.

## Decision

1. A new area, `audits/`, holds one folder per audit, named `YYYY-MM-DD-HHMM_<branch>_<topic>`. The rules are in [audits](../audits/README.md).
2. Inside the folder only a `README.md` is required. Other files are free.
3. Audit folders are **not listed** in `audits/README.md` or any other shared file.
4. A finished audit is not rewritten. It records branch and commit, and names code in backticks instead of linking to it.
5. `audit` is a new document type, with a [template](../meta/templates/audit.md).

## Alternatives considered

| Alternative | Why not chosen |
|---|---|
| `DD-MM-YY` at the start of the name | Sorts by day of the month, so the folders are not in time order |
| A running number (`audit-007`) | Two branches take the same number and collide when merged |
| A table of all audits in the index | Every branch edits the same lines; this repository has already hit that conflict with its shared tables |
| One file per audit, no folder | An audit often needs several documents |
| Keeping audits in `temp/` | `temp/` is scratch material that nothing relies on |

## Consequences

- To find audits, list the folder; there is no curated index.
- Sections 1 and 4 of the documentation standards have an exception, for this area only.
- Old audits become wrong as the code changes. That is expected; each says what commit it describes.

## Status

accepted. The owner asked for the area, left the naming to the author, and approved the plan on 2026-11-30.

## Related

[Audits](../audits/README.md), [ADR 0022](0022-maintain-own-documentation-standards.md).
