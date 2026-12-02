package dev.atui.render;

import dev.atui.pack.FontAtlasBuilder;
import dev.atui.pack.VectorIconBaker;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses rich UI strings supporting Adventure MiniMessage color & gradient tags
 * (e.g. {@code <gradient:#38bdf8:#c084fc>Title</gradient>}, {@code <red>18</red><gray>/20</gray>})
 * together with inline HiDPI vector icon shortcodes ({@code :heart:}, {@code :coin:}, {@code :crown:}, etc.).
 */
public final class RichTextParser {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final Pattern ICON_SHORTCODE = Pattern.compile(":([a-z0-9_]{2,16}):");

    public record StyledRun(String text, TextColor color, boolean bold, boolean isIcon) {}

    private RichTextParser() {}

    /**
     * Replaces recognized {@code :icon:} shortcodes with their Private Use Area codepoints.
     */
    public static String expandIconShortcodes(String input) {
        if (input == null || input.isEmpty() || !input.contains(":")) {
            return input == null ? "" : input;
        }
        Matcher m = ICON_SHORTCODE.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        while (m.find()) {
            Character ch = VectorIconBaker.codepointOf(m.group(1));
            if (ch != null) {
                m.appendReplacement(sb, String.valueOf(ch));
            } else {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Parses a resolved text string into flat styled runs filtered against {@code supportedChars}.
     * Icons are isolated into white-colored non-bold runs so Minecraft renders their true full-color texture.
     */
    public static List<StyledRun> parse(
            String rawText,
            TextColor defaultColor,
            boolean defaultBold,
            Set<Character> supportedChars
    ) {
        if (rawText == null || rawText.isEmpty()) {
            return List.of();
        }
        String expanded = expandIconShortcodes(rawText);
        List<StyledRun> runs = new ArrayList<>();

        if (expanded.indexOf('<') >= 0 && expanded.indexOf('>') > expanded.indexOf('<')) {
            Component comp;
            try {
                comp = MINI.deserialize(expanded);
            } catch (Exception ignored) {
                comp = Component.text(expanded);
            }
            flatten(comp, defaultColor, defaultBold, supportedChars, runs);
        } else {
            appendFilteredRuns(expanded, defaultColor, defaultBold, supportedChars, runs);
        }
        return runs;
    }

    /**
     * Strips MiniMessage markup and converts {@code :icon:} shortcodes into readable plain symbols
     * (used for Bedrock Cumulus forms, ActionBar HUD fallbacks, and tooltip width estimation).
     */
    public static String toPlainDisplay(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String text = raw;
        if (text.indexOf('<') >= 0 && text.indexOf('>') > text.indexOf('<')) {
            try {
                text = PLAIN.serialize(MINI.deserialize(text));
            } catch (Exception ignored) {
                // Keep raw text on malformed markup
            }
        }
        if (text.contains(":")) {
            Matcher m = ICON_SHORTCODE.matcher(text);
            StringBuilder sb = new StringBuilder(text.length());
            while (m.find()) {
                String icon = m.group(1);
                String fallback = switch (icon) {
                    case "heart" -> "♥";
                    case "star", "spark" -> "★";
                    case "crown", "trophy" -> "♛";
                    case "sword" -> "⚔";
                    case "bolt" -> "⚡";
                    case "coin" -> "$";
                    case "shield" -> "🛡";
                    case "compass" -> "◎";
                    case "clock" -> "⌚";
                    case "ping" -> "📶";
                    case "fire" -> "🔥";
                    default -> VectorIconBaker.codepointOf(icon) != null ? "•" : m.group(0);
                };
                m.appendReplacement(sb, Matcher.quoteReplacement(fallback));
            }
            m.appendTail(sb);
            text = sb.toString();
        }
        return text;
    }

    /**
     * Measures exact GUI pixel width of all styled runs for a given {@link FontAtlasBuilder.BakedFontAtlas}.
     */
    public static int measureRuns(List<StyledRun> runs, FontAtlasBuilder.BakedFontAtlas atlas) {
        int total = 0;
        for (StyledRun run : runs) {
            total += atlas.measure(run.text());
            if (run.bold() && !run.isIcon()) {
                String t = run.text();
                for (int i = 0; i < t.length(); i++) {
                    if (t.charAt(i) != ' ') {
                        total++;
                    }
                }
            }
        }
        return total;
    }

    private static void flatten(
            Component comp,
            TextColor inheritedColor,
            boolean inheritedBold,
            Set<Character> supportedChars,
            List<StyledRun> out
    ) {
        TextColor color = comp.color() != null ? comp.color() : inheritedColor;
        TextDecoration.State boldState = comp.decoration(TextDecoration.BOLD);
        boolean bold = switch (boldState) {
            case TRUE -> true;
            case FALSE -> false;
            case NOT_SET -> inheritedBold;
        };

        if (comp instanceof TextComponent tc) {
            String content = tc.content();
            if (!content.isEmpty()) {
                appendFilteredRuns(content, color, bold, supportedChars, out);
            }
        }
        for (Component child : comp.children()) {
            flatten(child, color, bold, supportedChars, out);
        }
    }

    private static void appendFilteredRuns(
            String content,
            TextColor color,
            boolean bold,
            Set<Character> supportedChars,
            List<StyledRun> out
    ) {
        StringBuilder buf = new StringBuilder(content.length());
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (VectorIconBaker.isIconChar(c)) {
                if (!buf.isEmpty()) {
                    out.add(new StyledRun(buf.toString(), color, bold, false));
                    buf.setLength(0);
                }
                out.add(new StyledRun(String.valueOf(c), NamedTextColor.WHITE, false, true));
            } else if (c == ' ' || supportedChars.contains(c)) {
                buf.append(c);
            } else if (c == '\t') {
                buf.append("  ");
            } else {
                buf.append('?');
            }
        }
        if (!buf.isEmpty()) {
            out.add(new StyledRun(buf.toString(), color, bold, false));
        }
    }
}
