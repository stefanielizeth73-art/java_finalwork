package chat.common;

import java.util.List;

/**
 * 网络消息的数据载体（不可变记录类）。
 *
 * <h3>作用</h3>
 * <p>这是协议层（{@link Protocol}）解码后的消息结构，由客户端和服务器共享使用。
 * 每条网络消息包含一个<b>消息类型</b>（type）和一个<b>字段列表</b>（fields）。</p>
 *
 * <h3>字段说明</h3>
 * <ul>
 *   <li>{@code type} — 消息类型字符串，对应 {@link Protocol} 中的常量（如 AUTH, CHAT, SYSTEM 等）</li>
 *   <li>{@code fields} — 解码后的字段列表，按顺序存放，索引从 0 开始</li>
 * </ul>
 *
 * <h3>消息示例</h3>
 * <pre>
 *   原始线路上: "CHAT|5L2g5aW9|5piv5oiR"    （base64 编码后）
 *   解码后:     type="CHAT", fields=["你好", "是我"]
 * </pre>
 *
 * <h3>设计思路</h3>
 * <p>使用 record 而非普通类，确保消息是不可变的，在多线程环境下可以安全共享。
 * 提供带默认值的 fieldOrDefault 方法，避免索引越界异常。</p>
 *
 * @see Protocol#decode(String)
 */
public record NetworkMessage(String type, List<String> fields) {

    /**
     * 按索引获取字段值。调用者必须确保索引有效。
     *
     * @param index 字段索引（从 0 开始）
     * @return 字段值
     * @throws IndexOutOfBoundsException 如果索引超出范围
     */
    public String field(int index) {
        return fields.get(index);
    }

    /**
     * 安全取值：如果索引有效则返回对应字段，否则返回默认值。
     * <p>这个方法避免了因协议字段数量变化导致的越界异常，提高了容错性。</p>
     *
     * @param index        字段索引
     * @param defaultValue 索引越界时的默认值
     * @return 字段值或默认值
     */
    public String fieldOrDefault(int index, String defaultValue) {
        return index < fields.size() ? fields.get(index) : defaultValue;
    }
}
