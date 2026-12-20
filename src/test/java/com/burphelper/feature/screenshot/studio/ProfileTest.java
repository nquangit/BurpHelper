package com.burphelper.feature.screenshot.studio;

import junit.framework.TestCase;
import org.json.JSONArray;
import org.json.JSONObject;

public class ProfileTest extends TestCase {
    public void testDefaultsContainDisabledFreshPresets() {
        Profile first = Profile.defaults();
        Profile second = Profile.defaults();

        assertFalse(first.rules.isEmpty());
        for (Rule rule : first.rules) {
            assertFalse(rule.enabled);
        }
        first.rules.get(0).enabled = true;
        assertFalse(second.rules.get(0).enabled);
        assertFalse(first.hideNoisyHeaders);
        assertEquals(0, first.maxBodyLines);
        assertEquals("[REDACTED]", first.maskText);
    }

    public void testRuleAppliesToSideAndRoundTripsJson() {
        Rule rule = new Rule("request only", Rule.Kind.REGEX, "secret=(.*)", 1, Rule.Scope.REQUEST, true);

        Rule restored = Rule.fromJson(rule.toJson());

        assertEquals(rule.name, restored.name);
        assertEquals(rule.kind, restored.kind);
        assertEquals(rule.pattern, restored.pattern);
        assertEquals(rule.group, restored.group);
        assertEquals(rule.scope, restored.scope);
        assertTrue(restored.enabled);
        assertTrue(restored.appliesTo(Side.REQUEST));
        assertFalse(restored.appliesTo(Side.RESPONSE));
    }

    public void testProfileRoundTripsAllSettingsAndCustomRules() {
        Profile profile = Profile.defaults();
        profile.rules.get(0).enabled = true;
        profile.rules.get(0).pattern = "X-Authorization";
        profile.rules.add(new Rule("custom", Rule.Kind.REGEX, "x=(.+)", 1, Rule.Scope.RESPONSE, true));
        profile.hiddenRequestHeaders.add("X-Request-Secret");
        profile.hiddenResponseHeaders.add("X-Response-Secret");
        profile.hideNoisyHeaders = true;
        profile.maxBodyLines = 7;
        profile.maskText = "MASK";

        Profile restored = Profile.fromJson(profile.toJson().toString());

        assertTrue(restored.rules.get(0).enabled);
        assertEquals("X-Authorization", restored.rules.get(0).pattern);
        assertEquals("custom", restored.rules.get(restored.rules.size() - 1).name);
        assertTrue(restored.hiddenRequestHeaders.contains("X-Request-Secret"));
        assertTrue(restored.hiddenResponseHeaders.contains("X-Response-Secret"));
        assertTrue(restored.hideNoisyHeaders);
        assertEquals(7, restored.maxBodyLines);
        assertEquals("MASK", restored.maskText);
    }

    public void testInvalidOrBlankJsonReturnsDefaults() {
        assertDefaults(Profile.fromJson(null));
        assertDefaults(Profile.fromJson("  "));
        assertDefaults(Profile.fromJson("not json"));
    }

    public void testMissingPresetIsAddedDisabled() {
        Rule savedPreset = Profile.presets().get(0);
        savedPreset.enabled = true;
        savedPreset.pattern = "Saved-Pattern";
        JSONObject json = new JSONObject()
                .put("rules", new JSONArray().put(savedPreset.toJson()));

        Profile restored = Profile.fromJson(json.toString());

        assertEquals(Profile.presets().size(), restored.rules.size());
        assertTrue(restored.rules.get(0).enabled);
        assertEquals("Saved-Pattern", restored.rules.get(0).pattern);
        for (int i = 1; i < restored.rules.size(); i++) {
            assertFalse(restored.rules.get(i).enabled);
        }
        assertFalse(restored.hideNoisyHeaders);
        assertEquals("[REDACTED]", restored.maskText);
    }

    public void testMissingPresetPatternUsesBuiltInDefault() {
        JSONObject json = new JSONObject()
                .put("rules", new JSONArray().put(new JSONObject()
                        .put("name", "Authorization")
                        .put("enabled", true)));

        Profile restored = Profile.fromJson(json.toString());

        assertEquals("Authorization", restored.rules.get(0).pattern);
        assertTrue(restored.rules.get(0).enabled);
    }

    private static void assertDefaults(Profile profile) {
        assertEquals(Profile.presets().size(), profile.rules.size());
        for (Rule rule : profile.rules) {
            assertFalse(rule.enabled);
        }
    }
}
