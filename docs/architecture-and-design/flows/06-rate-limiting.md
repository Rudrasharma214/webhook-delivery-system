# Flow 6: Rate Limiting

How one IP address is stopped from flooding or guessing keys. It runs before authentication.

## Decision

```mermaid
%%{init: {"theme": "base", "themeVariables": {"background": "#ffffff", "primaryTextColor": "#000000", "lineColor": "#333333", "edgeLabelBackground": "#ffffff"}}}%%
flowchart TD
    REQ["Request (not /actuator)"] --> B{"IP blocked for this<br/>kind of endpoint?"}
    B -->|yes| X["429 + Retry-After"]
    B -->|no| W{"Over 100 requests<br/>this second?"}
    W -->|yes| X
    W -->|no| S{"POST /tenants?"}
    S -->|yes| R{"More than 5<br/>this hour?"}
    R -->|"yes, block the IP"| X
    R -->|no| NEXT["Continue to the API"]
    S -->|no| NEXT
    NEXT --> F{"Answered 401?"}
    F -->|yes| C["Count a failure.<br/>Over the limit: block the IP"]
```

## Limits

| Scope | What counts | Limit | What gets blocked | For |
|---|---|---|---|---|
| IP wall | Every request | 100 per second | Only the extra requests in that second | 1 second |
| Login | 401 answers on tenant endpoints | 10 per minute | All tenant endpoints | 1 hour |
| Admin | 401 answers on `/admin` | 5 per minute | `/admin` | 1 hour |
| Signup | Every `POST /tenants` | 5 per hour | `POST /tenants` | 1 hour |

Exceeding means going **past** the limit. For logins, the 11th wrong key still gets 401 and creates the block, and the
next request gets 429. All numbers are settings (`RATE_LIMIT_*`).

## Redis keys

| Key | Use |
|---|---|
| `ratelimit:wall:{ip}:{window}` | Requests in the current second |
| `ratelimit:{LOGIN, ADMIN or REGISTER}:{ip}:{window}` | Failures or signups in the current window |
| `ratelimit:block:{scope}:{ip}` | An active block. Its remaining lifetime is the `Retry-After` value |

## Good to know

- If Redis is down, requests are let through.
- The IP is the direct connection address. Behind a load balancer, set `FORWARD_HEADERS_STRATEGY=native` to use
  `X-Forwarded-For`, which is trusted only when it comes from a private-address proxy.
- Windows are fixed, so a burst across a window edge can pass almost twice the limit.
- To clear a block locally: `docker-compose exec redis redis-cli FLUSHALL`.
