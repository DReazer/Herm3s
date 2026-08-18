package dev.herm3s.unicode;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnicodeTransformTest {
    @Test
    void canonicalDecompositionAndCompositionRoundTrip() {
        byte[] composed = "é".getBytes(StandardCharsets.UTF_8);
        byte[] decomposed = UnicodeTransform.normalize(composed, Normalizer.Form.NFD);

        assertEquals("e\u0301", text(decomposed));
        assertEquals("é", text(UnicodeTransform.normalize(decomposed, Normalizer.Form.NFC)));
    }

    @Test
    void compatibilityNormalizationCollapsesFullwidthText() {
        byte[] fullwidth = UnicodeTransform.toFullwidth(bytes("admin-1"));

        assertEquals("ａｄｍｉｎ－１", text(fullwidth));
        assertEquals("admin-1", text(UnicodeTransform.normalize(fullwidth, Normalizer.Form.NFKC)));
    }

    @Test
    void confusableSubstitutionChangesCodePointsButLooksSimilar() {
        String transformed = text(UnicodeTransform.toConfusables(bytes("paypal")));

        assertEquals("раураⅼ", transformed);
        assertTrue(transformed.codePoints().anyMatch(cp -> cp > 0x7f));
    }

    @Test
    void combiningMarksCanBeAddedAndRemoved() {
        byte[] marked = UnicodeTransform.addCombiningMark(bytes("a"), 0x0303);

        assertEquals("a\u0303", text(marked));
        assertEquals("a", text(UnicodeTransform.stripCombiningMarks(marked)));
    }

    @Test
    void casingUsesLocaleIndependentUnicodeRules() {
        assertEquals("STRASSE", text(UnicodeTransform.upper(bytes("Straße"))));
        assertEquals("hELLO", text(UnicodeTransform.swapCase(bytes("Hello"))));
        assertEquals("Hello World", text(UnicodeTransform.title(bytes("hELLO wORLD"))));
    }

    @Test
    void encodesAsciiSlashAsTwoByteOverlongSequence() {
        assertArrayEquals(new byte[] {(byte) 0xc0, (byte) 0xaf},
                UnicodeTransform.overlongRaw(bytes("/"), 2));
        assertEquals("%C0%AF", text(UnicodeTransform.overlongPercent(bytes("/"), 2)));
    }

    @Test
    void encodesAsciiSlashAsThreeAndFourByteOverlongSequences() {
        assertArrayEquals(new byte[] {(byte) 0xe0, (byte) 0x80, (byte) 0xaf},
                UnicodeTransform.overlongRaw(bytes("/"), 3));
        assertArrayEquals(new byte[] {(byte) 0xf0, (byte) 0x80, (byte) 0x80, (byte) 0xaf},
                UnicodeTransform.overlongRaw(bytes("/"), 4));
    }

    @Test
    void rawByteOperationsAreExact() {
        assertArrayEquals(new byte[] {'A', 0, 'B', 0}, UnicodeTransform.insertNulls(bytes("AB")));
        assertEquals("%E4%B8%AD", text(UnicodeTransform.percentEncodeUtf8(bytes("中"))));
        assertArrayEquals(new byte[] {0x0d}, UnicodeTransform.truncateLowByte(bytes("－")));
        assertArrayEquals(new byte[] {(byte) 0xff}, UnicodeTransform.truncateHighByte(bytes("－")));
    }

    @Test
    void utf16ByteOrderIsExplicit() {
        assertArrayEquals(new byte[] {0x41, 0x00}, UnicodeTransform.utf16Le(bytes("A")));
        assertArrayEquals(new byte[] {0x00, 0x41}, UnicodeTransform.utf16Be(bytes("A")));
    }

    @Test
    void createsEightBitTruncationPayloadsInHigherCodePointPages() {
        byte[] pageOne = UnicodeTransform.liftFor8BitTruncation(bytes("/<"), 0x01);
        byte[] pageTwo = UnicodeTransform.liftFor8BitTruncation(bytes("/<"), 0x02);

        assertEquals("\u012f\u013c", text(pageOne));
        assertEquals("\u022f\u023c", text(pageTwo));
        assertArrayEquals(bytes("/<"), UnicodeTransform.truncateLowByte(pageOne));
        assertArrayEquals(bytes("/<"), UnicodeTransform.truncateLowByte(pageTwo));
    }

    @Test
    void createsAndSimulatesSixteenBitUnicodeOverflowPayloads() {
        byte[] planeOne = UnicodeTransform.liftFor16BitOverflow(bytes("/<"), 0x01);
        byte[] planeSixteen = UnicodeTransform.liftFor16BitOverflow(bytes("/<"), 0x10);

        assertEquals(0x1002f, text(planeOne).codePointAt(0));
        assertEquals(0x10002f, text(planeSixteen).codePointAt(0));
        assertEquals("/<", text(UnicodeTransform.truncateLow16ToUtf8(planeOne)));
        assertEquals("/<", text(UnicodeTransform.truncateLow16ToUtf8(planeSixteen)));
    }

    @Test
    void rejectsOutOfRangeTruncationInputsAndPages() {
        assertThrows(IllegalArgumentException.class,
                () -> UnicodeTransform.liftFor8BitTruncation(bytes("中"), 1));
        assertThrows(IllegalArgumentException.class,
                () -> UnicodeTransform.liftFor16BitOverflow(bytes("A"), 17));
    }

    @Test
    void invalidUtf8IsRejectedByCharacterTransformations() {
        assertThrows(IllegalArgumentException.class,
                () -> UnicodeTransform.upper(new byte[] {(byte) 0xc0, (byte) 0xaf}));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] value) {
        return new String(value, StandardCharsets.UTF_8);
    }
}
