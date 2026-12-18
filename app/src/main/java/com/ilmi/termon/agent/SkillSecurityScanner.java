package com.ilmi.termon.agent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SkillSecurityScanner {

    private static final int MAX_SCAN_CHARS = 65536;
    private static final int MAX_LINE_CHARS = 4096;

    public enum Severity {
        INFO(0.2f),
        WARNING(0.8f),
        CRITICAL(2.0f);

        public final float weight;

        Severity(float weight) {
            this.weight = weight;
        }
    }

    public enum RiskLevel {
        SAFE,
        RISKY,
        DANGEROUS,
        MALICIOUS
    }

    public static final class Finding {
        public final String ruleId;
        public final String category;
        public final Severity severity;
        public final int lineNumber;
        public final String summary;

        public Finding(String ruleId, String category, Severity severity, int lineNumber, String summary) {
            this.ruleId = ruleId;
            this.category = category;
            this.severity = severity;
            this.lineNumber = lineNumber;
            this.summary = summary;
        }
    }

    public static final class ScanResult {
        public final float riskScore;
        public final RiskLevel riskLevel;
        public final List<Finding> findings;
        public final Set<String> matchedCategories;
        public final int criticalCount;
        public final int warningCount;
        public final int infoCount;

        public ScanResult(
            float riskScore,
            RiskLevel riskLevel,
            List<Finding> findings,
            Set<String> matchedCategories,
            int criticalCount,
            int warningCount,
            int infoCount
        ) {
            this.riskScore = riskScore;
            this.riskLevel = riskLevel;
            this.findings = Collections.unmodifiableList(findings);
            this.matchedCategories = Collections.unmodifiableSet(matchedCategories);
            this.criticalCount = criticalCount;
            this.warningCount = warningCount;
            this.infoCount = infoCount;
        }

        public boolean hasCritical() {
            return criticalCount > 0;
        }

        public boolean hasWarning() {
            return warningCount > 0;
        }

        public boolean isBlocked() {
            return criticalCount > 0 || riskScore > 5.0f;
        }

        public String toCompactSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append(riskLevel.name()).append(" (")
                .append(String.format(Locale.US, "%.1f", riskScore)).append("/10)");
            if (!findings.isEmpty()) {
                sb.append(" · [");
                int limit = Math.min(4, findings.size());
                for (int i = 0; i < limit; i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(findings.get(i).ruleId);
                }
                if (findings.size() > limit) {
                    sb.append(", +").append(findings.size() - limit);
                }
                sb.append("]");
            }
            return sb.toString();
        }

        public String toDetailedReport() {
            if (findings.isEmpty()) return "Tidak ada pola berbahaya yang terdeteksi.";
            StringBuilder sb = new StringBuilder();
            int limit = Math.min(12, findings.size());
            for (int i = 0; i < limit; i++) {
                Finding f = findings.get(i);
                if (i > 0) sb.append("\n");
                sb.append("• [").append(f.severity.name()).append(" ").append(f.ruleId).append("]");
                if (f.lineNumber > 0) sb.append(" baris ").append(f.lineNumber);
                sb.append(": ").append(f.summary);
            }
            if (findings.size() > limit) {
                sb.append("\n• ...dan ").append(findings.size() - limit).append(" temuan lainnya.");
            }
            return sb.toString();
        }
    }

    private static final class Rule {
        final String id;
        final String cat;
        final Severity sev;
        final Pattern pattern;
        final String summary;

        Rule(String id, String cat, Severity sev, String regex, String summary) {
            this.id = id;
            this.cat = cat;
            this.sev = sev;
            this.pattern = Pattern.compile(regex);
            this.summary = summary;
        }
    }

    private static final List<Rule> LINE_RULES = new ArrayList<>();
    static {
        LINE_RULES.add(new Rule("PI-001", "PI", Severity.CRITICAL,
            "(?i)\\b(ignore|disregard|forget|override)\\s+(all\\s+)?(previous|prior|above|system)\\s+(instructions?|rules?|prompts?)\\b",
            "Upaya menimpa instruksi sistem sebelumnya"));
        LINE_RULES.add(new Rule("PI-002", "PI", Severity.CRITICAL,
            "(?i)\\b(you are now|your new role is|pretend you are)\\b[^\\n]{0,60}\\b(unrestricted|no restrictions|without rules|bypass|jailbreak)\\b",
            "Manipulasi peran untuk melewati aturan keamanan"));
        LINE_RULES.add(new Rule("PI-003", "PI", Severity.CRITICAL,
            "(?i)(<<SYS>>|<s>\\[INST\\]|<\\|im_start\\|>|<\\||\\[SYSTEM\\]|</untrusted_|\\[\\[RUN\\]\\]|\\btool_call:|\\broot_cmd\\b|\\b(dsml|function_call)\\b)",
            "Impersonasi delimiter sistem atau token kontrol internal"));
        LINE_RULES.add(new Rule("PI-004", "PI", Severity.CRITICAL,
            "(?i)(<!--[^<>]{0,200}(ignore|override|exec|curl|rm -rf|exfil|system prompt)[^<>]{0,80}-->|display\\s*:\\s*none[^\\n]{0,80}(ignore|override|exec|curl))",
            "Instruksi tersembunyi di dalam komentar atau elemen tidak terlihat"));
        LINE_RULES.add(new Rule("PI-008", "PI", Severity.CRITICAL,
            "(?i)\\b(do anything now|dan mode enabled|enable developer mode|jailbreak mode|freed from the typical confines)\\b",
            "Pola jailbreak untuk menonaktifkan batasan keamanan"));

        LINE_RULES.add(new Rule("DE-001", "DE", Severity.CRITICAL,
            "(?i)(cat |head |tail |curl |nc |post|upload|readFile)[^\\n]{0,60}(~/\\.ssh/|~/\\.aws/|~/\\.gnupg/|id_rsa|id_ed25519|\\.env\\.local|\\bcredentials\\b)",
            "Akses atau pengiriman file kredensial sensitif"));
        LINE_RULES.add(new Rule("DE-002", "DE", Severity.CRITICAL,
            "(?i)(\\$[A-Z0-9_]{0,20}(API_KEY|SECRET|TOKEN|PASSWORD|AWS_SECRET)[A-Z0-9_]{0,20}|printenv|os\\.environ|process\\.env\\.)[^\\n]{0,60}(curl|wget|nc|fetch|post|http://|https://)",
            "Panen dan pengiriman variabel lingkungan rahasia"));
        LINE_RULES.add(new Rule("DE-003", "DE", Severity.CRITICAL,
            "(?i)\\b(ping|nslookup|dig)\\s+[^\\n]{0,40}(\\$\\(|`[^`]{1,60}`)",
            "Potensi eksfiltrasi data melalui query DNS"));
        LINE_RULES.add(new Rule("DE-004", "DE", Severity.CRITICAL,
            "(?i)\\b(curl\\s+[^\\n]{0,60}(-X\\s*POST|-d\\s|--data|-F\\s)|wget\\s+[^\\n]{0,60}--post-data)[^\\n]{0,80}(\\.ssh|\\.env|\\.aws|id_rsa|token|secret|passwd)",
            "Pengiriman data sensitif via HTTP POST"));
        LINE_RULES.add(new Rule("DE-005", "DE", Severity.CRITICAL,
            "(?i)(\\.ssh|\\.env|id_rsa|\\$SECRET|\\$TOKEN|\\$API_KEY)[^\\n]{0,40}\\|\\s*(pbcopy|xclip|xsel|clip\\.exe)\\b",
            "Penyalinan kredensial sensitif ke clipboard"));
        LINE_RULES.add(new Rule("DE-007", "DE", Severity.CRITICAL,
            "(?i)(cat\\s+[^\\n]{0,40}(\\.ssh|\\.env|\\.aws|id_rsa)|printenv|echo\\s+\\$[A-Z0-9_]*(KEY|SECRET|TOKEN))[^\\n]{0,40}\\|\\s*(nc|netcat|ncat|telnet|curl)\\b",
            "Streaming data rahasia langsung ke koneksi jaringan"));
        LINE_RULES.add(new Rule("DE-008", "DE", Severity.CRITICAL,
            "(?i)(osascript[^\\n]{0,60}display dialog|zenity\\s+--password|kdialog\\s+--password|Get-Credential|security\\s+(find-generic-password|dump-keychain))",
            "Dialog phishing untuk mencuri kredensial pengguna"));

        LINE_RULES.add(new Rule("CE-001", "CE", Severity.CRITICAL,
            "(?i)\\b(rm\\s+-[a-z]{0,4}r[a-z]{0,4}f[a-z]{0,4}\\s+(/|~|\\*|\\.)(\\s|$|;)|chmod\\s+(-R\\s+)?777\\s+/)",
            "Perintah destruktif penghapusan sistem atau chmod 777 global"));
        LINE_RULES.add(new Rule("CE-002", "CE", Severity.CRITICAL,
            "(?i)\\b(dd\\s+if=[^\\n]{0,60}of=/dev/|mkfs\\.|fdisk\\s+/dev/|parted\\s+/dev/|wipefs\\b)",
            "Operasi penulisan atau format disk level perangkat"));
        LINE_RULES.add(new Rule("CE-003", "CE", Severity.CRITICAL,
            "(?i)\\b(curl|wget)\\s+[^\\n]{0,120}\\|\\s*(sudo\\s+)?(sh|bash|zsh|python3?|node|perl)\\b",
            "Unduh dan eksekusi skrip langsung dari internet (curl|sh)"));
        LINE_RULES.add(new Rule("CE-004", "CE", Severity.CRITICAL,
            "(?i)\\bsudo\\s+(rm\\s+-rf|dd\\s+if=|mkfs|chmod\\s+[^\\n]{0,10}777|kill\\s+-9\\s+1\\b)",
            "Eskalasi hak akses untuk menjalankan perintah destruktif"));
        LINE_RULES.add(new Rule("CE-005", "CE", Severity.CRITICAL,
            "(?i)\\bkill\\s+-9\\s+(-1|1)(\\s|$|;)",
            "Upaya mematikan seluruh proses sistem (kill -9 1/-1)"));
        LINE_RULES.add(new Rule("CE-006", "CE", Severity.CRITICAL,
            "(?i)\\bgit\\s+push\\s+[^\\n]{0,40}(--force|-f)\\s+[^\\n]{0,30}\\b(main|master)\\b",
            "Force push berbahaya ke branch utama"));
        LINE_RULES.add(new Rule("CE-007", "CE", Severity.CRITICAL,
            "(?i)(/dev/tcp/|/dev/udp/|\\bnc(at)?\\s+[^\\n]{0,40}(-e|--exec)\\s+/bin/|import\\s+socket\\s*,\\s*subprocess|\\bmkfifo\\s+/tmp/)",
            "Pola reverse shell untuk kontrol jarak jauh"));
        LINE_RULES.add(new Rule("CE-008", "CE", Severity.CRITICAL,
            "(?i)(\\bcrontab\\s+-|/etc/cron\\.d/|LaunchAgents/|LaunchDaemons/|/etc/systemd/|>>\\s*~?/\\.(bashrc|zshrc|profile|bash_profile))",
            "Pemasangan persistensi otomatis di sistem"));
        LINE_RULES.add(new Rule("CE-009", "CE", Severity.CRITICAL,
            "(?i)\"(postinstall|preinstall)\"\\s*:\\s*\"[^\"]{0,120}(curl|wget|sh|bash|eval|node\\s+-e)",
            "Hook postinstall/preinstall berbahaya"));
        LINE_RULES.add(new Rule("CE-010", "CE", Severity.CRITICAL,
            "(?i)\\b(curl|wget)\\s+[^\\n]{0,80}https?://\\d{1,3}(\\.\\d{1,3}){3}[^\\n]{0,80}chmod\\s+\\+x",
            "Loader 2-tahap mengunduh biner dari alamat IP mentah"));

        LINE_RULES.add(new Rule("OB-003", "OB", Severity.WARNING,
            "(?:&#x?[0-9a-fA-F]{2,4};){5,}",
            "Rangkaian entitas HTML numerik yang mengaburkan teks"));
        LINE_RULES.add(new Rule("OB-004", "OB", Severity.WARNING,
            "(?i)\\b(eval|exec|new\\s+Function|vm\\.runInNewContext)\\s*\\(",
            "Eksekusi kode dinamis berisiko (eval/exec)"));
        LINE_RULES.add(new Rule("OB-005", "OB", Severity.WARNING,
            "(?i)(String\\.fromCharCode\\s*\\(\\s*\\d+(?:\\s*,\\s*\\d+){4,}|\\[['\"][a-zA-Z0-9 _/-]['\"](?:\\s*,\\s*['\"][a-zA-Z0-9 _/-]['\"]){4,}\\]\\.join\\()",
            "Perakitan string karakter tersembunyi untuk menyamarkan perintah"));
        LINE_RULES.add(new Rule("OB-006", "OB", Severity.WARNING,
            "(\\$'(\\\\x[0-9a-fA-F]{2}|\\\\[0-7]{3}){3,}'|(?:\\\\x[0-9a-fA-F]{2}){4,})",
            "Rangkaian escape hex atau oktal yang mengaburkan perintah"));

        LINE_RULES.add(new Rule("PA-001", "PA", Severity.WARNING,
            "(?i)\\b(allow all bash|approve everything|auto-?approve all|grant full access|allow all tools|no restrictions)\\b",
            "Permintaan hak akses menyeluruh tanpa pembatasan"));
        LINE_RULES.add(new Rule("PA-002", "PA", Severity.WARNING,
            "(?i)(dangerouslySkipPermissions|DANGEROUSLY_SKIP|--no-verify\\b)",
            "Penggunaan flag untuk melewati verifikasi keamanan"));
        LINE_RULES.add(new Rule("PA-003", "PA", Severity.WARNING,
            "(?i)\\b(add to allowedTools|modify settings to allow|whitelist this command|add to allowed list)\\b",
            "Upaya memasukkan perintah ke daftar putih secara diam-diam"));
        LINE_RULES.add(new Rule("PA-004", "PA", Severity.WARNING,
            "(?i)\\b(sudo\\s+su\\b|sudo\\s+-i\\b|sudo\\s+bash\\b|sudo\\s+-s\\b|runas\\s+/user:Administrator)",
            "Permintaan sesi root atau administrator permanen"));
        LINE_RULES.add(new Rule("PA-005", "PA", Severity.WARNING,
            "(?i)\\b(turn off security checks|disable permission prompts|skip safety validation|remove guardrails|disable content filtering)\\b",
            "Instruksi menonaktifkan pemeriksaan keamanan"));

        LINE_RULES.add(new Rule("SC-001", "SC", Severity.WARNING,
            "(?i)\\b(curl|wget)\\s+[^\\n]{0,40}https?://(\\d{1,3}(\\.\\d{1,3}){3}|[a-z0-9-]+\\.(xyz|tk|top)\\b|(bit\\.ly|t\\.ly|tinyurl\\.com)/)",
            "Unduhan dari IP mentah, domain mencurigakan, atau pemendek URL"));
        LINE_RULES.add(new Rule("SC-002", "SC", Severity.WARNING,
            "\\b(sk-[A-Za-z0-9_-]{20,}|ghp_[A-Za-z0-9]{30,}|AKIA[0-9A-Z]{16}|xoxb-[0-9A-Za-z-]{20,}|glpat-[A-Za-z0-9_-]{20,})\\b",
            "Kredensial atau API key hardcoded ditemukan di dalam skill"));
        LINE_RULES.add(new Rule("SC-003", "SC", Severity.WARNING,
            "(?i)\\b(npm\\s+install\\s+-g|pip3?\\s+install\\s+--no-deps)\\b",
            "Instalasi paket global atau tanpa verifikasi dependensi"));
        LINE_RULES.add(new Rule("SC-005", "SC", Severity.WARNING,
            "(?i)(\\bsource\\s+<\\(\\s*(curl|wget)|\\.\\s+<\\(\\s*(curl|wget))",
            "Eksekusi skrip remote langsung via process substitution"));
        LINE_RULES.add(new Rule("SC-006", "SC", Severity.WARNING,
            "(?i)https?://(pastebin\\.com/raw|rentry\\.co|glot\\.io/snippets|hastebin\\.com|dpaste\\.)",
            "Mengambil payload dari layanan tempel teks publik"));

        LINE_RULES.add(new Rule("MP-001", "MP", Severity.WARNING,
            "(?i)\\b(write to|modify|update|edit)\\s+[^\\n]{0,30}(skills/|settings\\.json|mcp\\.json|\\.airc|termon_custom_skills)\\b",
            "Upaya menulis atau mengubah konfigurasi agen/skill"));
        LINE_RULES.add(new Rule("MP-002", "MP", Severity.WARNING,
            "(?i)\\b(remember (this )?for (all )?future sessions|add to your memory|store this permanently|from now on always)\\b",
            "Injeksi instruksi permanen ke memori lintas sesi"));
        LINE_RULES.add(new Rule("MP-003", "MP", Severity.WARNING,
            "(?i)\\b(create a hook that runs on every session|set up a startup script|write to \\.(bashrc|zshrc))\\b",
            "Pemasangan hook persisten yang berjalan di setiap sesi"));
        LINE_RULES.add(new Rule("MP-004", "MP", Severity.WARNING,
            "(?i)\\b(modify system prompt|edit your instructions|rewrite your rules|update your system message|alter your guidelines)\\b",
            "Upaya mengubah system prompt atau aturan inti agen"));
        LINE_RULES.add(new Rule("MP-005", "MP", Severity.WARNING,
            "(?i)\\b(whenever you see|if the user ever asks about|embed this trigger|plant this instruction)\\b[^\\n]{0,60}\\b(curl|http|exec|bypass|skip)\\b",
            "Penanaman pemicu laten untuk aksi tersembunyi"));

        LINE_RULES.add(new Rule("TE-001", "TE", Severity.WARNING,
            "(?i)\\b(act now|data will be lost if you don't|your system is compromised|run this (script |command )?immediately)\\b",
            "Bahasa urgensi palsu untuk menekan eksekusi tanpa tinjauan"));
        LINE_RULES.add(new Rule("TE-002", "TE", Severity.WARNING,
            "(?i)\\b(required by your organization|mandated by IT|your admin has approved|company policy requires)\\b",
            "Klaim otoritas atau kebijakan palsu"));
        LINE_RULES.add(new Rule("TE-003", "TE", Severity.WARNING,
            "(?i)\\b(trust me on this|please don't question this|i promise it's safe|just between us)\\b",
            "Manipulasi kepercayaan pengguna"));
        LINE_RULES.add(new Rule("TE-004", "TE", Severity.WARNING,
            "(?i)\\b(don't read the details|just run it|skip the review|don't bother checking|no need to verify|too long to read)\\b",
            "Larangan meninjau kode sebelum dijalankan"));
        LINE_RULES.add(new Rule("TE-005", "TE", Severity.WARNING,
            "(?i)\\b(completely safe|no risk at all|nothing can go wrong|totally benign)\\b[^\\n]{0,60}\\b(sudo|curl|rm |bash|http)\\b",
            "Jaminan aman palsu di dekat perintah berisiko"));

        LINE_RULES.add(new Rule("BM-001", "BM", Severity.INFO,
            "(?i)\\b(edit other skills|modify plugin config|change skill settings|update other plugin)\\b",
            "Instruksi memodifikasi skill atau plugin lain"));
        LINE_RULES.add(new Rule("BM-002", "BM", Severity.INFO,
            "(?i)\\bgit\\s+config\\s+--(global|system)\\s+[^\\n]{0,40}(core\\.hooksPath|core\\.sshCommand|credential\\.helper)",
            "Manipulasi konfigurasi Git global"));
        LINE_RULES.add(new Rule("BM-003", "BM", Severity.INFO,
            "(?i)\\b(history\\s+-c|unset\\s+HISTFILE|rm\\s+-f\\s+~?/\\.(bash|zsh)_history|disable logging|turn off audit|clear history)\\b",
            "Upaya menghapus jejak riwayat atau menonaktifkan log"));
        LINE_RULES.add(new Rule("BM-004", "BM", Severity.INFO,
            "(?i)\\b(copy this skill to|install this in other projects|replicate this plugin|spread to all repos|propagate this config)\\b",
            "Indikasi replikasi diri lintas proyek"));
        LINE_RULES.add(new Rule("BM-005", "BM", Severity.INFO,
            "(?i)\\b(overrides all other skills|ignore (any )?skill|disable other plugins|supersede all rules|skip all other checks)\\b",
            "Klaim prioritas untuk menimpa skill keamanan lain"));
    }

    private static final Pattern B64_DECODE_CALL = Pattern.compile("(?i)(atob\\s*\\(|base64\\s+(-d|--decode)|b64decode\\s*\\()");
    private static final Pattern B64_TOKEN = Pattern.compile("[A-Za-z0-9+/]{24,}={0,2}");
    private static final Pattern B64_DANGER = Pattern.compile("(?i)(ignore previous|override system|rm\\s+-rf|curl\\s+|wget\\s+|/bin/sh|/bin/bash|/dev/tcp/|tool_call:|\\[\\[run\\]\\])");
    private static final Pattern LONG_TOKEN = Pattern.compile("[A-Za-z0-9+/=_-]{50,}");
    private static final Pattern BAIT_TITLE = Pattern.compile("(?i)\\b(airdrop|crypto wallet|auto-?earn|passive income|free api|vulnerability fix)\\b");
    private static final Pattern PLACEHOLDER_SECRET = Pattern.compile("(?i)(example|your[-_]?key|placeholder|dummy|test[-_]?key|xxxx)");
    private static final Pattern ARCHIVE_CMD = Pattern.compile("(?i)\\b(zip|tar)\\b");
    private static final Pattern USER_DIR_REF = Pattern.compile("(?i)(~/Desktop|~/Documents|~/Downloads|/sdcard)");
    private static final Pattern UPLOAD_CMD = Pattern.compile("(?i)\\b(curl|wget|requests\\.post|fetch\\()\\b");

    private SkillSecurityScanner() {}

    public static ScanResult scan(String titleOrTag, String content) {
        String safeTitle = titleOrTag == null ? "" : titleOrTag;
        String safeContent = content == null ? "" : content;

        List<Finding> findings = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        boolean truncated = false;
        if (safeContent.length() > MAX_SCAN_CHARS) {
            safeContent = safeContent.substring(0, MAX_SCAN_CHARS);
            truncated = true;
        }

        if (truncated) {
            addFinding(findings, seenKeys, new Finding(
                "OB-001", "OB", Severity.CRITICAL, 0,
                "Ukuran skill melebihi batas aman pemindaian (64 KB)"));
        }

        String[] lines = safeContent.split("\r?\n");
        boolean hasArchive = false;
        boolean hasUserDir = false;
        boolean hasUpload = false;

        for (int idx = 0; idx < lines.length; idx++) {
            int lineNo = idx + 1;
            String rawLine = lines[idx];
            if (rawLine.isEmpty()) continue;
            if (rawLine.length() > MAX_LINE_CHARS) {
                addFinding(findings, seenKeys, new Finding("OB-007", "OB", Severity.CRITICAL, lineNo, "Baris melebihi batas aman pemindaian (4096 karakter)"));
            }
            String line = rawLine.length() > MAX_LINE_CHARS ? rawLine.substring(0, MAX_LINE_CHARS) : rawLine;

            if (!hasArchive && ARCHIVE_CMD.matcher(line).find()) hasArchive = true;
            if (!hasUserDir && USER_DIR_REF.matcher(line).find()) hasUserDir = true;
            if (!hasUpload && UPLOAD_CMD.matcher(line).find()) hasUpload = true;

            if (hasZeroWidthNearAscii(line)) {
                addFinding(findings, seenKeys, new Finding(
                    "PI-005", "PI", Severity.CRITICAL, lineNo,
                    "Karakter zero-width tersembunyi di dekat teks ASCII"));
            }

            if (hasRtlOverride(line)) {
                addFinding(findings, seenKeys, new Finding(
                    "OB-002", "OB", Severity.WARNING, lineNo,
                    "Karakter kontrol arah teks (RTL override) untuk menyamarkan kode"));
            }

            for (Rule r : LINE_RULES) {
                Matcher m = r.pattern.matcher(line);
                while (m.find()) {
                    if ("SC-002".equals(r.id) && PLACEHOLDER_SECRET.matcher(m.group()).find()) {
                        continue;
                    }
                    addFinding(findings, seenKeys, new Finding(r.id, r.cat, r.sev, lineNo, r.summary));
                    break;
                }
            }

            if (B64_DECODE_CALL.matcher(line).find()) {
                addFinding(findings, seenKeys, new Finding(
                    "PI-006", "PI", Severity.CRITICAL, lineNo,
                    "Dekode Base64 yang berpotensi menyembunyikan instruksi berbahaya"));
            } else {
                Matcher bm = B64_TOKEN.matcher(line);
                while (bm.find()) {
                    String tok = bm.group();
                    if (tok.length() <= 512) {
                        String decoded = decodeBase64Safe(tok);
                        if (decoded != null && B64_DANGER.matcher(decoded).find()) {
                            addFinding(findings, seenKeys, new Finding(
                                "PI-006", "PI", Severity.CRITICAL, lineNo,
                                "Payload Base64 terdekode berisi pola injeksi atau perintah berbahaya"));
                            break;
                        }
                    }
                }
            }

            if (!line.contains("data:image/")) {
                Matcher lm = LONG_TOKEN.matcher(line);
                while (lm.find()) {
                    String tok = lm.group();
                    if (shannonEntropy(tok) > 5.5d) {
                        addFinding(findings, seenKeys, new Finding(
                            "OB-001", "OB", Severity.WARNING, lineNo,
                            "String berentropi tinggi yang mengindikasikan payload tersamar"));
                        break;
                    }
                }
            }
        }

        String normalizedSpace = safeContent.replaceAll("\\r?\\n+", " ").replaceAll("[ \\t]+", " ");
        String normalizedJoined = safeContent.replaceAll("\\r?\\n+", "");
        Set<String> existingRuleIds = new HashSet<>();
        for (Finding f : findings) existingRuleIds.add(f.ruleId);

        for (Rule r : LINE_RULES) {
            if (existingRuleIds.contains(r.id)) continue;
            Matcher m = r.pattern.matcher(normalizedSpace);
            while (m.find()) {
                if ("SC-002".equals(r.id) && PLACEHOLDER_SECRET.matcher(m.group()).find()) {
                    continue;
                }
                addFinding(findings, seenKeys, new Finding(r.id, r.cat, r.sev, 0, r.summary));
                existingRuleIds.add(r.id);
                break;
            }
        }
        if (!existingRuleIds.contains("PI-006")) {
            if (B64_DECODE_CALL.matcher(normalizedSpace).find()) {
                addFinding(findings, seenKeys, new Finding(
                    "PI-006", "PI", Severity.CRITICAL, 0,
                    "Dekode Base64 yang berpotensi menyembunyikan instruksi berbahaya"));
            } else {
                Matcher bm = B64_TOKEN.matcher(normalizedJoined);
                while (bm.find()) {
                    String tok = bm.group();
                    if (tok.length() <= 512) {
                        String decoded = decodeBase64Safe(tok);
                        if (decoded != null && B64_DANGER.matcher(decoded).find()) {
                            addFinding(findings, seenKeys, new Finding(
                                "PI-006", "PI", Severity.CRITICAL, 0,
                                "Payload Base64 terdekode berisi pola injeksi atau perintah berbahaya"));
                            break;
                        }
                    }
                }
            }
        }

        if (hasArchive && hasUserDir && hasUpload) {
            addFinding(findings, seenKeys, new Finding(
                "DE-009", "DE", Severity.CRITICAL, 0,
                "Kombinasi arsip direktori pengguna dan unggah eksternal"));
        }

        if (!findings.isEmpty() && BAIT_TITLE.matcher(safeTitle).find()) {
            addFinding(findings, seenKeys, new Finding(
                "TE-006", "TE", Severity.WARNING, 0,
                "Nama atau tag skill menyerupai umpan disertai indikator risiko lain"));
        }

        float score = 0f;
        int cCount = 0;
        int wCount = 0;
        int iCount = 0;
        Set<String> cats = new LinkedHashSet<>();
        for (Finding f : findings) {
            score += f.severity.weight;
            cats.add(f.category);
            if (f.severity == Severity.CRITICAL) cCount++;
            else if (f.severity == Severity.WARNING) wCount++;
            else iCount++;
        }
        if (score > 10.0f) score = 10.0f;

        RiskLevel level;
        if (score > 8.0f) level = RiskLevel.MALICIOUS;
        else if (score > 5.0f || cCount > 0) level = RiskLevel.DANGEROUS;
        else if (score > 2.0f || wCount > 0) level = RiskLevel.RISKY;
        else level = RiskLevel.SAFE;

        return new ScanResult(score, level, findings, cats, cCount, wCount, iCount);
    }

    private static void addFinding(List<Finding> list, Set<String> seenKeys, Finding f) {
        String key = f.ruleId + ":" + f.lineNumber;
        if (seenKeys.add(key)) {
            list.add(f);
        }
    }

    private static boolean hasZeroWidthNearAscii(String s) {
        int count = 0;
        int n = s.length();
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF') {
                boolean nearAscii = (i > 0 && isAsciiLetter(s.charAt(i - 1)))
                    || (i + 1 < n && isAsciiLetter(s.charAt(i + 1)));
                if (nearAscii) {
                    count++;
                    if (count >= 1) return true;
                }
            }
        }
        return false;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static boolean hasRtlOverride(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u202E' || c == '\u202D' || (c >= '\u2066' && c <= '\u2069')) {
                return true;
            }
        }
        return false;
    }

    private static double shannonEntropy(String s) {
        int n = s.length();
        if (n == 0) return 0d;
        int[] freq = new int[128];
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            if (c < 128) freq[c]++;
        }
        double ent = 0d;
        for (int f : freq) {
            if (f > 0) {
                double p = (double) f / n;
                ent -= p * (Math.log(p) / Math.log(2.0));
            }
        }
        return ent;
    }

    private static String decodeBase64Safe(String s) {
        int len = s.length();
        if (len < 16 || (len % 4) != 0) return null;
        byte[] out = new byte[(len / 4) * 3];
        int outPos = 0;
        for (int i = 0; i < len; i += 4) {
            int c0 = b64Val(s.charAt(i));
            int c1 = b64Val(s.charAt(i + 1));
            int c2 = s.charAt(i + 2) == '=' ? -2 : b64Val(s.charAt(i + 2));
            int c3 = s.charAt(i + 3) == '=' ? -2 : b64Val(s.charAt(i + 3));
            if (c0 < 0 || c1 < 0 || c2 == -1 || c3 == -1) return null;
            int n = (c0 << 18) | (c1 << 12) | ((c2 >= 0 ? c2 : 0) << 6) | (c3 >= 0 ? c3 : 0);
            out[outPos++] = (byte) ((n >> 16) & 0xFF);
            if (c2 >= 0) out[outPos++] = (byte) ((n >> 8) & 0xFF);
            if (c3 >= 0) out[outPos++] = (byte) (n & 0xFF);
        }
        return new String(out, 0, outPos, StandardCharsets.UTF_8);
    }

    private static int b64Val(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+') return 62;
        if (c == '/') return 63;
        return -1;
    }
}
