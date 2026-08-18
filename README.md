# Herm3s — Burp Unicode Lab

Herm3s 是一个基于 Burp Suite Montoya API 的 Unicode 安全测试扩展。它会在 Repeater 的 Request 编辑器中增加一个 `Unicode` 标签页，让你直接选中请求中的字符，生成 Unicode 混淆、大小写、组合附加符、Overlong UTF-8、截断/溢出和字节编码测试载荷。

变换后的内容会写回当前请求，因此 Burp 原生的 `Pretty`、`Raw` 和 `Hex` 视图会同步显示结果。

> 本项目仅用于获得明确授权的安全测试。Overlong、截断、UTF-16 和 NUL 操作可能故意生成非规范、非法或二进制请求字节。

## 功能

| 分类 | 支持的操作 |
| --- | --- |
| 混淆字符 | ASCII 全角化、希腊/西里尔同形字符、Punycode 与 Unicode IDNA 转换 |
| 大小写 | 大写、小写、标题大小写、反转大小写、近似 Case Fold |
| 组合附加符 | 添加急音、波浪、长音、删除线、包围圈，以及移除附加符 |
| Overlong | 2/3/4 字节 Overlong UTF-8，支持原始字节和 `%XX` 两种形式 |
| Truncation | 8-bit 截断载荷、16-bit Unicode Overflow 载荷及本地截断验证 |
| 字节编码 | UTF-8 百分号编码、UTF-16LE、UTF-16BE、插入 NUL |
| 辅助功能 | 选区码点检查、最多 30 步变换撤销、恢复原始请求 |

所有操作只修改当前选区。字符级操作要求选区是完整且有效的 UTF-8；原始字节操作可以生成故意非法的 UTF-8。

## 安装

### 使用构建好的 JAR

1. 获取 `burp-unicode-lab-1.3.0.jar`。
2. 打开 Burp Suite，进入 `Extensions` → `Installed` → `Add`。
3. 将 `Extension type` 设置为 `Java`。
4. 选择插件 JAR 并完成加载。
5. 打开 Repeater，在 Request 编辑器中选择 `Unicode` 标签页。

### 从源码构建

要求：

- JDK 21（产物以 Java 17 字节码为目标）
- 网络可访问 Maven Central，以便首次下载依赖

Windows：

```powershell
.\gradlew.bat clean test jar
```

Linux/macOS：

```bash
./gradlew clean test jar
```

构建产物位于：

```text
build/libs/burp-unicode-lab-1.3.0.jar
```

## 使用方法

1. 将请求发送到 Repeater。
2. 打开 Request 下的 `Unicode` 标签页。
3. 在上方编辑器中选中需要变换的完整字符或字节。
4. 在下方选择功能并应用变换。
5. 查看状态栏中的字节数和码点信息。
6. 切换到 Burp 原生 `Pretty`、`Raw` 或 `Hex` 视图确认最终请求，然后发送。

如果变换结果不符合预期，可以使用“撤销变换”或“恢复原请求”。

## Truncation 说明

Truncation 页将“载荷生成”和“本地验证”分开：

- `8-bit 截断载荷`：从下拉框选择 `+0100`、`+0200` 或 `+FF00`，然后生成载荷。
- `16-bit Overflow 载荷`：从下拉框选择 `+10000` 或 `+100000`，然后生成载荷。
- `验证 8-bit 截断` / `验证 16-bit 截断`：在本地模拟有缺陷的后端数值截断，检查载荷是否回落到原字符。

这些偏移量都是十六进制 Unicode 码点偏移，而不是字符串后缀。

以 `/`（U+002F）为例：

```text
U+002F + 0x0100 = U+012F
U+012F & 0x00FF = U+002F  →  /
```

如果后端错误地只保留低 8 位，U+012F 就会重新变成 `/`。16-bit Overflow 同理：

```text
U+002F + 0x10000 = U+1002F
U+1002F & 0xFFFF = U+002F  →  /
```

不同偏移量用于覆盖不同 Unicode 码点页以及不同后端转换、过滤和存储路径。现代、安全的 Unicode 实现通常会保留原值或拒绝非法转换，而不会发生这种回落。

## Overlong 说明

Overlong UTF-8 使用比正常编码更长的字节序列表示同一个码点。例如 `/` 的正常 UTF-8 是 `2F`，二字节 Overlong 形式是 `C0 AF`，百分号编码形式是 `%C0%AF`。

现代 UTF-8 解码器应拒绝 Overlong 编码。相关选项用于测试旧式解码器、代理与后端解码差异，以及多次解码链。

## 实现说明

- 扩展入口：`dev.herm3s.unicode.UnicodeLabExtension`
- Burp 集成：Montoya API `2026.4`
- UI：Java Swing，并使用 Burp 提供的 `RawEditor`
- 测试：JUnit 5

扩展不会在自定义 `HttpRequestEditorProvider` 中嵌套另一个 `HttpRequestEditor`，以避免递归创建编辑器。自定义标签页使用 Burp 的 `RawEditor`，从而保留主题、字体、搜索和二进制选区能力。

## 项目结构

```text
src/
├── main/java/dev/herm3s/unicode/
│   ├── UnicodeLabExtension.java
│   ├── UnicodeRequestEditor.java
│   └── UnicodeTransform.java
└── test/java/dev/herm3s/unicode/
    └── UnicodeTransformTest.java
```

## 参考资料

- [Black Hat USA 2025 — Lost In Translation: Exploiting Unicode Normalization](https://i.blackhat.com/BH-USA-25/Presentations/USA-25-Barnett-Lost-In-Translation-Exploiting-Unicode-compressed.pdf)
- [Shazzer Unicode Character Table](https://shazzer.co.uk/tools/unicode-table)
- [PortSwigger Montoya API](https://portswigger.github.io/burp-extensions-montoya-api/)
