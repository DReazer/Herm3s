package dev.herm3s.unicode;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.core.Range;
import burp.api.montoya.core.ToolType;
import burp.api.montoya.http.message.HttpRequestResponse;
import burp.api.montoya.http.message.requests.HttpRequest;
import burp.api.montoya.ui.Selection;
import burp.api.montoya.ui.editor.RawEditor;
import burp.api.montoya.ui.editor.extension.EditorCreationContext;
import burp.api.montoya.ui.editor.extension.EditorMode;
import burp.api.montoya.ui.editor.extension.ExtensionProvidedHttpRequestEditor;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.function.Function;

import static burp.api.montoya.core.ByteArray.byteArray;
import static burp.api.montoya.http.message.requests.HttpRequest.httpRequest;

final class UnicodeRequestEditor implements ExtensionProvidedHttpRequestEditor {
    private static final int HISTORY_LIMIT = 30;

    private final RawEditor editor;
    private final JPanel root;
    private final JLabel status;
    private final JLabel details;
    private final Deque<byte[]> undo = new ArrayDeque<>();
    private final boolean editable;
    private final boolean repeaterEditor;

    private HttpRequest sourceRequest;
    private byte[] original = new byte[0];
    private boolean transformed;

    UnicodeRequestEditor(MontoyaApi api, EditorCreationContext context) {
        editable = context.editorMode() != EditorMode.READ_ONLY;
        repeaterEditor = context.toolSource().isFromTool(ToolType.REPEATER);
        editor = api.userInterface().createRawEditor();
        editor.setEditable(editable);

        root = new JPanel(new BorderLayout());
        status = new JLabel("Select request characters, then apply a Unicode transformation below.", SwingConstants.LEADING);
        details = new JLabel(" ", SwingConstants.LEADING);

        JTabbedPane operations = new JTabbedPane();
        operations.addTab("Confusables", confusablesPanel());
        operations.addTab("Case", casingPanel());
        operations.addTab("Combining Marks", diacriticsPanel());
        operations.addTab("Overlong", overlongPanel());
        operations.addTab("Truncation", truncationPanel());
        operations.addTab("Byte Encoding", byteEncodingPanel());

        JPanel controls = new JPanel(new BorderLayout(8, 6));
        controls.setBorder(BorderFactory.createEmptyBorder(4, 6, 6, 6));
        controls.add(operations, BorderLayout.CENTER);
        controls.add(buildStatusPanel(), BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editor.uiComponent(), controls);
        split.setResizeWeight(0.72);
        split.setDividerSize(5);
        split.setBorder(null);
        root.add(split, BorderLayout.CENTER);
        api.userInterface().applyThemeToComponent(root);
    }

    @Override
    public HttpRequest getRequest() {
        if (sourceRequest == null) return null;
        return httpRequest(sourceRequest.httpService(), editor.getContents());
    }

    @Override
    public void setRequestResponse(HttpRequestResponse requestResponse) {
        sourceRequest = requestResponse == null ? null : requestResponse.request();
        original = sourceRequest == null ? new byte[0] : sourceRequest.toByteArray().getBytes();
        undo.clear();
        transformed = false;
        editor.setContents(byteArray(original));
        status.setText(editable
                ? "Select request characters, then apply a Unicode transformation below."
                : "This message editor is read-only. Unicode transformations are disabled.");
        details.setText(" ");
    }

    @Override
    public boolean isEnabledFor(HttpRequestResponse requestResponse) {
        return repeaterEditor && requestResponse != null && requestResponse.request() != null;
    }

    @Override
    public String caption() {
        return "Unicode";
    }

    @Override
    public Component uiComponent() {
        return root;
    }

    @Override
    public Selection selectedData() {
        return editor.selection().orElse(null);
    }

    @Override
    public boolean isModified() {
        return transformed || editor.isModified();
    }

    private JPanel confusablesPanel() {
        JPanel panel = buttonGrid(4);
        add(panel, "ASCII -> Fullwidth", "Windows best-fit and NFKC commonly fold these characters back to ASCII", UnicodeTransform::toFullwidth);
        add(panel, "Lookalike characters", "Replace characters with Greek, Cyrillic, or Roman numeral lookalikes", UnicodeTransform::toConfusables);
        add(panel, "Domain -> Punycode", "Apply IDNA ASCII conversion to the selected domain label", UnicodeTransform::toPunycode);
        add(panel, "Punycode -> Unicode", "Convert an xn-- label back to Unicode", UnicodeTransform::fromPunycode);
        return wrap(panel, "Test visually similar strings with different code points, IDNA conversion, and Windows best-fit conversion chains. Transformations are deterministic for reproducible requests.");
    }

    private JPanel casingPanel() {
        JPanel panel = buttonGrid(5);
        add(panel, "Uppercase", "Locale-independent Unicode uppercase mapping", UnicodeTransform::upper);
        add(panel, "Lowercase", "Locale-independent Unicode lowercase mapping", UnicodeTransform::lower);
        add(panel, "Title Case", "Apply title case on word boundaries", UnicodeTransform::title);
        add(panel, "Swap Case", "Invert the case of each Unicode code point", UnicodeTransform::swapCase);
        add(panel, "Approx. Case Fold", "Uppercase, lowercase, then NFKC for case-insensitive comparison testing", UnicodeTransform::caseFoldApproximation);
        return wrap(panel, "Test Unicode case-mapping length changes and differences between database case-insensitive collations and application-level comparisons.");
    }

    private JPanel diacriticsPanel() {
        JPanel panel = buttonGrid(6);
        add(panel, "+ Acute U+0301", "Append a Combining Acute Accent after each code point", data -> UnicodeTransform.addCombiningMark(data, 0x0301));
        add(panel, "+ Tilde U+0303", "Append a Combining Tilde after each code point", data -> UnicodeTransform.addCombiningMark(data, 0x0303));
        add(panel, "+ Macron U+0304", "Append a Combining Macron after each code point", data -> UnicodeTransform.addCombiningMark(data, 0x0304));
        add(panel, "+ Strike U+0336", "Append a Combining Long Stroke Overlay after each code point", data -> UnicodeTransform.addCombiningMark(data, 0x0336));
        add(panel, "+ Circle U+20DD", "Append a Combining Enclosing Circle after each code point", data -> UnicodeTransform.addCombiningMark(data, 0x20dd));
        add(panel, "Remove Marks", "Apply NFD, then remove all three combining-mark categories", UnicodeTransform::stripCombiningMarks);
        return wrap(panel, "Combining marks may be ignored by collations and can give visually identical strings different byte sequences.");
    }

    private JPanel overlongPanel() {
        JPanel panel = buttonGrid(6);
        add(panel, "2-byte Overlong (raw)", "Generate invalid Overlong UTF-8 that legacy decoders may accept", data -> UnicodeTransform.overlongRaw(data, 2));
        add(panel, "3-byte Overlong (raw)", "Generate a three-byte Overlong UTF-8 sequence", data -> UnicodeTransform.overlongRaw(data, 3));
        add(panel, "4-byte Overlong (raw)", "Generate a four-byte Overlong UTF-8 sequence", data -> UnicodeTransform.overlongRaw(data, 4));
        add(panel, "2-byte Overlong (%XX)", "Generate a percent-encoded sequence such as %C0%AF", data -> UnicodeTransform.overlongPercent(data, 2));
        add(panel, "3-byte Overlong (%XX)", "Generate a percent-encoded three-byte Overlong sequence", data -> UnicodeTransform.overlongPercent(data, 3));
        add(panel, "4-byte Overlong (%XX)", "Generate a percent-encoded four-byte Overlong sequence", data -> UnicodeTransform.overlongPercent(data, 4));
        return wrap(panel, "Generate 2/3/4-byte Overlong UTF-8. Raw mode writes invalid bytes directly; %XX mode is useful for URLs, parameters, and multi-stage decoding chains.");
    }

    private JPanel truncationPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        JPanel eightBit = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 4));
        eightBit.setBorder(BorderFactory.createTitledBorder("8-bit Truncation Payload"));
        JComboBox<String> eightBitOffset = new JComboBox<>(new String[] {"+0100", "+0200", "+FF00"});
        eightBitOffset.setToolTipText("Select the hexadecimal code-point offset to add");
        eightBitOffset.setEnabled(editable);
        JButton generateEightBit = new JButton("Generate Payload");
        generateEightBit.setToolTipText("Raise the selected code points while preserving their low 8 bits");
        generateEightBit.setEnabled(editable);
        generateEightBit.addActionListener(event -> {
            int[] pages = {0x01, 0x02, 0xff};
            int page = pages[eightBitOffset.getSelectedIndex()];
            String offset = (String) eightBitOffset.getSelectedItem();
            apply("8-bit truncation payload " + offset,
                    data -> UnicodeTransform.liftFor8BitTruncation(data, page));
        });
        eightBit.add(new JLabel("Offset"));
        eightBit.add(eightBitOffset);
        eightBit.add(generateEightBit);

        JPanel sixteenBit = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 4));
        sixteenBit.setBorder(BorderFactory.createTitledBorder("16-bit Overflow Payload"));
        JComboBox<String> sixteenBitOffset = new JComboBox<>(new String[] {"+10000", "+100000"});
        sixteenBitOffset.setToolTipText("Select the hexadecimal Unicode plane offset to add");
        sixteenBitOffset.setEnabled(editable);
        JButton generateSixteenBit = new JButton("Generate Payload");
        generateSixteenBit.setToolTipText("Raise the selected code points while preserving their low 16 bits");
        generateSixteenBit.setEnabled(editable);
        generateSixteenBit.addActionListener(event -> {
            int[] planes = {0x01, 0x10};
            int plane = planes[sixteenBitOffset.getSelectedIndex()];
            String offset = (String) sixteenBitOffset.getSelectedItem();
            apply("16-bit Overflow " + offset,
                    data -> UnicodeTransform.liftFor16BitOverflow(data, plane));
        });
        sixteenBit.add(new JLabel("Offset"));
        sixteenBit.add(sixteenBitOffset);
        sixteenBit.add(generateSixteenBit);

        JPanel validation = buttonGrid(2);
        validation.setBorder(BorderFactory.createTitledBorder("Local Verification"));
        add(validation, "Verify 8-bit Truncation", "Keep only the low 8 bits of each Unicode code point", UnicodeTransform::truncateLowByte);
        add(validation, "Verify 16-bit Truncation", "Keep only the low 16 bits of each Unicode code point", UnicodeTransform::truncateLow16ToUtf8);

        panel.add(eightBit);
        panel.add(sixteenBit);
        panel.add(validation);
        return wrap(panel, "Select a hexadecimal offset and generate a payload. To confirm the fallback result, select the generated characters and use the matching local verification button.");
    }

    private JPanel byteEncodingPanel() {
        JPanel panel = buttonGrid(4);
        add(panel, "UTF-8 Percent Encode", "Write each selected raw byte as %XX", UnicodeTransform::percentEncodeUtf8);
        add(panel, "UTF-16LE Raw Bytes", "Re-encode a valid UTF-8 selection as UTF-16LE", UnicodeTransform::utf16Le);
        add(panel, "UTF-16BE Raw Bytes", "Re-encode a valid UTF-8 selection as UTF-16BE", UnicodeTransform::utf16Be);
        add(panel, "Insert NUL", "Append a 0x00 byte after every selected raw byte", UnicodeTransform::insertNulls);
        return wrap(panel, "Raw-byte encoding operations unrelated to Overlong and Truncation are grouped here. These operations may produce non-text or invalid UTF-8 bytes.");
    }

    private JPanel buildStatusPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        JButton inspect = new JButton("Inspect Code Points");
        inspect.addActionListener(event -> inspectSelection());
        inspect.setEnabled(editable);
        JButton undoButton = new JButton("Undo Transformation");
        undoButton.addActionListener(event -> undo());
        undoButton.setEnabled(editable);
        JButton reset = new JButton("Reset Request");
        reset.addActionListener(event -> reset());
        reset.setEnabled(editable);
        actions.add(inspect);
        actions.add(undoButton);
        actions.add(reset);
        actions.add(Box.createHorizontalStrut(8));
        actions.add(status);

        details.setBorder(BorderFactory.createEmptyBorder(3, 5, 0, 5));
        panel.add(actions);
        panel.add(details);
        return panel;
    }

    private void add(JPanel panel, String label, String tooltip, Function<byte[], byte[]> transform) {
        JButton button = new JButton(label);
        button.setToolTipText(tooltip);
        button.setEnabled(editable);
        button.addActionListener(event -> apply(label, transform));
        panel.add(button);
    }

    private void apply(String name, Function<byte[], byte[]> transform) {
        editor.selection().ifPresentOrElse(selection -> {
            byte[] current = editor.getContents().getBytes();
            Range range = selection.offsets();
            int start = range.startIndexInclusive();
            int end = range.endIndexExclusive();
            if (start < 0 || end <= start || end > current.length) {
                fail("The selection is invalid. Select complete characters and try again.");
                return;
            }
            byte[] selected = Arrays.copyOfRange(current, start, end);
            try {
                byte[] replacement = transform.apply(selected);
                remember(current);
                byte[] updated = replace(current, start, end, replacement);
                editor.setContents(byteArray(updated));
                editor.setCaretPosition(Math.min(start + replacement.length, updated.length));
                transformed = true;
                status.setText(name + ": " + selected.length + " bytes -> " + replacement.length
                        + " bytes. Switch to Pretty or Hex to inspect the synchronized result.");
                showDescription(replacement);
            } catch (RuntimeException error) {
                fail(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
            }
        }, () -> fail("Select at least one character or byte in the request above."));
    }

    private void inspectSelection() {
        editor.selection().ifPresentOrElse(selection -> {
            try {
                byte[] selected = selection.contents().getBytes();
                status.setText("Selection length: " + selected.length + " bytes");
                showDescription(selected);
            } catch (RuntimeException error) {
                fail(error.getMessage());
            }
        }, () -> fail("Select at least one character or byte in the request above."));
    }

    private void showDescription(byte[] data) {
        try {
            details.setText("Code points: " + UnicodeTransform.describe(data));
        } catch (IllegalArgumentException invalidUtf8) {
            details.setText("Raw bytes: " + hex(data, 48)
                    + " (non-canonical UTF-8; expected for this security test input)");
        }
    }

    private void undo() {
        if (undo.isEmpty()) {
            fail("There is no Unicode transformation to undo. Burp handles manually typed content.");
            return;
        }
        byte[] previous = undo.removeLast();
        editor.setContents(byteArray(previous));
        transformed = !Arrays.equals(previous, original);
        status.setText("Undid the previous Unicode transformation.");
        details.setText(" ");
    }

    private void reset() {
        remember(editor.getContents().getBytes());
        editor.setContents(byteArray(original));
        editor.setCaretPosition(0);
        transformed = false;
        status.setText("Restored the request as it was originally loaded.");
        details.setText(" ");
    }

    private void remember(byte[] contents) {
        if (undo.size() == HISTORY_LIMIT) undo.removeFirst();
        undo.addLast(contents.clone());
    }

    private void fail(String message) {
        status.setText("Unable to apply transformation: " + message);
    }

    private static JPanel buttonGrid(int expected) {
        int columns = expected <= 5 ? expected : 5;
        int rows = (expected + columns - 1) / columns;
        return new JPanel(new GridLayout(rows, columns, 6, 6));
    }

    private static JPanel wrap(JPanel buttons, String explanation) {
        JPanel result = new JPanel(new BorderLayout(6, 6));
        JTextArea text = new JTextArea(explanation);
        text.setEditable(false);
        text.setOpaque(false);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setRows(2);
        text.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        result.add(buttons, BorderLayout.NORTH);
        result.add(new JScrollPane(text,
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER), BorderLayout.CENTER);
        return result;
    }

    private static byte[] replace(byte[] source, int start, int end, byte[] replacement) {
        ByteArrayOutputStream output = new ByteArrayOutputStream(source.length - (end - start) + replacement.length);
        output.write(source, 0, start);
        output.writeBytes(replacement);
        output.write(source, end, source.length - end);
        return output.toByteArray();
    }

    private static String hex(byte[] data, int max) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < Math.min(data.length, max); i++) {
            if (i > 0) result.append(' ');
            result.append(String.format("%02X", data[i] & 0xff));
        }
        if (data.length > max) result.append(" ...");
        return result.toString();
    }
}
