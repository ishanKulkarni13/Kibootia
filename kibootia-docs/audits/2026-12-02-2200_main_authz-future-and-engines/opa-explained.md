# Open Policy Agent Explained

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). Statements about OPA come from its documentation (see Sources) unless marked **(general knowledge)**.

## In one paragraph

**Open Policy Agent** (OPA, said "oh-pa") is a free, open source program that answers questions about rules. You write the rules in its language, **Rego**. Your application asks "may this happen?" by sending it a small document; OPA evaluates the rules and sends back an answer. OPA does not know your users, does not store your records and does not enforce anything itself: it only **decides** from what it is given.

It is an Apache 2.0 project, graduated in the Cloud Native Computing Foundation. In August 2025 its creators and many of the team at its company, Styra, joined Apple; their announcement said the project's governance and licence do not change.

## The idea behind it

Authorization has four jobs. The usual names:

| Name | Job | In Kibootia |
|---|---|---|
| **Enforcement point** (PEP) | Stops the action when the answer is no | The check at the top of a business operation |
| **Decision point** (PDP) | Works out yes or no | `access/domain/DefaultDecisionPoint.java` |
| **Information point** (PIP) | Supplies the facts | The grants query; the record's own owner field |
| **Administration point** (PAP) | Where rules are edited | The role screens |

OPA is **only a decision point**. If you use it, the other three jobs are still yours.

## How it works

Three things meet inside OPA:

| Part | What it is | Changes |
|---|---|---|
| **Policy** | Rules written in Rego | When you deploy new rules |
| **Data** | Facts OPA keeps in memory | When someone loads new data |
| **Input** | The question being asked right now | On every request |

### Our shipped policy, line by line

`infra/opa/guardrails.rego`:

```rego
package kibootia.guardrails

deny contains sprintf("%s is frozen", [input.action]) if {
	input.action in data.guardrails_config.frozen_actions
}

deny contains "the principal is blocked" if {
	input.principal.id in data.guardrails_config.blocked_principals
}
```

| Line | Meaning |
|---|---|
| `package kibootia.guardrails` | A name space. The answer is asked for at the path `kibootia/guardrails/deny` |
| `deny contains ... if { }` | "Add this reason to the set called `deny`, if everything in the braces is true" |
| `input.action` | Taken from the question |
| `data.guardrails_config.frozen_actions` | Taken from the data file `infra/opa/data.json`, which ships empty |

An empty `deny` means "no objection". Because the shipped lists are empty, the policy objects to nothing until you add something.

### A question and its answer

```text
POST /v1/data/kibootia/guardrails/deny
{"input": {"action": "identity.users.erase",
           "principal": {"kind": "user", "id": "...", "tenant": "..."},
           "resource": null}}

-> {"result": []}                                     no objection
-> {"result": ["identity.users.erase is frozen"]}     refuse
```

### What a fuller rule could look like

An **illustration only**: not in the repository and not run.

```rego
package purchase

default allow := false

allow if {
	input.resource.department in input.principal.approver_of
	input.resource.amount <= input.principal.approval_limit
	input.resource.author != input.principal.id
}
```

Look at what the caller must send: which departments the person approves for, their limit, the record's department, amount and author. **Writing the rule is the easy part. Getting correct facts to it is the work.**

## Getting facts into OPA

The documentation lists these ways, in the order it recommends considering them:

| Way | How | Main limit |
|---|---|---|
| Inside the sign-in token | The token carries the facts | Only refreshed at the next sign-in; token size |
| In the input | The application sends them with each question | The application must know what each policy needs |
| Bundles | OPA downloads policy and data from a server you provide | Everything is held in memory; updates arrive with a delay |
| Push | A synchronizer writes data into OPA | Everything held in memory; you build the synchronizer |
| Pull during a decision | The policy calls another service | Slower; depends on that service; no built-in retry |

## What else comes with it

| Feature | What it does |
|---|---|
| **Bundles** | Distribute policy and data to many OPA copies without restarting them |
| **Decision logs** | Report every question and answer to a server or the console; sensitive fields can be masked |
| **Tests** | `opa test` runs tests written in Rego. Ours are in `infra/opa/guardrails_test.rego` and run in CI |
| **Ways to run** | A server, a helper beside each application ("sidecar"), a Go library, or compiled to WebAssembly (**general knowledge**) |

## Lists: the hard question

"May Asha approve request 42?" is easy for OPA. "Which requests may Asha approve, page 3?" is harder: OPA does not have your table.

OPA's answer is **partial evaluation**: you tell it which facts are unknown (the table columns), and it returns the leftover condition, which can be turned into SQL. Its documentation has a data filtering feature that does this, with `/v1/compile/...`, and names MySQL as a target.

Limits stated in the documentation:

- Rules must stay inside a restricted part of Rego: no `default` rules over unknowns, limited use of `not` and `every`, and few built-in functions.
- `startswith`, `endswith` and `contains` are not supported for the MySQL target.
- The pages read did not say whether every part of this is in the free product. **Not confirmed.**

Our [ADR 0056](../../decisions/0056-authorization-evaluation-engine.md) says OPA's list filtering is "partly, not re-checked". The documentation does describe SQL filters. Nothing was run here either.

## How Kibootia uses it today

It is a **brake**, not the driver ([ADR 0066](../../decisions/0066-opa-as-a-narrowing-guardrail.md)).

```text
1. Kibootia's own roles decide first
2. They say no        -> refused; OPA is never asked
3. They say yes, and the action is on the guarded list
                      -> OPA is asked for reasons to refuse
4. Any reason         -> refused
5. OPA slow, down, or the path is wrong
                      -> refused (it "fails closed")
```

| Point | Detail |
|---|---|
| Switched on by default | **No** (`kibootia.policy.opa.enabled=false`) |
| Which actions are asked about | Only those listed in `kibootia.policy.opa.actions` |
| What OPA is told | Identifiers only: action, who, tenant, record type, ID and owner. **No amounts, states, times or network address** |
| Time limits | 0.5 s to connect, 1 s to read |
| The code | `policy/opa/OpaGuardrail.java`, plugged in as a `ResourceRule` |
| The server | `compose.yaml`, profile `policy`, version 1.22.2, listening on the local machine only |
| Removable | Yes, the whole `policy` module |

Because OPA is told identifiers only, **today's guardrail could not run the purchase example above** without changing what `OpaGuardrail` sends.

### Two things to know before relying on it

- **Editing the files does nothing until OPA is restarted**, although the file says otherwise. This is finding F5 of the audit of 2026-11-30, still unfixed.
- The screens do not know about the guardrail, so a button can show and then be refused.

## Why use it

| Reason | Detail |
|---|---|
| An outside brake | A change freeze or a blocked account, without a deployment of the application |
| Separate owners | A security team can own the rules; developers own the application |
| Testable, reviewable rules | Files in version control with their own tests |
| One language for many systems | The same engine is used for infrastructure rules, for example in Kubernetes (**general knowledge**) |
| Safe in our setup | It can only subtract, so a bad rule cannot give anyone access |

## Why not use it, or not for everything

| Reason | Detail |
|---|---|
| Rego is its own language | Unfamiliar to most developers; easy to write a rule that silently matches nothing |
| It does not hold your data | Roles, departments and relationships must be sent or copied to it |
| Copies go stale | A removed permission may still apply until the copy updates. Kibootia promises "next request" |
| Lists are harder | The restricted part of Rego, plus translating into queries for each table |
| Another service | To run, secure, monitor and upgrade |
| Outage | Whatever it guards is refused while it is down |
| Its control interface is powerful | Anyone who can change its data can stop guarded actions |
| No screens for administrators | Role editing stays your job |

## Should OPA make all our decisions?

**No.** Keep it as the guardrail.

Making it the main engine would mean: copying roles, assignments and later departments and relationships into OPA and keeping them current; rewriting the decision rule in Rego; translating partial results into database queries; mapping its answers to our reason codes; and accepting that if it stops, everything stops. We would still own every screen and safeguard. The earlier decisions ([ADR 0027](../../decisions/0027-central-authorization-decision-point.md), [ADR 0066](../../decisions/0066-opa-as-a-narrowing-guardrail.md)) reached the same answer.

**Would OPA help with very complex authorization?** Only partly. OPA is strong at complex **logic**. Complex authorization is mostly hard because of **data**: who is inside what, who relates to what, and filtering lists by it. For that, relationship engines are the closer fit ([alternatives](alternatives-explained.md)).

| Choose OPA for | Do not choose OPA for |
|---|---|
| Freezes, blocklists, network or time rules from a security team | Roles that administrators edit |
| The same policy across several services | Sharing and deep folder or team chains |
| Infrastructure and pipeline rules | A single application whose rules fit its own code |

## Sources

Read on 2026-12-02.

- [OPA: external data](https://www.openpolicyagent.org/docs/external-data)
- [OPA: data filtering](https://www.openpolicyagent.org/docs/filtering), [the supported fragment](https://www.openpolicyagent.org/docs/filtering/fragment), [SQL tutorial](https://www.openpolicyagent.org/docs/filtering/tutorial-sql-filtering)
- [OPA: decision logs](https://www.openpolicyagent.org/docs/management-decision-logs) (from search results)
- [Announcement from OPA's creators](https://openpolicyagent.org/blog/note-from-teemu-tim-and-torin-to-the-open-policy-agent-community-2dbbfe494371) (from search results)
