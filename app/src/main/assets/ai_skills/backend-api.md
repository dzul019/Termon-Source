SKILL: backend-api
TRIGGERS: api, rest, graphql, backend, server, node, express, worker, cloudflare, endpoint, http
RULES:
1. Validate all request inputs at boundary, return proper HTTP status codes, and avoid leaking stack traces.
2. Enforce timeouts on outbound calls and idempotency on mutations.
