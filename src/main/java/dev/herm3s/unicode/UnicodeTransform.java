package dev.herm3s.unicode;

import java.io.ByteArrayOutputStream;
import java.net.IDN;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;

/** Pure Unicode/byte transformations, kept independent from Burp for unit testing. */
public final class UnicodeTransform {
    private static final Map<Integer, String> CONFUSABLES = confusables();

    private UnicodeTransform() {
    }

    public static byte[] normalize(byte[] input, Normalizer.Form form) {
        return utf8(input, text -> Normalizer.normalize(text, form));
    }

    public static byte[] upper(byte[] input) {
        return utf8(input, text -> text.toUpperCase(Locale.ROOT));
    }

    public static byte[] lower(byte[] input) {
        return utf8(input, text -> text.toLowerCase(Locale.ROOT));
    }

    public static byte[] title(byte[] input) {
        return utf8(input, UnicodeTransform::titleCase);
    }

    public static byte[] swapCase(byte[] input) {
        return utf8(input, text -> mapCodePoints(text, cp -> {
            if (Character.isUpperCase(cp)) {
                return new String(Character.toChars(Character.toLowerCase(cp)));
            }
            if (Character.isLowerCase(cp)) {
                return new String(Character.toChars(Character.toUpperCase(cp)));
            }
            return new String(Character.toChars(cp));
        }));
    }

    public static byte[] caseFoldApproximation(byte[] input) {
        return utf8(input, text -> Normalizer.normalize(text.toUpperCase(Locale.ROOT)
                .toLowerCase(Locale.ROOT), Normalizer.Form.NFKC));
    }

    public static byte[] toFullwidth(byte[] input) {
        return utf8(input, text -> mapCodePoints(text, cp -> {
            if (cp == 0x20) return "\u3000";
            if (cp >= 0x21 && cp <= 0x7e) return new String(Character.toChars(cp + 0xfee0));
            return new String(Character.toChars(cp));
        }));
    }

    public static byte[] toConfusables(byte[] input) {
        return utf8(input, text -> mapCodePoints(text,
                cp -> CONFUSABLES.getOrDefault(cp, new String(Character.toChars(cp)))));
    }

    public static byte[] addCombiningMark(byte[] input, int mark) {
        return utf8(input, text -> mapCodePoints(text, cp ->
                new String(Character.toChars(cp)) + new String(Character.toChars(mark))));
    }

    public static byte[] stripCombiningMarks(byte[] input) {
        return utf8(input, text -> Normalizer.normalize(text, Normalizer.Form.NFD)
                .codePoints()
                .filter(cp -> {
                    int type = Character.getType(cp);
                    return type != Character.NON_SPACING_MARK
                            && type != Character.COMBINING_SPACING_MARK
                            && type != Character.ENCLOSING_MARK;
                })
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString());
    }

    public static byte[] toPunycode(byte[] input) {
        return utf8(input, text -> IDN.toASCII(text, IDN.ALLOW_UNASSIGNED));
    }

    public static byte[] fromPunycode(byte[] input) {
        return utf8(input, IDN::toUnicode);
    }

    public static byte[] utf16Le(byte[] input) {
        return decodeUtf8(input).getBytes(StandardCharsets.UTF_16LE);
    }

    public static byte[] utf16Be(byte[] input) {
        return decodeUtf8(input).getBytes(StandardCharsets.UTF_16BE);
    }

    public static byte[] truncateLowByte(byte[] input) {
        String text = decodeUtf8(input);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        text.codePoints().forEach(cp -> out.write(cp & 0xff));
        return out.toByteArray();
    }

    public static byte[] truncateHighByte(byte[] input) {
        String text = decodeUtf8(input);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        text.codePoints().forEach(cp -> out.write((cp >>> 8) & 0xff));
        return out.toByteArray();
    }

    /**
     * Lift each selected code point by a multiple of 256. A vulnerable conversion
     * to an unsigned 8-bit value will discard the added page and recover the
     * original byte. Example: '/' U+002F + 0x0100 = U+012F, then & 0xFF = '/'.
     */
    public static byte[] liftFor8BitTruncation(byte[] input, int page) {
        if (page < 1 || page > 0x10ff) {
            throw new IllegalArgumentException("The 8-bit truncation page must be between 0x01 and 0x10FF.");
        }
        return liftForTruncation(input, 0xff, page << 8, "8-bit");
    }

    /**
     * Lift each selected code point by a Unicode plane (0x10000). A vulnerable
     * conversion to 16 bits will overflow back to the original BMP value.
     */
    public static byte[] liftFor16BitOverflow(byte[] input, int plane) {
        if (plane < 1 || plane > 0x10) {
            throw new IllegalArgumentException("The Unicode plane must be between 1 and 16.");
        }
        return liftForTruncation(input, 0xffff, plane << 16, "16-bit");
    }

    /** Simulate a vulnerable numeric cast to 16 bits, then encode the result as UTF-8. */
    public static byte[] truncateLow16ToUtf8(byte[] input) {
        String text = decodeUtf8(input);
        StringBuilder result = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            int truncated = cp & 0xffff;
            if (truncated >= 0xd800 && truncated <= 0xdfff) {
                throw new IllegalArgumentException("The 16-bit truncation result is a surrogate and cannot be encoded as a standalone Unicode character.");
            }
            result.appendCodePoint(truncated);
        });
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] overlongRaw(byte[] input, int width) {
        if (width < 2 || width > 4) throw new IllegalArgumentException("Width must be 2, 3, or 4");
        String text = decodeUtf8(input);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        text.codePoints().forEach(cp -> writeOverlong(out, cp, width));
        return out.toByteArray();
    }

    public static byte[] overlongPercent(byte[] input, int width) {
        byte[] encoded = overlongRaw(input, width);
        StringBuilder result = new StringBuilder(encoded.length * 3);
        for (byte value : encoded) {
            result.append('%').append(String.format(Locale.ROOT, "%02X", value & 0xff));
        }
        return result.toString().getBytes(StandardCharsets.US_ASCII);
    }

    public static byte[] percentEncodeUtf8(byte[] input) {
        StringBuilder result = new StringBuilder(input.length * 3);
        for (byte value : input) {
            result.append('%').append(String.format(Locale.ROOT, "%02X", value & 0xff));
        }
        return result.toString().getBytes(StandardCharsets.US_ASCII);
    }

    public static byte[] insertNulls(byte[] input) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(input.length * 2);
        for (byte b : input) {
            out.write(b);
            out.write(0);
        }
        return out.toByteArray();
    }

    public static String describe(byte[] input) {
        String text = decodeUtf8(input);
        StringBuilder result = new StringBuilder();
        text.codePoints().limit(16).forEach(cp -> {
            if (!result.isEmpty()) result.append("  ");
            result.append(String.format(Locale.ROOT, "U+%04X", cp));
            String name = Character.getName(cp);
            if (name != null) result.append(' ').append(name);
        });
        if (text.codePointCount(0, text.length()) > 16) result.append("  ...");
        return result.toString();
    }

    private static byte[] utf8(byte[] input, UnaryOperator<String> transform) {
        return transform.apply(decodeUtf8(input)).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] liftForTruncation(byte[] input, int sourceMask, int increment, String mode) {
        String text = decodeUtf8(input);
        StringBuilder result = new StringBuilder(text.length() * 2);
        text.codePoints().forEach(cp -> {
            if (cp > sourceMask) {
                throw new IllegalArgumentException(mode + " overflow payloads require source code points at or below U+"
                        + String.format(Locale.ROOT, "%04X", sourceMask) + ".");
            }
            int lifted = cp + increment;
            if (lifted > Character.MAX_CODE_POINT) {
                throw new IllegalArgumentException("The generated code point exceeds U+10FFFF. Select a lower overflow page.");
            }
            if (lifted >= 0xd800 && lifted <= 0xdfff) {
                throw new IllegalArgumentException("The generated code point is a UTF-16 surrogate. Select a different overflow page.");
            }
            result.appendCodePoint(lifted);
        });
        return result.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String decodeUtf8(byte[] input) {
        try {
            CharBuffer decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(input));
            return decoded.toString();
        } catch (CharacterCodingException error) {
            throw new IllegalArgumentException("The selection is not valid UTF-8. Use a raw-byte transformation or select complete characters.", error);
        }
    }

    private static String titleCase(String value) {
        StringBuilder result = new StringBuilder(value.length());
        boolean startWord = true;
        for (int offset = 0; offset < value.length();) {
            int cp = value.codePointAt(offset);
            if (Character.isLetterOrDigit(cp)) {
                result.appendCodePoint(startWord ? Character.toTitleCase(cp) : Character.toLowerCase(cp));
                startWord = false;
            } else {
                result.appendCodePoint(cp);
                startWord = true;
            }
            offset += Character.charCount(cp);
        }
        return result.toString();
    }

    private static String mapCodePoints(String value, java.util.function.IntFunction<String> mapper) {
        StringBuilder result = new StringBuilder(value.length());
        value.codePoints().forEach(cp -> result.append(mapper.apply(cp)));
        return result.toString();
    }

    private static void writeOverlong(ByteArrayOutputStream out, int cp, int width) {
        int max = switch (width) {
            case 2 -> 0x7ff;
            case 3 -> 0xffff;
            case 4 -> 0x1fffff;
            default -> throw new IllegalArgumentException();
        };
        if (cp > max) {
            byte[] regular = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8);
            out.writeBytes(regular);
            return;
        }
        int[] bytes = new int[width];
        int value = cp;
        for (int i = width - 1; i > 0; i--) {
            bytes[i] = 0x80 | (value & 0x3f);
            value >>>= 6;
        }
        bytes[0] = switch (width) {
            case 2 -> 0xc0 | value;
            case 3 -> 0xe0 | value;
            case 4 -> 0xf0 | value;
            default -> throw new IllegalArgumentException();
        };
        for (int b : bytes) out.write(b);
    }

    private static Map<Integer, String> confusables() {
        Map<Integer, String> map = new LinkedHashMap<>();
        String latin = "ABCEHKMOPTXYabcehkmopstxyij";
        String lookalike = "\u0391\u0392\u03F9\u0395\u0397\u039A\u039C\u039F\u03A1\u03A4\u03A7\u03A5"
                + "\u0430\u0432\u0441\u0435\u04BB\u043A\u043C\u043E\u0440\u0455\u0442\u0445\u0443\u0456\u0458";
        int[] source = latin.codePoints().toArray();
        int[] target = lookalike.codePoints().toArray();
        for (int i = 0; i < Math.min(source.length, target.length); i++) {
            map.put(source[i], new String(Character.toChars(target[i])));
        }
        map.put((int) 'l', "\u217C");
        map.put((int) '1', "\uFF11");
        map.put((int) '0', "\uFF10");
        return Map.copyOf(map);
    }
}
