# Flow 1: Tenant Onboarding and Authentication

How a tenant signs up, proves who it is on later requests, and gets a new key if the old one is lost.

## Signup and authentication

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant T as Tenant
    participant A as REST API
    participant DB as PostgreSQL

    T->>A: POST /tenants (name, code)
    A->>A: create API key and its SHA-256 hash
    A->>DB: insert tenant with the hash
    alt code is free
        A-->>T: 201 with apiKey (shown only once)
    else code is taken
        A-->>T: 409
    end

    T->>A: any tenant request (X-Tenant-ID, X-API-Key)
    A->>DB: find tenant by code
    A->>A: compare key hash in constant time
    alt match
        A->>A: keep the tenant id for the controller
    else no match
        A-->>T: 401
    end
```

## Rules

| Rule | Detail |
|---|---|
| Tenant code | 3 to 64 characters: uppercase letters, digits, `-` or `_`. Unique, enforced by the database |
| API key | `whk_` followed by 32 random bytes. Only its hash is stored |
| No key needed | `POST /tenants`, `/actuator` and `/admin` (which has its own key) |
| One error message | A wrong code and a wrong key get the same 401, so codes cannot be guessed |
| Tenant identity | Comes only from the headers, never from the URL or body |

## Key rotation

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant S as Support
    participant A as REST API
    participant DB as PostgreSQL

    S->>A: POST /admin/tenants/{code}/rotate-key (X-Admin-Key)
    A->>A: check the admin key
    A->>DB: replace the stored hash
    A-->>S: 200 with the new apiKey
```

The old key stops working immediately. Webhooks and history are not touched.

## Errors

| Status | When |
|---|---|
| 400 | Invalid name or code |
| 401 | Missing or wrong tenant headers, or wrong admin key |
| 403 | The admin key setting is empty, so the admin API is off |
| 404 | Rotating the key of an unknown tenant code |
| 409 | Tenant code already taken |
| 429 | Too many attempts, see [rate limiting](06-rate-limiting.md) |
