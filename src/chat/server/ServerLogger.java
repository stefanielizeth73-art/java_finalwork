package chat.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 服务器日志记录器 —— 以追加方式将登录/登出事件写入日志文件。
 *
 * <h3>记录内容</h3>
 * <ul>
 *   <li>登录成功（用户名 + IP）</li>
 *   <li>登录失败（用户名 + IP + 失败原因）</li>
 *   <li>退出聊天室（用户名 + IP）</li>
 * </ul>
 *
 * <h3>日志格式</h3>
 * <pre>
 *   2026-06-07 14:30:25 | 登录成功 | 用户=alice | IP=127.0.0.1 |
 *   2026-06-07 14:30:30 | 登录失败 | 用户=bob | IP=127.0.0.1 | 用户名或密码错误
 *   2026-06-07 14:35:00 | 退出聊天室 | 用户=alice | IP=127.0.0.1 |
 * </pre>
 *
 * <h3>线程安全</h3>
 * <p>所有公开的日志方法都用 {@code synchronized} 修饰，确保多线程同时写入时不会交叉乱序。</p>
 *
 * <h3>容错设计</h3>
 * <p>写入失败时只打印错误到 stderr，不抛出异常——日志错误不应影响核心业务逻辑。</p>
 */
public final class ServerLogger {

    /** 日期时间格式：yyyy-MM-dd HH:mm:ss */
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 日志文件路径 */
    private final Path logPath;

    /**
     * 创建日志记录器，如果日志文件或父目录不存在则自动创建。
     *
     * @param logPath 日志文件路径
     * @throws IOException 如果无法创建目录或文件
     */
    public ServerLogger(Path logPath) throws IOException {
        this.logPath = logPath;
        // 确保父目录存在（如 logs/ 目录）
        if (logPath.getParent() != null) {
            Files.createDirectories(logPath.getParent());
        }
        // 确保日志文件存在
        if (!Files.exists(logPath)) {
            Files.createFile(logPath);
        }
    }

    /**
     * 记录一次成功登录。
     *
     * @param username 用户名
     * @param ip       客户端 IP 地址
     */
    public synchronized void loginSuccess(String username, String ip) {
        write("登录成功", username, ip, "");
    }

    /**
     * 记录一次失败登录（用户名或密码错误 / 用户已在线等）。
     *
     * @param username 尝试登录的用户名
     * @param ip       客户端 IP 地址
     * @param reason   失败原因描述
     */
    public synchronized void loginFailure(String username, String ip, String reason) {
        write("登录失败", username, ip, reason);
    }

    /**
     * 记录一次用户退出。
     *
     * @param username 用户名
     * @param ip       客户端 IP 地址
     */
    public synchronized void logout(String username, String ip) {
        write("退出聊天室", username, ip, "");
    }

    /**
     * 核心写入方法：拼接时间戳 + 动作 + 用户 + IP + 备注，以 UTF-8 追加到日志文件。
     *
     * <p>使用 {@link StandardOpenOption#APPEND} 保证每次写入追加到文件末尾，不覆盖已有内容。</p>
     *
     * @param action   动作描述（登录成功/登录失败/退出聊天室）
     * @param username 用户名
     * @param ip       客户端 IP
     * @param note     备注信息（如失败原因）
     */
    private void write(String action, String username, String ip, String note) {
        String line = "%s | %s | 用户=%s | IP=%s | %s%n".formatted(
                FORMATTER.format(LocalDateTime.now()),                       // 当前时间
                action,
                username == null || username.isBlank() ? "未知" : username, // 空值保护
                ip,
                note == null ? "" : note
        );
        try {
            Files.writeString(logPath, line, StandardCharsets.UTF_8, StandardOpenOption.APPEND);
        } catch (IOException e) {
            // 日志写入失败不应中断服务，只输出到 stderr
            System.err.println("写入日志失败: " + e.getMessage());
        }
    }
}
