package chat.common;

/**
 * 聊天输入的数据载体（不可变记录类）。
 *
 * <h3>设计思路</h3>
 * <p>用户在客户端的输入框输入一行文本后，由 {@link ChatParser} 解析为本记录的三种类型之一。
 * 使用 Java 14 的 {@code record} 关键字，自动生成构造器、getter、equals/hashCode/toString，
 * 适合作为"值对象"（Value Object）在不同层之间传递。</p>
 *
 * <h3>三种消息类型（Kind 枚举）</h3>
 * <ul>
 *   <li><b>BROADCAST</b>（广播）— 发送给聊天室所有人，输入不带任何前缀。</li>
 *   <li><b>PRIVATE</b>（私聊）— 以 {@code @用户名} 开头，只发给指定在线用户。</li>
 *   <li><b>COMMAND</b>（命令）— 以 {@code @@} 开头，在客户端本地处理，不发送到服务器。</li>
 * </ul>
 *
 * <h3>字段说明</h3>
 * <ul>
 *   <li>{@code kind} — 消息类型</li>
 *   <li>{@code target} — 私聊目标用户名（广播和命令时为空字符串）</li>
 *   <li>{@code content} — 消息正文</li>
 *   <li>{@code command} — 命令文本（广播和私聊时为空字符串）</li>
 * </ul>
 *
 * @see ChatParser
 */
public record ChatInput(Kind kind, String target, String content, String command) {

    /**
     * 消息类型枚举：广播 / 私聊 / 命令。
     */
    public enum Kind {
        /** 广播消息 —— 发送给聊天室所有在线用户 */
        BROADCAST,
        /** 私聊消息 —— 发送给指定用户 */
        PRIVATE,
        /** 客户端命令 —— 由客户端本地处理 */
        COMMAND
    }

    /**
     * 快捷工厂方法：创建一条广播消息。
     *
     * @param content 要广播的内容
     * @return 广播类型的 ChatInput
     */
    public static ChatInput broadcast(String content) {
        return new ChatInput(Kind.BROADCAST, "", content, "");
    }

    /**
     * 快捷工厂方法：创建一条私聊消息。
     *
     * @param target  目标用户名
     * @param content 私聊内容
     * @return 私聊类型的 ChatInput
     */
    public static ChatInput privateMessage(String target, String content) {
        return new ChatInput(Kind.PRIVATE, target, content, "");
    }

    /**
     * 快捷工厂方法：创建一条客户端命令。
     *
     * @param command 命令字符串（不含 @@ 前缀）
     * @return 命令类型的 ChatInput
     */
    public static ChatInput command(String command) {
        return new ChatInput(Kind.COMMAND, "", "", command);
    }
}
