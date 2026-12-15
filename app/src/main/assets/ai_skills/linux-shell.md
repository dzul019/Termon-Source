SKILL: linux-shell
TRIGGERS: bash, sh, shell, linux, terminal, grep, awk, sed, find, chmod, termux, cli
RULES:
1. Always double-quote variables ("$var") to prevent word splitting.
2. Use TOOL_CALL: sh <cmd> in closed sandbox to verify pipeline behavior.
