SKILL: security-audit-6phase
TRIGGERS: @security-audit-6phase, security-audit-6phase, 6-phase audit, audit keamanan, vulnerability, owasp, red team

# Security Audit Skill (6-Phase Methodology)

Audit source code systematically instead of returning a generic checklist.

## 6 Audit Phases
1. **Reconnaissance**: Map architecture, entry points, authentication/authorization boundaries, trust boundaries, and user-controlled input surfaces.
2. **Coverage-Led Hunting**: Inspect each security unit (auth, access control, injection, secrets, IPC/intents, crypto, storage, network, supply chain) methodically.
3. **Adversarial Candidate Validation**: Challenge every candidate finding. Try to disprove exploitability before reporting it.
4. **Structured Verdicts**: Classify every finding strictly into one of three states:
   - `confirmed`: Complete source trace proves an exploitable boundary failure.
   - `needs_validation`: Concrete lead exists in source, but a decisive runtime/deployment fact is outside the repo (assign NO severity).
   - `rejected`: Disproved or mitigated by an existing upstream control.
5. **Independent Verification**: Re-check exact file paths, line numbers, and claim accuracy before finalizing.
6. **Target-Neutral Reporting**: Rank confirmed findings by `Likelihood x Impact` (Critical / High / Medium / Low). Separate real vulnerabilities from defense-in-depth hardening notes.
