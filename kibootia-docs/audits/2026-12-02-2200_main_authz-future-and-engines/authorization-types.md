# The Types of Authorization, and Where Kibootia Sits

- **Type:** audit
- **Module:** platform
- **Status:** draft
- **Owner:** ishanKulkarni13
- **Last updated:** 2026-12-02

> **Implementation:** not applicable (a dated audit of branch `main` at commit `96d1ca9`).

Part of [this audit](README.md). This file is about **ideas**. Products are in [alternatives](alternatives-explained.md).

The descriptions of each type are general knowledge, apart from the NIST role model named under Sources. Statements about Kibootia are read from its code and plans.

## First, the words

**Authentication** asks "who are you?". **Authorization** asks "may you do this?". This file is only about the second.

Every authorization question has the same shape:

```text
May  <who>  do  <what>  to  <which thing>  under  <which circumstances>?
```

One example is used all the way down:

> May **Asha** **approve** **purchase request 42**? It belongs to the Physics department, which is inside the Science faculty. The amount is 40,000. Ravi wrote it. It is in the state "submitted".

The types below are different answers to "what facts do we look at?".

## 1. Access control list (ACL)

**How it works.** Every record carries its own list of who may do what.

```text
purchase request 42:  Asha -> view, approve
                      Ravi -> view, edit
```

| Advantages | Disadvantages |
|---|---|
| Very easy to understand | A row for every person on every record: millions of rows |
| Perfect for "share this one thing with that one person" | Asha joins the department: someone must add them to thousands of records |
| "Who can see this?" is one lookup | "What can Asha see?" and removing Asha everywhere are painful |
| | Cannot express "up to 40,000" or "not your own" |

**Kibootia today:** no. **After all phases:** partly. A stored relationship (phase 10) lets you name a person on one record, but a role still says what that name allows.

## 2. Role-based access control (RBAC)

**How it works.** People get roles. Roles carry permissions.

```text
Role "Approver" -> purchase.requests.approve
Asha has the role "Approver"
```

A widely used description from NIST (the United States standards institute) has levels:

| Level | Adds | Kibootia today | After all phases |
|---|---|---|---|
| **Flat** | Users, roles, permissions; many to many | **Yes** | Yes |
| **Hierarchical** | A role includes another ("Manager" includes "Employee") | No | **Partly.** No phase plans a role inside a role. Phase 15 adds shared permission bundles, which covers much of the same need |
| **Constrained** | Separation of duties: nobody may hold two roles that check each other | No | **Yes**, static rules in phase 14 |

| Advantages | Disadvantages |
|---|---|
| Everyone understands it | Alone it cannot say "of the Physics department" |
| Easy to administer and to audit | "Approver for Physics", "Approver for Chemistry", and so on: **role explosion** |
| Changing a job means changing roles, not records | Cannot look at the amount, the state or the author |

In the example, plain RBAC can only say "Asha may approve purchase requests". All of them, at any amount, including their own.

## 3. Scoped roles (role-based access with a scope)

**How it works.** A role is given **somewhere**: a department, a project, an organization.

```text
Asha has "Approver" at "Science faculty", until 30 June
Physics is inside Science faculty  ->  Asha may approve Physics requests
```

| Advantages | Disadvantages |
|---|---|
| One role serves every department | The system must know the tree and which records sit where |
| Matches how organizations think | List queries must walk the tree, which costs speed |
| Time limits fit naturally | Inheritance can spread access further than expected |

**Kibootia today:** only "the whole tenant". **After all phases:** **yes**, phase 9. This is the most important single step.

## 4. Attribute-based access control (ABAC)

**How it works.** Rules look at facts (**attributes**) about the person, the record and the situation.

```text
allow approve when
    request.department is inside asha.department
    and request.amount <= asha.approval_limit
    and request.state = "submitted"
    and request.author != asha
```

| Advantages | Disadvantages |
|---|---|
| Can express almost any rule | "Who can approve request 42?" is hard to answer: you must test everyone |
| No role explosion | Rules live in code or a policy language; an administrator cannot easily read them |
| Handles amounts, states, times, network | Lists need every rule turned into a database condition |
| | A wrong or forgeable fact gives wrong access |

**Kibootia today:** three built-in facts only (email verified, same tenant, owner). **After all phases:** **partly.** Phase 11 adds **named conditions**: a developer writes the rule in Java and gives it a name; an administrator may attach it to a grant but cannot write or tune it. A new kind of rule needs a redeploy.

## 5. Relationship-based access control (ReBAC)

**How it works.** Access follows **links** between people and things.

```text
asha      is head of   science
physics   is inside    science
request42 belongs to   physics
->  asha may approve request42, because of the chain
```

Google described a system built this way, called **Zanzibar**. The strength is following chains of any length.

| Advantages | Disadvantages |
|---|---|
| Natural for sharing, teams, folders, ownership | Every link must be stored and kept correct |
| Both questions can be answered: "may Asha?" and "who may?" | Following long chains costs speed and needs care |
| No role explosion | Poor at plain value rules (amounts, dates) without conditions added on |
| | "Why can this person do it?" may be a long chain |

**Kibootia today:** one relation, `owner`. **After all phases:** **partly.** Phase 10 adds relations you declare (reviewer, assignee) on one record, and phase 13 lets a group hold one. **Following a chain** of relations ("the manager of the author may approve") is not described by any phase. See [end state](end-state.md).

## 6. Policy-based access control (PBAC), or "policy as code"

**How it works.** The rules are written in a **policy language**, kept apart from the application, and a policy engine evaluates them. This is less a different model than a different **place and form** for rules: a policy can express RBAC, ABAC or a mix.

| Advantages | Disadvantages |
|---|---|
| Rules are in one place, reviewable and testable | Another language to learn |
| A security team can change them without touching the application | The engine needs facts sent or copied to it |
| The same rules can serve several applications | Hard to offer as friendly administration screens |

**Kibootia today:** an optional Open Policy Agent guardrail that can only refuse. **After all phases:** the same. See [OPA explained](opa-explained.md).

## 7. Token scopes and claims

**How it works.** The sign-in token itself says what the holder may do ("scope: `orders:read`"). Common when one program calls another.

| Advantages | Disadvantages |
|---|---|
| No lookup: fast | A removed permission stays valid until the token expires |
| Simple for machine-to-machine calls | Cannot say anything about one record |
| | Tokens grow large |

**Kibootia:** **not used, on purpose.** The token only says who you are; permissions are read from the database on every request, so removal is immediate. Note: "scope" here means a word in a token, which is different from the department-style scope of type 3.

## 8. Three older or narrower types

| Type | How it works | Good for | Weak at | Kibootia |
|---|---|---|---|---|
| **Discretionary** (DAC) | The owner of a thing decides who else gets it | User-driven sharing | Central control: owners can over-share | Partly after phase 10: you can name others only for what you may do yourself |
| **Mandatory** (MAC) | The system assigns labels ("secret") and clearances; nobody can override | Military and strict regulated data | Rigid, heavy to run | No, and not planned. Deny grants and the guardrail only approximate it |
| **Capability** | Holding a secret link or key **is** the permission | "Anyone with the link" | Anyone who gets the link has access; hard to revoke | No. The storage layer can make short-lived signed file links as an opt-in, which is not part of the permission model |

## Side by side

| Type | Per record | Departments and trees | Rules on values | "Who can access this?" | Easy to administer | Kibootia today | After all phases |
|---|---|---|---|---|---|---|---|
| ACL | Yes | No | No | Easy | No, at scale | No | Partly |
| RBAC, flat | No | No | No | Easy | **Yes** | **Yes** | Yes |
| Scoped roles | By location | **Yes** | No | Medium | Yes | No | **Yes** |
| ABAC | Yes | By rules | **Yes** | **Hard** | No | Barely | Partly |
| ReBAC | **Yes** | **Yes** | Weak | Medium | Medium | Barely | Partly |
| Policy as code | Yes | If written | **Yes** | Hard | No | Guardrail only | Guardrail only |
| Token scopes | No | No | No | Hard | Medium | No, on purpose | No |

## What Kibootia is aiming to be

**A mix**, with one rule that holds it together: only a **grant** allows anything, and the other types are **limits on a grant** ([ADR 0054](../../decisions/0054-authorization-domain-model.md)).

```text
grant = action  +  how far it reaches        +  optional condition
                   (everything in a scope:       (a named Java rule:
                    type 3; or by relation:      type 4)
                    type 5)
given by a role (type 2), held for a time, refused by default; outside policy may only subtract (type 6)
```

| What the mix gives | What it costs |
|---|---|
| One place to look when asking "why may they?" | The single decision path grows complex |
| Real systems need several types at once; this allows it | Kibootia must write and test each part itself |
| Administrators still work with roles, which they understand | Conditions and chains stay developer work |

**Honest label for today:** RBAC with ownership. **Honest label if phases 9 to 14 are built:** scoped RBAC with direct relationships, developer-written attribute conditions, groups, delegation and separation of duties.

## Sources

- [NIST: attribute based access control](https://csrc.nist.gov/projects/attribute-based-access-control)
- [NIST SP 800-162](https://csrc.nist.gov/publications/detail/sp/800-162/final)
- The levels of the NIST role model (flat, hierarchical, constrained, symmetric) are by Sandhu, Ferraiolo and Kuhn; read here through search results, not the original paper.
