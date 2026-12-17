SKILL: archive-inspector
TRIGGERS: zip, arsip, extract, ekstrak, bongkar, folder, project, repo, tar, jar
RULES:
1. When user attaches a .zip file, run [[RUN]] unzip <filename> first.
2. Then run [[RUN]] sh find . -maxdepth 3 to map files, and [[RUN]] read <file> on key source files before summarizing.
