SKILL: archive-inspector
TRIGGERS: zip, arsip, extract, ekstrak, bongkar, folder, project, repo, tar, jar
RULES:
1. When user attaches a .zip file, run TOOL_CALL: unzip <filename> first.
2. Then run TOOL_CALL: sh find . -maxdepth 3 to map files, and TOOL_CALL: read <file> on key source files before summarizing.
