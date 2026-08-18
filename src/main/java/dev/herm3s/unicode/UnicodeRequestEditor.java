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
        status = new JLabel("选择请求中的字符，然后在下方应用 Unicode 变换。", SwingConstants.LEADING);
        details = new JLabel(" ", SwingConstants.LEADING);

        JTabbedPane operations = new JTabbedPane();
        operations.addTab("混淆字符", confusablesPanel());
        operations.addTab("大小写", casingPanel());
        operations.addTab("组合附加符", diacriticsPanel());
        operations.addTab("Overlong", overlongPanel());
        operations.addTab("Truncation", truncationPanel());
        operations.addTab("字节编码", byteEncodingPanel());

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
                ? "选择请求中的字符，然后在下方应用 Unicode 变换。"
                : "当前消息编辑器为只读模式。Unicode 变换已禁用。");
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
        add(panel, "ASCII → 全角", "Windows best-fit / NFKC 常折回 ASCII", UnicodeTransform::toFullwidth);
        add(panel, "同形异码字符", "替换为希腊、西里尔或罗马数字同形字", UnicodeTransform::toConfusables);
        add(panel, "域名 → Punycode", "对选中的域名标签执行 IDNA ASCII 转换", UnicodeTransform::toPunycode);
        add(panel, "Punycode → Unicode", "将 xn-- 标签还原为 Unicode", UnicodeTransform::fromPunycode);
        return wrap(panel, "用于测试视觉相同但码点不同、IDNA 与 Windows best-fit 转换链。变换是确定性的，便于复现请求。");
    }

    private JPanel casingPanel() {
        JPanel panel = buttonGrid(5);
        add(panel, "大写", "Locale.ROOT Unicode 大写映射", UnicodeTransform::upper);
        add(panel, "小写", "Locale.ROOT Unicode 小写映射", UnicodeTransform::lower);
        add(panel, "标题大小写", "按单词切换标题大小写", UnicodeTransform::title);
        add(panel, "反转大小写", "逐码点翻转大小写", UnicodeTransform::swapCase);
        add(panel, "近似 Case Fold", "大写→小写→NFKC，用于比较无大小写逻辑", UnicodeTransform::caseFoldApproximation);
        return wrap(panel, "用于测试 Unicode 大小写映射长度变化、数据库 case-insensitive collation 与应用层比较差异。");
    }

    private JPanel diacriticsPanel() {
        JPanel panel = buttonGrid(6);
        add(panel, "+ 急音 U+0301", "在每个码点后添加 Combining Acute Accent", data -> UnicodeTransform.addCombiningMark(data, 0x0301));
        add(panel, "+ 波浪 U+0303", "在每个码点后添加 Combining Tilde", data -> UnicodeTransform.addCombiningMark(data, 0x0303));
        add(panel, "+ 长音 U+0304", "在每个码点后添加 Combining Macron", data -> UnicodeTransform.addCombiningMark(data, 0x0304));
        add(panel, "+ 删除线 U+0336", "在每个码点后添加 Combining Long Stroke Overlay", data -> UnicodeTransform.addCombiningMark(data, 0x0336));
        add(panel, "+ 包围圈 U+20DD", "在每个码点后添加 Combining Enclosing Circle", data -> UnicodeTransform.addCombiningMark(data, 0x20dd));
        add(panel, "移除附加符", "NFD 后移除三类 combining mark", UnicodeTransform::stripCombiningMarks);
        return wrap(panel, "组合附加符可能在排序规则中被忽略，也会让显示相同的字符串拥有不同字节序列。");
    }

    private JPanel overlongPanel() {
        JPanel panel = buttonGrid(6);
        add(panel, "2 字节 Overlong (raw)", "生成非法但历史解码器可能接受的 overlong UTF-8", data -> UnicodeTransform.overlongRaw(data, 2));
        add(panel, "3 字节 Overlong (raw)", "生成三字节 overlong UTF-8", data -> UnicodeTransform.overlongRaw(data, 3));
        add(panel, "4 字节 Overlong (raw)", "生成四字节 overlong UTF-8", data -> UnicodeTransform.overlongRaw(data, 4));
        add(panel, "2 字节 Overlong (%XX)", "生成演讲示例风格的 %C0%AF", data -> UnicodeTransform.overlongPercent(data, 2));
        add(panel, "3 字节 Overlong (%XX)", "百分号编码的三字节 overlong", data -> UnicodeTransform.overlongPercent(data, 3));
        add(panel, "4 字节 Overlong (%XX)", "百分号编码的四字节 overlong", data -> UnicodeTransform.overlongPercent(data, 4));
        return wrap(panel, "专门构造 2/3/4 字节 Overlong UTF-8。raw 形式直接写入非法字节，%XX 形式适合 URL、参数和多次解码链测试。");
    }

    private JPanel truncationPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        JPanel eightBit = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 4));
        eightBit.setBorder(BorderFactory.createTitledBorder("8-bit 截断载荷"));
        JComboBox<String> eightBitOffset = new JComboBox<>(new String[] {"+0100", "+0200", "+FF00"});
        eightBitOffset.setToolTipText("选择要添加的十六进制码点偏移量");
        eightBitOffset.setEnabled(editable);
        JButton generateEightBit = new JButton("生成载荷");
        generateEightBit.setToolTipText("提升选中字符的码点，同时保持低 8 位不变");
        generateEightBit.setEnabled(editable);
        generateEightBit.addActionListener(event -> {
            int[] pages = {0x01, 0x02, 0xff};
            int page = pages[eightBitOffset.getSelectedIndex()];
            String offset = (String) eightBitOffset.getSelectedItem();
            apply("8-bit 截断载荷 " + offset,
                    data -> UnicodeTransform.liftFor8BitTruncation(data, page));
        });
        eightBit.add(new JLabel("偏移量"));
        eightBit.add(eightBitOffset);
        eightBit.add(generateEightBit);

        JPanel sixteenBit = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 4));
        sixteenBit.setBorder(BorderFactory.createTitledBorder("16-bit Overflow 载荷"));
        JComboBox<String> sixteenBitOffset = new JComboBox<>(new String[] {"+10000", "+100000"});
        sixteenBitOffset.setToolTipText("选择要添加的十六进制 Unicode 平面偏移量");
        sixteenBitOffset.setEnabled(editable);
        JButton generateSixteenBit = new JButton("生成载荷");
        generateSixteenBit.setToolTipText("提升选中字符的码点，同时保持低 16 位不变");
        generateSixteenBit.setEnabled(editable);
        generateSixteenBit.addActionListener(event -> {
            int[] planes = {0x01, 0x10};
            int plane = planes[sixteenBitOffset.getSelectedIndex()];
            String offset = (String) sixteenBitOffset.getSelectedItem();
            apply("16-bit Overflow " + offset,
                    data -> UnicodeTransform.liftFor16BitOverflow(data, plane));
        });
        sixteenBit.add(new JLabel("偏移量"));
        sixteenBit.add(sixteenBitOffset);
        sixteenBit.add(generateSixteenBit);

        JPanel validation = buttonGrid(2);
        validation.setBorder(BorderFactory.createTitledBorder("本地验证"));
        add(validation, "验证 8-bit 截断", "仅保留每个 Unicode 码点的低 8 位", UnicodeTransform::truncateLowByte);
        add(validation, "验证 16-bit 截断", "仅保留每个 Unicode 码点的低 16 位", UnicodeTransform::truncateLow16ToUtf8);

        panel.add(eightBit);
        panel.add(sixteenBit);
        panel.add(validation);
        return wrap(panel, "先选择偏移量并生成载荷；如需确认回落结果，再选中生成后的字符并使用对应的本地验证按钮。偏移量均为十六进制。");
    }

    private JPanel byteEncodingPanel() {
        JPanel panel = buttonGrid(4);
        add(panel, "UTF-8 百分号编码", "将选区每个原始字节写成 %XX", UnicodeTransform::percentEncodeUtf8);
        add(panel, "UTF-16 LE 原始字节", "把有效 UTF-8 选区重新编码为 UTF-16LE", UnicodeTransform::utf16Le);
        add(panel, "UTF-16 BE 原始字节", "把有效 UTF-8 选区重新编码为 UTF-16BE", UnicodeTransform::utf16Be);
        add(panel, "插入 NUL", "在每个原始字节后插入 0x00", UnicodeTransform::insertNulls);
        return wrap(panel, "与 Overlong、Truncation 无关的原始字节编码操作集中在这里。这些操作可能产生非文本或非法 UTF-8 字节。");
    }

    private JPanel buildStatusPanel() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        JButton inspect = new JButton("检查选区码点");
        inspect.addActionListener(event -> inspectSelection());
        inspect.setEnabled(editable);
        JButton undoButton = new JButton("撤销变换");
        undoButton.addActionListener(event -> undo());
        undoButton.setEnabled(editable);
        JButton reset = new JButton("恢复原请求");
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
                fail("选区无效，请重新选择完整字符。");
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
                status.setText(name + "：" + selected.length + " 字节 → " + replacement.length + " 字节；切换 Pretty/Hex 即可查看同步结果。");
                showDescription(replacement);
            } catch (RuntimeException error) {
                fail(error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
            }
        }, () -> fail("请先在上方请求中选择至少一个字符或字节。"));
    }

    private void inspectSelection() {
        editor.selection().ifPresentOrElse(selection -> {
            try {
                byte[] selected = selection.contents().getBytes();
                status.setText("选区长度：" + selected.length + " 字节");
                showDescription(selected);
            } catch (RuntimeException error) {
                fail(error.getMessage());
            }
        }, () -> fail("请先在上方请求中选择至少一个字符或字节。"));
    }

    private void showDescription(byte[] data) {
        try {
            details.setText("码点：" + UnicodeTransform.describe(data));
        } catch (IllegalArgumentException invalidUtf8) {
            details.setText("原始字节：" + hex(data, 48) + "（非规范 UTF-8，这是预期的攻击测试输入）");
        }
    }

    private void undo() {
        if (undo.isEmpty()) {
            fail("没有可撤销的 Unicode 变换。手工键入内容由 Burp 编辑器自身处理。");
            return;
        }
        byte[] previous = undo.removeLast();
        editor.setContents(byteArray(previous));
        transformed = !Arrays.equals(previous, original);
        status.setText("已撤销上一次 Unicode 变换。");
        details.setText(" ");
    }

    private void reset() {
        remember(editor.getContents().getBytes());
        editor.setContents(byteArray(original));
        editor.setCaretPosition(0);
        transformed = false;
        status.setText("已恢复本次载入时的原始请求。");
        details.setText(" ");
    }

    private void remember(byte[] contents) {
        if (undo.size() == HISTORY_LIMIT) undo.removeFirst();
        undo.addLast(contents.clone());
    }

    private void fail(String message) {
        status.setText("无法应用：" + message);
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
