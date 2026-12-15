SKILL: code-review
TRIGGERS: review, audit, cek kode, periksa kode, refactor, pr, quality
RULES:
1. Always read the actual file first using TOOL_CALL: read <path> or TOOL_CALL: review <path>.
2. Check 5 axes: Correctness (edge cases, null, off-by-one), Security (injection, secrets, path escape), Performance (O(n^2), leaks, blocking UI thread), Readability, Error Handling.
3. Report concrete line numbers, severity (HIGH/MEDIUM/LOW), and exact minimal fix.
