package com.burphelper.feature.screenshot.studio;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public final class MessageTransformer {
    private static final long REGEX_BUDGET_NANOS = 500_000_000L;
    // Placeholder while the line is processed, so later terms, rules and mask terms cannot match inside "[...]".
    private static final String OMIT_MARK = "\u0000";
    private static final String OMITTED = "[...]";

    private MessageTransformer() {
    }

    /** omittedTerms / removedTerms / maskedTerms: occurrences of the typed texts cut / cut unmarked / replaced. */
    public record Result(String text, int[] matchCounts, List<String> errors, int omittedTerms, int removedTerms,
                         int maskedTerms) {
    }

    public static Result transform(String text, Profile p, Side side, List<int[]> removedLineRanges) {
        String source = text == null ? "" : text;
        Profile profile = p == null ? Profile.defaults() : p;
        String mask = asciiMask(profile.maskText);
        List<Line> lines = splitLines(source);
        int separator = headerSeparator(lines);
        int[] counts = new int[profile.rules.size()];
        List<String> errors = new ArrayList<>();
        RegexState[] regexes = compileRegexes(profile, side, errors);
        List<OutputLine> output = new ArrayList<>();
        List<String> omitTerms = terms(profile.omitTerms,
                side == Side.REQUEST ? profile.omitRequestTerms : profile.omitResponseTerms);
        List<String> maskTerms = terms(profile.maskTerms,
                side == Side.REQUEST ? profile.maskRequestTerms : profile.maskResponseTerms);
        List<String> removeTerms = terms(profile.removeTerms,
                side == Side.REQUEST ? profile.removeRequestTerms : profile.removeResponseTerms);
        // The "}," of a pasted JSON block would be cut from the whole message, with nothing to show it.
        removeTerms.removeIf(t -> t.chars().noneMatch(c -> c > 0x7f || Character.isLetterOrDigit(c)));
        int omitted = 0;
        int removed = 0;
        int masked = 0;

        for (int i = 0; i < lines.size();) {
            Line line = lines.get(i);
            boolean header = line.number > 1 && line.number < separator;
            if (inRanges(line.number, removedLineRanges)) {
                int end = i;
                while (end + 1 < lines.size() && inRanges(lines.get(end + 1).number, removedLineRanges)) {
                    end++;
                }
                Line last = lines.get(end);
                output.add(new OutputLine("... [" + (end - i + 1) + " lines hidden] ...",
                        last.ending, last.number > separator));
                i = end + 1;
                continue;
            }

            if (header && hidden(headerName(line.content), profile, side)) {
                i++;
                continue;
            }

            // Omit never cuts silently (that would fake the message): cut text leaves "[...]", and a run of
            // lines left with nothing else becomes one "... [N lines omitted] ..." line.
            Omission cut = omit(line, omitTerms);
            if (cut.wholeLine) {
                int run = 1;
                Line last = line;
                omitted += cut.count;
                while (i + run < lines.size() && !inRanges(lines.get(i + run).number, removedLineRanges)) {
                    Omission next = omit(lines.get(i + run), omitTerms);
                    if (!next.wholeLine) {
                        break;
                    }
                    omitted += next.count;
                    last = lines.get(i + run);
                    run++;
                }
                output.add(new OutputLine("... [" + run + (run == 1 ? " line" : " lines") + " omitted] ...",
                        last.ending, last.number > separator));
                i += run;
                continue;
            }
            omitted += cut.count;
            String value = cut.text;
            int removedHere = 0;
            for (String term : removeTerms) {
                int n = occurrences(value, term);
                if (n > 0) {
                    value = value.replace(term, "");
                    removedHere += n;
                }
            }
            removed += removedHere;
            // A line left empty goes too: among the headers it would read as the end of the headers.
            if (removedHere > 0 && line.number > 1 && value.isBlank()) {
                i++;
                continue;
            }
            String headerName = header ? headerName(value) : null;
            for (int ruleIndex = 0; ruleIndex < profile.rules.size(); ruleIndex++) {
                Rule rule = profile.rules.get(ruleIndex);
                if (!rule.enabled || !rule.appliesTo(side)) {
                    continue;
                }
                if (rule.kind == Rule.Kind.HEADER) {
                    if (headerName != null && headerName.equalsIgnoreCase(rule.pattern)) {
                        value = headerName + ": " + mask;
                        counts[ruleIndex]++;
                    }
                } else if (regexes[ruleIndex] != null && !regexes[ruleIndex].timedOut) {
                    try {
                        Replacement replacement = replace(value, regexes[ruleIndex], rule.group, mask);
                        value = replacement.text;
                        counts[ruleIndex] += replacement.count;
                    } catch (RegexTimeout | StackOverflowError ignored) {
                        regexes[ruleIndex].timedOut = true;
                        errors.add(rule.name + ": timeout");
                    }
                }
            }
            for (String term : maskTerms) {
                int n = occurrences(value, term);
                if (n > 0) {
                    value = value.replace(term, mask);
                    masked += n;
                }
            }
            output.add(new OutputLine(value.replace(OMIT_MARK, OMITTED), line.ending, line.number > separator));
            i++;
        }

        return new Result(join(truncateBody(output, profile.maxBodyLines)), counts, List.copyOf(errors), omitted,
                removed, masked);
    }

    public static String transformTarget(String target, Profile p) {
        if (target == null) {
            return null;
        }
        Profile profile = p == null ? Profile.defaults() : p;
        String mask = asciiMask(profile.maskText);
        String result = target;
        for (Rule rule : profile.rules) {
            if (rule.enabled && rule.kind == Rule.Kind.HEADER && "Host".equalsIgnoreCase(rule.pattern)) {
                result = maskTargetHost(result, mask);
                break;
            }
        }
        for (String term : terms(profile.maskTerms, profile.maskRequestTerms)) {
            result = result.replace(term, mask);
        }
        for (Rule rule : profile.rules) {
            if (!rule.enabled || rule.kind != Rule.Kind.REGEX) {
                continue;
            }
            try {
                RegexState state = new RegexState(Pattern.compile(rule.pattern));
                result = replace(result, state, rule.group, mask).text;
            } catch (PatternSyntaxException | RegexTimeout | StackOverflowError ignored) {
                // A target has no Result channel; invalid and timed-out rules are skipped.
            }
        }
        return result;
    }

    public static List<int[]> parseRanges(String spec) {
        List<int[]> result = new ArrayList<>();
        if (spec == null || spec.isBlank()) {
            return result;
        }
        for (String part : spec.split(",", -1)) {
            Matcher matcher = Pattern.compile("\\s*(\\d+)\\s*(?:-\\s*(\\d+)\\s*)?").matcher(part);
            if (!matcher.matches()) {
                throw new IllegalArgumentException("Invalid line range: " + part.trim());
            }
            int start;
            int end;
            try {
                start = Integer.parseInt(matcher.group(1));
                end = matcher.group(2) == null ? start : Integer.parseInt(matcher.group(2));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid line range: " + part.trim(), ex);
            }
            if (start < 1 || end < start) {
                throw new IllegalArgumentException("Invalid line range: " + part.trim());
            }
            result.add(new int[]{start, end});
        }
        return result;
    }

    public static List<String> headerNames(String text) {
        List<Line> lines = splitLines(text == null ? "" : text);
        int separator = headerSeparator(lines);
        Set<String> seen = new HashSet<>();
        List<String> result = new ArrayList<>();
        for (Line line : lines) {
            if (line.number <= 1 || line.number >= separator) {
                continue;
            }
            String name = headerName(line.content);
            if (name != null && seen.add(name.toLowerCase(Locale.ROOT))) {
                result.add(name);
            }
        }
        return result;
    }

    private static RegexState[] compileRegexes(Profile profile, Side side, List<String> errors) {
        RegexState[] result = new RegexState[profile.rules.size()];
        for (int i = 0; i < profile.rules.size(); i++) {
            Rule rule = profile.rules.get(i);
            if (!rule.enabled || rule.kind != Rule.Kind.REGEX || !rule.appliesTo(side)) {
                continue;
            }
            try {
                result[i] = new RegexState(Pattern.compile(rule.pattern));
            } catch (PatternSyntaxException ex) {
                errors.add(rule.name + ": " + ex.getDescription());
            }
        }
        return result;
    }

    private static Replacement replace(String source, RegexState state, int group, String mask) {
        if (state.remainingNanos <= 0) {
            throw new RegexTimeout();
        }
        long started = System.nanoTime();
        long deadline = started + state.remainingNanos;
        try {
            Matcher matcher = state.pattern.matcher(new DeadlineSequence(source, deadline));
            StringBuilder result = new StringBuilder(source.length());
            int copiedUntil = 0;
            int count = 0;
            while (matcher.find()) {
                if (group < 0 || group > matcher.groupCount() || matcher.start(group) < 0) {
                    continue;
                }
                result.append(source, copiedUntil, matcher.start(group)).append(mask);
                copiedUntil = matcher.end(group);
                count++;
            }
            if (count == 0) {
                return new Replacement(source, 0);
            }
            result.append(source, copiedUntil, source.length());
            return new Replacement(result.toString(), count);
        } finally {
            state.remainingNanos -= System.nanoTime() - started;
        }
    }

    private static List<OutputLine> truncateBody(List<OutputLine> lines, int maximum) {
        if (maximum <= 0) {
            return lines;
        }
        int bodyCount = 0;
        for (OutputLine line : lines) {
            if (line.body) {
                bodyCount++;
            }
        }
        if (bodyCount <= maximum) {
            return lines;
        }
        List<OutputLine> result = new ArrayList<>();
        int kept = 0;
        String lastEnding = "";
        for (OutputLine line : lines) {
            if (!line.body || kept < maximum) {
                result.add(line);
                if (line.body) {
                    kept++;
                }
            } else {
                lastEnding = line.ending;
            }
        }
        result.add(new OutputLine("... [" + (bodyCount - maximum) + " more lines] ...", lastEnding, true));
        return result;
    }

    private static boolean hidden(String name, Profile profile, Side side) {
        Set<String> configured = side == Side.REQUEST
                ? profile.hiddenRequestHeaders : profile.hiddenResponseHeaders;
        for (String hidden : configured) {
            if (name.equalsIgnoreCase(hidden)) {
                return true;
            }
        }
        if (!profile.hideNoisyHeaders) {
            return false;
        }
        for (String noisy : Profile.NOISY_HEADERS) {
            if (noisy.endsWith("*")) {
                if (name.regionMatches(true, 0, noisy, 0, noisy.length() - 1)) {
                    return true;
                }
            } else if (name.equalsIgnoreCase(noisy)) {
                return true;
            }
        }
        return false;
    }

    /**
     * How many texts hidden on one side only can still be read in the other side's text. Short texts are left
     * out: they appear everywhere by chance.
     * shortcut: checks the 200 longest texts only, this runs on the UI thread.
     */
    public static int stillShown(List<String> omitted, List<String> masked, String otherText) {
        return (int) terms(omitted, masked).stream().limit(200)
                .filter(t -> t.length() >= 8 && otherText.contains(t)).count();
    }

    private static List<String> terms(List<String> both, List<String> oneSide) {
        List<String> raw = new ArrayList<>(both);
        raw.addAll(oneSide);
        List<String> result = new ArrayList<>();
        for (String term : raw) {
            String t = term == null ? "" : term.replace("\r", "");
            if (!t.isEmpty() && !result.contains(t)) {
                result.add(t);
            }
        }
        // Longest first, so a term that contains another is replaced whole.
        result.sort((a, b) -> b.length() - a.length());
        return result;
    }

    private static Omission omit(Line line, List<String> terms) {
        String value = line.content;
        int count = 0;
        for (String term : terms) {
            int n = occurrences(value, term);
            if (n > 0) {
                value = value.replace(term, OMIT_MARK);
                count += n;
            }
        }
        boolean wholeLine = count > 0 && line.number > 1 && value.replace(OMIT_MARK, "").isBlank();
        return new Omission(value, count, wholeLine);
    }

    private static int occurrences(String text, String term) {
        int n = 0;
        for (int at = text.indexOf(term); at >= 0; at = text.indexOf(term, at + term.length())) {
            n++;
        }
        return n;
    }

    private static boolean inRanges(int line, List<int[]> ranges) {
        if (ranges == null) {
            return false;
        }
        for (int[] range : ranges) {
            if (range != null && range.length >= 2 && line >= range[0] && line <= range[1]) {
                return true;
            }
        }
        return false;
    }

    private static String maskTargetHost(String target, String mask) {
        Matcher matcher = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*://)(?:\\[[^]]+]|[^:/]+)(:\\d+)?$").matcher(target);
        return matcher.matches() ? matcher.group(1) + mask + (matcher.group(2) == null ? "" : matcher.group(2)) : target;
    }

    private static String asciiMask(String value) {
        String source = value == null ? "[REDACTED]" : value;
        StringBuilder result = new StringBuilder(source.length());
        for (int i = 0; i < source.length(); i++) {
            char valueChar = source.charAt(i);
            result.append(valueChar <= 0x7f ? valueChar : '*');
        }
        return result.toString();
    }

    private static String headerName(String line) {
        int colon = line.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String name = line.substring(0, colon).trim();
        return name.isEmpty() ? null : name;
    }

    private static int headerSeparator(List<Line> lines) {
        for (Line line : lines) {
            if (line.number > 1 && line.content.isEmpty()) {
                return line.number;
            }
        }
        return lines.size() + 1;
    }

    private static List<Line> splitLines(String text) {
        List<Line> result = new ArrayList<>();
        int start = 0;
        int number = 1;
        while (start < text.length()) {
            int newline = text.indexOf('\n', start);
            if (newline < 0) {
                result.add(new Line(text.substring(start), "", number));
                break;
            }
            boolean crlf = newline > start && text.charAt(newline - 1) == '\r';
            int contentEnd = crlf ? newline - 1 : newline;
            result.add(new Line(text.substring(start, contentEnd), crlf ? "\r\n" : "\n", number++));
            start = newline + 1;
        }
        return result;
    }

    private static String join(List<OutputLine> lines) {
        StringBuilder result = new StringBuilder();
        for (OutputLine line : lines) {
            result.append(line.content).append(line.ending);
        }
        return result.toString();
    }

    private record Line(String content, String ending, int number) {
    }

    private record OutputLine(String content, String ending, boolean body) {
    }

    private record Replacement(String text, int count) {
    }

    private record Omission(String text, int count, boolean wholeLine) {
    }

    private static final class RegexState {
        private final Pattern pattern;
        private long remainingNanos = REGEX_BUDGET_NANOS;
        private boolean timedOut;

        private RegexState(Pattern pattern) {
            this.pattern = pattern;
        }
    }

    private static final class DeadlineSequence implements CharSequence {
        private final String value;
        private final long deadline;

        private DeadlineSequence(String value, long deadline) {
            this.value = value;
            this.deadline = deadline;
        }

        @Override
        public int length() {
            return value.length();
        }

        @Override
        public char charAt(int index) {
            if (System.nanoTime() > deadline) {
                throw new RegexTimeout();
            }
            return value.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new DeadlineSequence(value.substring(start, end), deadline);
        }
    }

    private static final class RegexTimeout extends RuntimeException {
    }
}
