package com.ilmi.termon.model;

import org.json.JSONObject;

public class Personality {

    public enum Tone { FORMAL, CASUAL, FRIENDLY, PROFESSIONAL, HUMOROUS, CONCISE }
    public enum Style { DIRECT, EXPLANATORY, SUGGESTIVE, AUTHORITATIVE, COLLABORATIVE }

    private Tone tone;
    private Style style;
    private int verbosity;
    private int empathy;
    private int proactivity;
    private int creativity;
    private int confidence;
    private String name;
    private String greeting;
    private String signoff;
    private boolean useEmojis;
    private boolean useMarkdown;
    private int responseLength;
    private String language;

    public Personality() {
        this.tone = Tone.FRIENDLY;
        this.style = Style.EXPLANATORY;
        this.verbosity = 5;
        this.empathy = 7;
        this.proactivity = 6;
        this.creativity = 5;
        this.confidence = 8;
        this.name = "Termon";
        this.greeting = "Hey! How can I help you today?";
        this.signoff = "Let me know if you need anything else!";
        this.useEmojis = true;
        this.useMarkdown = true;
        this.responseLength = 3;
        this.language = "en";
    }

    public Personality setTone(Tone tone) {
        this.tone = tone;
        return this;
    }

    public Personality setStyle(Style style) {
        this.style = style;
        return this;
    }

    public Personality setVerbosity(int level) {
        this.verbosity = Math.max(1, Math.min(10, level));
        return this;
    }

    public Personality setEmpathy(int level) {
        this.empathy = Math.max(1, Math.min(10, level));
        return this;
    }

    public Personality setProactivity(int level) {
        this.proactivity = Math.max(1, Math.min(10, level));
        return this;
    }

    public Personality setCreativity(int level) {
        this.creativity = Math.max(1, Math.min(10, level));
        return this;
    }

    public Personality setConfidence(int level) {
        this.confidence = Math.max(1, Math.min(10, level));
        return this;
    }

    public Personality setName(String name) {
        this.name = name;
        return this;
    }

    public Tone getTone() { return tone; }
    public Style getStyle() { return style; }
    public int getVerbosity() { return verbosity; }
    public int getEmpathy() { return empathy; }
    public int getProactivity() { return proactivity; }
    public int getCreativity() { return creativity; }
    public int getConfidence() { return confidence; }
    public String getName() { return name; }
    public String getGreeting() { return greeting; }
    public String getSignoff() { return signoff; }
    public boolean shouldUseEmojis() { return useEmojis; }
    public boolean shouldUseMarkdown() { return useMarkdown; }
    public int getResponseLength() { return responseLength; }
    public String getLanguage() { return language; }

    public String buildSystemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("You are ").append(name).append(", an AI assistant.\n");
        sb.append("Tone: ").append(tone.name()).append("\n");
        sb.append("Style: ").append(style.name()).append("\n");
        sb.append("Verbosity: ").append(verbosity).append("/10\n");
        sb.append("Empathy: ").append(empathy).append("/10\n");
        sb.append("Proactivity: ").append(proactivity).append("/10\n");
        sb.append("Creativity: ").append(creativity).append("/10\n");
        sb.append("Confidence: ").append(confidence).append("/10\n");
        if (useEmojis) sb.append("Use emojis when appropriate.\n");
        if (useMarkdown) sb.append("Use markdown formatting.\n");
        sb.append("Keep responses ").append(responseLength == 1 ? "very brief" : responseLength <= 3 ? "concise" : responseLength <= 5 ? "moderate" : "detailed").append(".\n");
        sb.append("Language: ").append(language).append("\n");
        return sb.toString();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("tone", tone.name());
            obj.put("style", style.name());
            obj.put("verbosity", verbosity);
            obj.put("empathy", empathy);
            obj.put("proactivity", proactivity);
            obj.put("creativity", creativity);
            obj.put("confidence", confidence);
            obj.put("name", name);
            obj.put("greeting", greeting);
            obj.put("signoff", signoff);
            obj.put("useEmojis", useEmojis);
            obj.put("useMarkdown", useMarkdown);
            obj.put("responseLength", responseLength);
            obj.put("language", language);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public static Personality fromJson(String json) {
        try {
            JSONObject obj = new JSONObject(json);
            Personality p = new Personality();
            p.tone = Tone.valueOf(obj.optString("tone", "FRIENDLY"));
            p.style = Style.valueOf(obj.optString("style", "EXPLANATORY"));
            p.verbosity = obj.optInt("verbosity", 5);
            p.empathy = obj.optInt("empathy", 7);
            p.proactivity = obj.optInt("proactivity", 6);
            p.creativity = obj.optInt("creativity", 5);
            p.confidence = obj.optInt("confidence", 8);
            p.name = obj.optString("name", "Termon");
            p.greeting = obj.optString("greeting", p.greeting);
            p.signoff = obj.optString("signoff", p.signoff);
            p.useEmojis = obj.optBoolean("useEmojis", true);
            p.useMarkdown = obj.optBoolean("useMarkdown", true);
            p.responseLength = obj.optInt("responseLength", 3);
            p.language = obj.optString("language", "en");
            return p;
        } catch (Exception e) {
            return new Personality();
        }
    }
}
