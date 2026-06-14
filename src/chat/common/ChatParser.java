package chat.common;

/**
 * 聊天输入解析器 —— 将用户输入的原始文本解析为 {@link ChatInput} 对象。
 *
 * <h3>解析规则</h3>
 * <ol>
 *   <li>以 {@code @@} 开头 → 解析为<b>客户端命令</b>（如 {@code @@list}、{@code @@quit}、{@code @@clear}）</li>
 *   <li>以 {@code @} 开头 → 解析为<b>私聊消息</b>，@ 后面紧跟目标用户名，空格后为消息内容</li>
 *   <li>其他情况 → 解析为<b>广播消息</b>，发给聊天室里所有人</li>
 * </ol>
 *
 * <h3>示例</h3>
 * <pre>
 *   "大家好"           → BROADCAST("大家好")
 *   "@张三 你好呀"     → PRIVATE(target="张三", content="你好呀")
 *   "@李四"           → PRIVATE(target="李四", content="")   // 只有用户名，无消息内容
 *   "@@list"          → COMMAND("list")
 *   "@@quit"          → COMMAND("quit")
 *   "@@clear"         → COMMAND("clear")
 * </pre>
 *
 * <h3>设计说明</h3>
 * <p>这个类被设计为 {@code final} 工具类（私有构造器 + 静态方法），
 * 因为它不包含任何状态，只是纯粹的文本解析逻辑。解析失败时不抛异常，而是降级为广播。</p>
 *
 * @see ChatInput
 */
public final class ChatParser {

    /** 私有构造器，防止实例化工具类 */
    private ChatParser() {
    }

    /**
     * 解析用户输入的原始文本行。
     *
     * @param rawText 用户原始输入（可为 null）
     * @return 解析后的 ChatInput 对象，永远不会返回 null
     */
    public static ChatInput parse(String rawText) {
        // 空值保护：null 视为空字符串
        String text = rawText == null ? "" : rawText.trim();

        // 规则 1：以 "@@" 开头 → 客户端命令
        if (text.startsWith("@@")) {
            return ChatInput.command(text.substring(2).trim().toLowerCase());
        }

        // 规则 2：以 "@" 开头 → 私聊消息
        if (text.startsWith("@") && text.length() > 1) {
            String withoutAt = text.substring(1);            // 去掉开头的 @
            int firstSpace = withoutAt.indexOf(' ');         // 找第一个空格分割用户名和内容
            if (firstSpace < 0) {
                // 没有空格 → 整段当作用户名，消息内容为空
                return ChatInput.privateMessage(withoutAt.trim(), "");
            }
            String target = withoutAt.substring(0, firstSpace).trim();    // 目标用户名
            String content = withoutAt.substring(firstSpace + 1).trim();  // 消息内容
            return ChatInput.privateMessage(target, content);
        }

        // 规则 3：其他情况 → 广播消息
        return ChatInput.broadcast(text);
    }
}
