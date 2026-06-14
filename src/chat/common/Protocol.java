package chat.common;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 应用层通信协议 —— 定义消息格式、消息类型常量和编解码逻辑。
 *
 * <h3>为什么需要自定义协议？</h3>
 * <p>TCP 是字节流协议，只保证字节按序到达，不划分消息边界。本协议在 TCP 之上定义了
 * 基于"行"的文本协议：每条消息占一行，用 {@code |} 分隔字段，字段内容使用 Base64 编码，
 * 防止用户输入中包含分隔符导致解析错误。</p>
 *
 * <h3>线格式（Wire Format）</h3>
 * <pre>
 *   消息类型|Base64(字段1)|Base64(字段2)|...
 *
 *   例如:  AUTH|emhhbmdzYW4=|MTIzNDU2
 *          ↓ 解码后
 *          type="AUTH", fields=["zhangsan", "123456"]
 * </pre>
 *
 * <h3>消息类型一览（协议动词）</h3>
 * <table>
 *   <tr><th>常量</th><th>方向</th><th>含义</th></tr>
 *   <tr><td>AUTH</td><td>客户端→服务器</td><td>登录认证请求（携带用户名+密码）</td></tr>
 *   <tr><td>AUTH_OK</td><td>服务器→客户端</td><td>认证成功</td></tr>
 *   <tr><td>AUTH_FAIL</td><td>服务器→客户端</td><td>认证失败（带原因）</td></tr>
 *   <tr><td>BROADCAST</td><td>客户端→服务器</td><td>广播消息（发到全聊天室）</td></tr>
 *   <tr><td>PRIVATE</td><td>客户端→服务器</td><td>私聊请求（带目标用户名+内容）</td></tr>
 *   <tr><td>CHAT</td><td>服务器→客户端</td><td>广播消息的转发</td></tr>
 *   <tr><td>PRIVATE_CHAT</td><td>服务器→客户端</td><td>私聊消息的投递</td></tr>
 *   <tr><td>SYSTEM</td><td>服务器→客户端</td><td>系统通知（上线/下线/错误等）</td></tr>
 *   <tr><td>LIST</td><td>客户端→服务器</td><td>请求在线用户列表</td></tr>
 *   <tr><td>USER_LIST</td><td>服务器→客户端</td><td>返回在线用户列表</td></tr>
 *   <tr><td>QUIT</td><td>双向</td><td>退出请求 / 确认退出</td></tr>
 * </table>
 *
 * <h3>为什么用 Base64 编码字段？</h3>
 * <p>用户可能输入任意字符（包括 {@code |} 分隔符和换行符）。Base64 编码将任意字节序列
 * 转为安全字符集（A-Za-z0-9_-），确保分隔符的唯一性，解码后原样还原。</p>
 *
 * <h3>设计说明</h3>
 * <p>这是一个 final 工具类，所有方法都是静态的。编解码器实例被复用（static final），
 * 避免重复创建对象。</p>
 */
public final class Protocol {

    // ==================== 消息类型常量 ====================

    /** 客户端 → 服务器：认证请求 */
    public static final String AUTH = "AUTH";
    /** 服务器 → 客户端：认证成功 */
    public static final String AUTH_OK = "AUTH_OK";
    /** 服务器 → 客户端：认证失败 */
    public static final String AUTH_FAIL = "AUTH_FAIL";
    /** 客户端 → 服务器：广播消息 */
    public static final String BROADCAST = "BROADCAST";
    /** 客户端 → 服务器：私聊请求 */
    public static final String PRIVATE = "PRIVATE";
    /** 服务器 → 客户端：转发广播消息 */
    public static final String CHAT = "CHAT";
    /** 服务器 → 客户端：投递私聊消息 */
    public static final String PRIVATE_CHAT = "PRIVATE_CHAT";
    /** 服务器 → 客户端：系统通知 */
    public static final String SYSTEM = "SYSTEM";
    /** 客户端 → 服务器：请求在线用户列表 */
    public static final String LIST = "LIST";
    /** 服务器 → 客户端：返回在线用户列表 */
    public static final String USER_LIST = "USER_LIST";
    /** 双向：退出 */
    public static final String QUIT = "QUIT";

    // ==================== 内部实现 ====================

    /** 线格式字段分隔符 */
    private static final String SEPARATOR = "|";

    /**
     * 使用 URL 安全的 Base64 编码器（用 - 和 _ 替代 + 和 /），
     * 且不带填充符 =，减少传输体积。
     */
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    /** 私有构造器，防止实例化 */
    private Protocol() {
    }

    // ==================== 编码（Java 对象 → 传输字符串） ====================

    /**
     * 将消息类型和字段编码为一行协议字符串。
     *
     * <p>每个字段值先转 UTF-8 字节，再经 Base64 编码，最后用 {@code |} 拼接。
     * 这样用户输入中的特殊字符（包括 {@code |} 本身）不会干扰协议解析。</p>
     *
     * @param type   消息类型（如 AUTH, CHAT, SYSTEM）
     * @param fields 可变参数字段值
     * @return 编码后的单行字符串，可直接通过 PrintWriter.println 发送
     */
    public static String encode(String type, String... fields) {
        StringBuilder builder = new StringBuilder(type);
        for (String field : fields) {
            builder.append(SEPARATOR).append(encodeField(field));
        }
        return builder.toString();
    }

    // ==================== 解码（传输字符串 → Java 对象） ====================

    /**
     * 将一行协议字符串解码为 {@link NetworkMessage} 对象。
     *
     * <p>第一个 {@code |} 之前的是消息类型（type），之后每个部分是一个 Base64 编码的字段，
     * 解码后按顺序放入 fields 列表。</p>
     *
     * @param line 从网络读取的一行原始字符串
     * @return 解码后的 NetworkMessage 对象
     * @throws IllegalArgumentException 如果输入为空或空白
     */
    public static NetworkMessage decode(String line) {
        if (line == null || line.isBlank()) {
            throw new IllegalArgumentException("empty protocol line");
        }
        // split("\\|", -1): 用 | 分割，limit=-1 表示保留末尾空字段
        String[] parts = line.split("\\|", -1);
        List<String> fields = new ArrayList<>();
        // 从索引 1 开始：parts[0] 是消息类型，后面的都是字段
        for (int i = 1; i < parts.length; i++) {
            fields.add(decodeField(parts[i]));
        }
        return new NetworkMessage(parts[0], fields);
    }

    // ==================== 字段级编解码 ====================

    /**
     * 编码单个字段：UTF-8 字节 → Base64 字符串。
     * <p>null 值被安全处理为空字符串。</p>
     */
    private static String encodeField(String field) {
        String safeField = field == null ? "" : field;
        return ENCODER.encodeToString(safeField.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 解码单个字段：Base64 字符串 → 原始 UTF-8 字符串。
     */
    private static String decodeField(String field) {
        return new String(DECODER.decode(field), StandardCharsets.UTF_8);
    }
}
