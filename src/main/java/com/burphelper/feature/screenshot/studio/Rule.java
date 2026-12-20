package com.burphelper.feature.screenshot.studio;

import org.json.JSONObject;

public class Rule {
    public enum Kind { HEADER, REGEX }

    public enum Scope { REQUEST, RESPONSE, BOTH }

    public String name;
    public Kind kind;
    public String pattern;
    public int group;
    public Scope scope;
    public boolean enabled;

    public Rule(String name, Kind kind, String pattern, int group, Scope scope, boolean enabled) {
        this.name = name;
        this.kind = kind;
        this.pattern = pattern;
        this.group = group;
        this.scope = scope;
        this.enabled = enabled;
    }

    public boolean appliesTo(Side side) {
        return scope == Scope.BOTH
                || scope == Scope.REQUEST && side == Side.REQUEST
                || scope == Scope.RESPONSE && side == Side.RESPONSE;
    }

    public JSONObject toJson() {
        return new JSONObject()
                .put("name", name)
                .put("kind", kind.name())
                .put("pattern", pattern)
                .put("group", group)
                .put("scope", scope.name())
                .put("enabled", enabled);
    }

    public static Rule fromJson(JSONObject o) {
        return new Rule(
                o.optString("name", ""),
                enumValue(Kind.class, o.optString("kind", ""), Kind.REGEX),
                o.optString("pattern", ""),
                o.optInt("group", 0),
                enumValue(Scope.class, o.optString("scope", ""), Scope.BOTH),
                o.optBoolean("enabled", false));
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value, E fallback) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return fallback;
        }
    }
}
