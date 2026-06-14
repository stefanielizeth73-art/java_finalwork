package chat.server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户存储 —— 从文件加载用户凭据，提供认证和用户列表查询。
 *
 * <h3>职责</h3>
 * <ol>
 *   <li>启动时从文本文件加载用户名/密码</li>
 *   <li>运行时验证登录请求（用户名存在且密码匹配）</li>
 *   <li>返回所有注册用户的列表</li>
 * </ol>
 *
 * <h3>用户文件格式</h3>
 * <p>支持两种分隔符（等号 {@code =} 和冒号 {@code :}），每行一个用户：</p>
 * <pre>
 *   # 这是注释行（以 # 开头）
 *   alice=123456
 *   bob:password
 *   charlie=hello123
 * </pre>
 *
 * <h3>设计说明</h3>
 * <ul>
 *   <li><b>不可变对象：</b>构造后用户数据不可变，线程安全。</li>
 *   <li><b>LinkedHashMap：</b>保持用户文件的原始顺序，listAllUsers 返回顺序可预测。</li>
 *   <li><b>静态工厂方法：</b>{@link #load(Path)} 封装了文件 I/O + 解析 + 校验的逻辑。</li>
 *   <li><b>密码明文存储：</b>这是教学项目，生产环境应使用哈希（如 BCrypt）。</li>
 * </ul>
 */
public final class UserStore {

    /** 用户名 → 密码 的映射（保持插入顺序） */
    private final Map<String, String> users;

    /**
     * 私有构造器，仅通过 {@link #load(Path)} 创建实例。
     *
     * @param users 已加载的用户映射（防御性复制一份，防止外部修改）
     */
    private UserStore(Map<String, String> users) {
        this.users = new LinkedHashMap<>(users);
    }

    /**
     * 从文件加载用户数据。
     *
     * <h4>解析流程</h4>
     * <ol>
     *   <li>读取文件所有行（UTF-8）</li>
     *   <li>跳过空行和以 {@code #} 开头的注释行</li>
     *   <li>用 {@code =} 或 {@code :} 分割每行，左边是用户名，右边是密码</li>
     *   <li>校验：用户名和密码不能为空，分割位置必须合法</li>
     *   <li>存入 LinkedHashMap（同名用户后者覆盖前者）</li>
     * </ol>
     *
     * @param path 用户文件路径
     * @return 加载完成的 UserStore 实例
     * @throws IOException 如果文件读取失败或格式错误
     */
    public static UserStore load(Path path) throws IOException {
        Map<String, String> loadedUsers = new LinkedHashMap<>();
        for (String rawLine : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            String line = rawLine.trim();

            // 跳过空行和注释行（以 # 开头）
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            // 寻找分隔符：优先 = 号，其次 : 号
            int split = line.indexOf('=');
            if (split < 0) {
                split = line.indexOf(':');
            }

            // 分隔符不能在最开头（用户名为空）或最末尾（密码为空）
            if (split <= 0 || split == line.length() - 1) {
                throw new IOException("用户文件格式错误: " + rawLine);
            }

            String username = line.substring(0, split).trim();
            String password = line.substring(split + 1).trim();

            // 二次校验：trim 后不能为空
            if (username.isEmpty() || password.isEmpty()) {
                throw new IOException("用户名或密码不能为空: " + rawLine);
            }

            loadedUsers.put(username, password);
        }
        return new UserStore(loadedUsers);
    }

    /**
     * 验证用户名和密码是否匹配。
     *
     * <p>两步检查：先确认用户存在（containsKey），再比对密码。
     * 不区分"用户不存在"和"密码错误"的返回结果（防止用户名枚举攻击）。</p>
     *
     * @param username 用户名
     * @param password 密码
     * @return true 表示认证通过
     */
    public boolean authenticate(String username, String password) {
        return users.containsKey(username) && users.get(username).equals(password);
    }

    /**
     * 返回所有注册用户的列表（不可修改）。
     *
     * <p>返回的是不可修改视图，防止外部代码意外修改内部数据。</p>
     *
     * @return 用户名的不可变列表
     */
    public List<String> listAllUsers() {
        return Collections.unmodifiableList(users.keySet().stream().toList());
    }
}
