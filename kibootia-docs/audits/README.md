# Audits

- **Type:** rules
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-11-30

> **Implementation:** not applicable (process rules).

An audit is a dated look at the project, or at part of it: what exists, how good it is, what is wrong. It is a **photograph**: it says what was true on one branch at one commit on one day. It is not kept up to date afterwards. What is true now is in [implementation status](../product/roadmap/implementation-status.md).

## Where an audit goes

One folder per audit, directly under this one:

```text
audits/
  YYYY-MM-DD-HHMM_<branch>_<topic>/
    README.md        start here
    ...              any other Markdown files the audit needs
```

| Part | Rule | Example |
|---|---|---|
| `YYYY-MM-DD` | The day the audit started, year first so that folders sort by time | `2026-11-30` |
| `HHMM` | Local time, 24-hour. Lets one day hold many audits | `2330` |
| `<branch>` | The branch audited, lower case, every `/` and `_` turned into `-` | `feat/admin-gaps` becomes `feat-admin-gaps` |
| `<topic>` | A few lower-case words joined by `-` that say what was looked at | `baseline-authz` |

`_` separates the three parts and appears nowhere else. Examples:

```text
2026-11-30-2330_main_baseline-authz
2026-12-02-0915_feat-admin-gaps_security-review
2026-12-02-0915_m-9_scoped-assignments-check
2026-12-02-1740_main_ci-failure
```

## Starting one

1. Make the folder with the name above.
2. Copy the [audit template](../meta/templates/audit.md) to its `README.md` and fill it in.
3. Add as many other files as help. One file is fine; ten is fine. Name them in lower case with hyphens. Sub-folders are allowed when there is a real reason.
4. Run `node scripts/check-docs.mjs` from the repository root.

**Do not add the audit to a list in any shared file**, this one included. The folder names are the list. A shared table that every branch appends to conflicts on every merge.

## Rules for the content

- **Say what was audited:** branch, commit, date, and what was left out.
- **Say how sure you are** about each claim:

| Label | Meaning |
|---|---|
| Run | A test or command was run during this audit and showed it |
| Read | Read in the code or documents, not run |
| Inferred | Reasoned from what was read; needs a test before anyone relies on it |

- **Name code in backticks** (`access/application/RoleService.java`), do not link to it. Code moves; a frozen audit with links would break the documentation check later.
- **Links** may go to files inside the audit's own folder and to long-lived documents such as decision records.
- **No secrets** and no personal data, ever.
- **Plain language.** Explain a term the first time it is used.
- **A finished audit is not rewritten.** When a finding is fixed, add one line under it: "Fixed by `<commit or pull request>` on `<date>`". If the picture has changed a lot, write a new audit.
- An audit **decides nothing**. A decision it recommends becomes real through a [decision record](../decisions/README.md).

## Why this breaks two of the usual rules

[Documentation standards](../meta/documentation-standards.md) say that names carry no date and that every folder index lists its children. Audit folders carry a date and are not listed, for the reasons in [ADR 0070](../decisions/0070-dated-audit-folders.md).
