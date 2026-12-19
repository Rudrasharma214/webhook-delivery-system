# Flow 2: Webhook Management

How a tenant creates, changes and removes webhooks, and how the cache stays correct.

## Create, update and delete

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant T as Tenant
    participant A as REST API
    participant DB as PostgreSQL
    participant R as Redis

    T->>A: POST /webhooks (code, url, eventTypes)
    A->>DB: insert with a new signing secret
    A->>R: delete the tenant's cached webhook lists
    A-->>T: 201 with the secret (shown only once)

    T->>A: PUT /webhooks/{code} (url, eventTypes, active)
    A->>DB: find and update
    A->>R: delete the tenant's cached webhook lists
    A-->>T: 200 without the secret

    T->>A: DELETE /webhooks/{code}
    A->>DB: set deleted_at and is_active = false
    A->>R: delete the tenant's cached webhook lists
    A-->>T: 204
```

## Rules

| Rule | Detail |
|---|---|
| Webhook code | Same format as the tenant code. Unique per tenant among webhooks that are not deleted |
| URL | Must start with `http://` or `https://` and must not point to a private or local address |
| Event types | At least one. Duplicates are removed |
| Secret | `whsec_` followed by 32 random bytes. It never changes, is not shown again and is stored encrypted |
| Update | Replaces the URL, event types and active flag. The code cannot change |
| Delete | Soft delete: the row stays for the delivery history, and its code can be used again |
| Isolation | Another tenant's webhook is answered with 404 |

## The webhook cache

Delivery looks up "which active webhooks of this tenant want this event type" through Redis.

| Item | Detail |
|---|---|
| Key | `tenant:{tenantId}:webhooks:{eventType}` |
| Value | The matching webhooks, including their secrets, encrypted. An empty list is cached too |
| Lifetime | 5 minutes, and cleared on every create, update and delete of that tenant |

The database change is saved before the cache is cleared. If Redis is down at that moment, the change stays saved but
the request fails with an error.

## Errors

| Status | When |
|---|---|
| 400 | Invalid code, URL, event types or a missing `active` flag |
| 401 | Missing or wrong tenant headers |
| 404 | Unknown, deleted or another tenant's webhook |
| 409 | Webhook code already used by this tenant |
