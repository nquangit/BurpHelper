package com.burphelper.feature.screenshot.studio;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class Profile {
    public static final List<String> NOISY_HEADERS = List.of(
            "Sec-Ch-Ua*", "Sec-Fetch-*", "Accept*", "Priority",
            "Upgrade-Insecure-Requests", "Connection");

    public final List<Rule> rules = new ArrayList<>();
    public final Set<String> hiddenRequestHeaders = new LinkedHashSet<>();
    public final Set<String> hiddenResponseHeaders = new LinkedHashSet<>();
    public boolean hideNoisyHeaders;
    public int maxBodyLines;
    public String maskText = "[REDACTED]";
    // Free-text terms typed per capture (same ISO-8859-1 char view as the message text).
    // Deliberately not in toJson(): they usually hold real tokens, which must not be written to Burp preferences.
    public final List<String> omitTerms = new ArrayList<>();
    public final List<String> maskTerms = new ArrayList<>();
    // The same, for one side only; omitTerms and maskTerms apply to both.
    public final List<String> omitRequestTerms = new ArrayList<>();
    public final List<String> omitResponseTerms = new ArrayList<>();
    public final List<String> maskRequestTerms = new ArrayList<>();
    public final List<String> maskResponseTerms = new ArrayList<>();
    // Cut out like the omit terms, but without leaving a marker.
    public final List<String> removeTerms = new ArrayList<>();
    public final List<String> removeRequestTerms = new ArrayList<>();
    public final List<String> removeResponseTerms = new ArrayList<>();

    public Profile() {
        rules.addAll(presets());
    }

    public static Profile defaults() {
        return new Profile();
    }

    public static List<Rule> presets() {
        List<Rule> result = new ArrayList<>();
        result.add(header("Authorization"));
        result.add(header("Proxy-Authorization"));
        result.add(header("Cookie"));
        result.add(header("Set-Cookie"));
        result.add(regex("Bearer token", "(?i)Bearer\\s+([^\\s,;]+)", 1));
        result.add(regex("JWT", "eyJ[A-Za-z0-9_-]*\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+", 0));
        result.add(regex("Password field", "(?i)(?:[\"']?(?:password|passwd|pwd)[\"']?\\s*[:=]\\s*[\"']?)([^\"'&\\s,}]+)", 1));
        result.add(regex("API key / token field", "(?i)(?:[\"']?(?:api_key|apikey|api-key|access_token|secret|client_secret)[\"']?\\s*[:=]\\s*[\"']?)([^\"'&\\s,}]+)", 1));
        result.add(regex("Session ID field", "(?i)(?:[\"']?(?:session_id|sessionid|session-id)[\"']?\\s*[:=]\\s*[\"']?)([^\"'&\\s,}]+)", 1));
        return result;
    }

    public JSONObject toJson() {
        JSONArray ruleArray = new JSONArray();
        for (Rule rule : rules) {
            ruleArray.put(rule.toJson());
        }
        return new JSONObject()
                .put("rules", ruleArray)
                .put("hiddenRequestHeaders", new JSONArray(hiddenRequestHeaders))
                .put("hiddenResponseHeaders", new JSONArray(hiddenResponseHeaders))
                .put("hideNoisyHeaders", hideNoisyHeaders)
                .put("maxBodyLines", maxBodyLines)
                .put("maskText", maskText);
    }

    public static Profile fromJson(String json) {
        if (json == null || json.isBlank()) {
            return defaults();
        }
        try {
            JSONObject object = new JSONObject(json);
            Profile profile = defaults();
            JSONArray savedRules = object.optJSONArray("rules");
            if (savedRules != null) {
                List<Rule> saved = new ArrayList<>();
                for (int i = 0; i < savedRules.length(); i++) {
                    JSONObject rule = savedRules.optJSONObject(i);
                    if (rule != null) {
                        Rule parsed = Rule.fromJson(rule);
                        Rule preset = firstNamed(presets(), parsed.name);
                        if (preset != null && !rule.has("pattern")) {
                            parsed.pattern = preset.pattern;
                        }
                        saved.add(parsed);
                    }
                }
                profile.rules.clear();
                for (Rule preset : presets()) {
                    Rule matching = firstNamed(saved, preset.name);
                    if (matching != null) {
                        preset.pattern = matching.pattern;
                        preset.enabled = matching.enabled;
                    }
                    profile.rules.add(preset);
                }
                for (Rule rule : saved) {
                    if (!isPreset(rule.name)) {
                        profile.rules.add(rule);
                    }
                }
            }
            addStrings(object.optJSONArray("hiddenRequestHeaders"), profile.hiddenRequestHeaders);
            addStrings(object.optJSONArray("hiddenResponseHeaders"), profile.hiddenResponseHeaders);
            profile.hideNoisyHeaders = object.optBoolean("hideNoisyHeaders", false);
            profile.maxBodyLines = Math.max(0, object.optInt("maxBodyLines", 0));
            profile.maskText = object.optString("maskText", "[REDACTED]");
            return profile;
        } catch (RuntimeException ignored) {
            return defaults();
        }
    }

    private static Rule header(String name) {
        return new Rule(name, Rule.Kind.HEADER, name, 0, Rule.Scope.BOTH, false);
    }

    private static Rule regex(String name, String pattern, int group) {
        return new Rule(name, Rule.Kind.REGEX, pattern, group, Rule.Scope.BOTH, false);
    }

    private static Rule firstNamed(List<Rule> rules, String name) {
        for (Rule rule : rules) {
            if (name.equals(rule.name)) {
                return rule;
            }
        }
        return null;
    }

    private static boolean isPreset(String name) {
        return firstNamed(presets(), name) != null;
    }

    private static void addStrings(JSONArray array, Set<String> target) {
        if (array == null) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, null);
            if (value != null) {
                target.add(value);
            }
        }
    }
}
