package chat.server;

import chat.common.NetworkMessage;
import chat.common.Protocol;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 聊天室服务器 —— 整个系统的核心，负责客户端连接管理、消息路由和服务器控制台。
 *
 * <h2>架构概览</h2>
 * <pre>
 * ┌─────────────────────────────────────────────────────┐
 * │                    ChatServer                        │
 * │  ┌─────────────┐  ┌──────────────┐  ┌────────────┐ │
 * │  │ UserStore   │  │ ServerLogger │  │ onlineUsers│ │
 * │  │(用户凭据)   │  │(登录/登出日志)│  │(在线用户表)│ │
 * │  └─────────────┘  └──────────────┘  └────────────┘ │
 * │                                                     │
 * │  ┌─────────────────────────────────────────────┐    │
 * │  │         ExecutorService (线程池)             │    │
 * │  │  ┌──────┐  ┌──────┐  ┌──────┐  ┌──────┐    │    │
 * │  │  │Client│  │Client│  │Client│  │Console│    │    │
 * │  │  │Sess1 │  │Sess2 │  │Sess3 │  │ Reader│    │    │
 * │  │  └──────┘  └──────┘  └──────┘  └──────┘    │    │
 * │  └─────────────────────────────────────────────┘    │
 * │                                                     │
 * │  ServerSocket (port 9000)                           │
 * └─────────────────────────────────────────────────────┘
 * </pre>
 *
 * <h2>线程模型</h2>
 * <p>采用"一客户端一线程"模型：</p>
 * <ul>
 *   <li><b>主线程（main / acceptClients）：</b>阻塞在 ServerSocket.accept()，接受新连接。</li>
 *   <li><b>ClientSession 线程：</b>每个客户端一个，负责认证 + 消息读取（while readLine 循环）。</li>
 *   <li><b>控制台线程：</b>一个独立线程读取服务器管理员命令（list / listall / quit）。</li>
 * </ul>
 * <p>使用 {@code CachedThreadPool} 自动管理线程生命周期：短期空闲线程被回收，新连接复用已有线程。</p>
 *
 * <h2>消息路由逻辑</h2>
 * <ol>
 *   <li>客户端发送 BROADCAST → 服务器调用 {@link #broadcastChat} 转发给所有在线客户端</li>
 *   <li>客户端发送 PRIVATE → 服务器调用 {@link #sendPrivateChat} 投递给目标客户端</li>
 *   <li>客户端发送 LIST → 服务器返回 USER_LIST 包含所有在线用户名</li>
 *   <li>客户端发送 QUIT → 服务器确认并关闭连接</li>
 * </ol>
 *
 * <h2>启动方式</h2>
 * <pre>
 *   java chat.server.ChatServer                     # 默认端口 9000，用户文件 users.txt
 *   java chat.server.ChatServer 8080               # 指定端口
 *   java chat.server.ChatServer 8080 myusers.txt   # 指定端口和用户文件
 * </pre>
 *
 * @see UserStore
 * @see ServerLogger
 * @see Protocol
 */
public final class ChatServer {

    // ==================== 默认配置 ====================

    /** 默认监听端口 */
    private static final int DEFAULT_PORT = 9000;
    /** 默认用户文件路径 */
    private static final Path DEFAULT_USER_FILE = Path.of("users.txt");
    /** 默认日志文件路径 */
    private static final Path DEFAULT_LOG_FILE = Path.of("logs", "server.log");

    // ==================== 核心组件 ====================

    /** 监听端口 */
    private final int port;
    /** 用户凭据存储（启动时从文件加载，运行时不变化） */
    private final UserStore userStore;
    /** 日志记录器 */
    private final ServerLogger logger;

    /**
     * 在线用户表 —— 用户名 → 客户端会话的映射。
     *
     * <p>使用 ConcurrentHashMap 保证多线程安全：
     * <ul>
     *   <li>{@code putIfAbsent} 原子操作防止同一用户名重复登录</li>
     *   <li>{@code remove(key, value)} 原子操作防止误删其他会话</li>
     *   <li>{@code values()} 遍历不抛 ConcurrentModificationException</li>
     * </ul>
     */
    private final Map<String, ClientSession> onlineUsers = new ConcurrentHashMap<>();

    /**
     * 线程池 —— 为每个客户端连接分配一个线程。
     *
     * <p>CachedThreadPool 的特点：
     * <ul>
     *   <li>空闲线程 60 秒后回收</li>
     *   <li>无上限（适合教学项目，生产环境建议用 FixedThreadPool 限制并发数）</li>
     * </ul>
     */
    private final ExecutorService executor = Executors.newCachedThreadPool();

    /**
     * 服务器运行状态标志。
     *
     * <p>使用 AtomicBoolean 保证多线程间的可见性：
     * 主线程调用 shutdown() 设置为 false，所有工作线程在循环中检查此标志。</p>
     */
    private final AtomicBoolean running = new AtomicBoolean(true);

    /** 服务器套接字（accept 监听用） */
    private ServerSocket serverSocket;

    /**
     * 构造聊天服务器。
     *
     * @param port      监听端口
     * @param userStore 用户凭据存储
     * @param logger    日志记录器
     */
    public ChatServer(int port, UserStore userStore, ServerLogger logger) {
        this.port = port;
        this.userStore = userStore;
        this.logger = logger;
    }

    // ==================== 入口 ====================

    /**
     * 程序入口：解析命令行参数 → 加载用户文件 → 启动服务器。
     *
     * <p>使用方式：
     * <pre>
     *   java chat.server.ChatServer [端口] [用户文件路径]
     * </pre>
     */
    public static void main(String[] args) throws Exception {
        // 解析命令行参数
        int port = args.length >= 1 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        Path userFile = args.length >= 2 ? Path.of(args[1]) : DEFAULT_USER_FILE;

        // 加载用户数据（文件不存在或格式错误会直接抛异常终止启动）
        UserStore store = UserStore.load(userFile);

        // 创建并启动服务器
        ChatServer server = new ChatServer(port, store, new ServerLogger(DEFAULT_LOG_FILE));
        server.start();
    }

    // ==================== 启动与主循环 ====================

    /**
     * 启动服务器：创建 ServerSocket → 启动控制台线程 → 进入 accept 循环。
     *
     * <p>注意：控制台线程和 accept 客户端循环是并发执行的——
     * acceptClients() 阻塞当前线程，控制台读取在另一个线程中运行。</p>
     */
    public void start() throws IOException {
        serverSocket = new ServerSocket(port);
        System.out.println("服务器已启动，端口: " + port);
        System.out.println("命令: list 在线用户 | listall 全部用户 | quit 退出");

        // 启动控制台命令读取（独立线程，不阻塞 accept 循环）
        executor.execute(this::readConsoleCommands);

        // 主线程：循环等待客户端连接（阻塞于此方法）
        acceptClients();
    }

    /**
     * 主 accept 循环 —— 阻塞等待客户端连接，每接到一个就提交给线程池处理。
     *
     * <p>循环终止条件：running 被设为 false（由 shutdown() 或控制台 quit 命令触发）。
     * ServerSocket.accept() 本身是阻塞的，收到新连接或 socket 被 close() 后返回。</p>
     */
    private void acceptClients() {
        while (running.get()) {
            try {
                Socket socket = serverSocket.accept();   // 阻塞等待新客户端
                executor.execute(new ClientSession(socket)); // 交由线程池处理
            } catch (IOException e) {
                // 如果 running 仍为 true，说明是意外错误而非主动关闭
                if (running.get()) {
                    System.err.println("接收客户端失败: " + e.getMessage());
                }
            }
        }
    }

    // ==================== 服务器控制台 ====================

    /**
     * 读取服务器管理员在控制台输入的命令。
     *
     * <p>支持的命令：
     * <ul>
     *   <li><b>list</b> — 显示当前在线用户</li>
     *   <li><b>listall</b> — 显示所有注册用户（包括离线的）</li>
     *   <li><b>quit</b> — 优雅关闭服务器</li>
     * </ul>
     */
    private void readConsoleCommands() {
        Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);
        while (running.get()) {
            System.out.print("server> ");
            if (!scanner.hasNextLine()) {
                return;  // EOF（如 Ctrl+D / Ctrl+Z），退出控制台线程
            }
            String command = scanner.nextLine().trim().toLowerCase();
            switch (command) {
                case "list" -> System.out.println("在线用户: " + String.join(", ", listOnlineUsers()));
                case "listall" -> System.out.println("全部用户: " + String.join(", ", userStore.listAllUsers()));
                case "quit" -> shutdown();
                case "" -> { /* 忽略空行 */ }
                default -> System.out.println("未知命令，可用命令: list, listall, quit");
            }
        }
    }

    // ==================== 服务器关闭 ====================

    /**
     * 优雅关闭（Graceful Shutdown）：
     * <ol>
     *   <li>用 CAS 原子操作确保只关闭一次（幂等保护）</li>
     *   <li>广播系统消息通知所有在线用户</li>
     *   <li>逐个关闭所有客户端会话</li>
     *   <li>关闭 ServerSocket（让 accept 线程退出）</li>
     *   <li>关闭线程池</li>
     * </ol>
     */
    private void shutdown() {
        // CAS: 如果 running 已经是 false（已被其他线程关闭），直接返回
        if (!running.compareAndSet(true, false)) {
            return;
        }
        // 通知所有在线用户
        broadcastSystem("服务器即将关闭。");

        // 复制一份在线用户列表再遍历（避免 close() 中的 remove 导致并发修改）
        for (ClientSession session : new ArrayList<>(onlineUsers.values())) {
            session.close();
        }

        // 关闭 ServerSocket，使 accept() 抛出异常返回
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }

        // 关闭线程池（中断所有工作线程）
        executor.shutdownNow();
        System.out.println("服务器已退出。");
    }

    // ==================== 在线用户管理 ====================

    /**
     * 注册一个在线用户。
     *
     * <p>使用 {@link ConcurrentHashMap#putIfAbsent} 保证原子性：
     * 如果用户名已经在线，返回 false（拒绝重复登录）。
     * 这是防止同一账号从多个客户端登录的关键机制。</p>
     *
     * @param username 用户名
     * @param session  客户端会话
     * @return true 表示注册成功，false 表示用户名已在线
     */
    private boolean registerOnlineUser(String username, ClientSession session) {
        return onlineUsers.putIfAbsent(username, session) == null;
    }

    /**
     * 注销一个在线用户。
     *
     * <p>使用 {@link ConcurrentHashMap#remove(Object, Object)} 保证原子性：
     * 只有当 (username, session) 完全匹配时才删除，防止误删同名用户的新会话。</p>
     *
     * @param username 用户名
     * @param session  客户端会话
     */
    private void unregisterOnlineUser(String username, ClientSession session) {
        if (username != null) {
            onlineUsers.remove(username, session);
        }
    }

    /**
     * 获取在线用户列表（按用户名排序）。
     */
    private List<String> listOnlineUsers() {
        return onlineUsers.keySet().stream().sorted(Comparator.naturalOrder()).toList();
    }

    // ==================== 消息转发 ====================

    /**
     * 广播聊天消息给所有在线用户。
     *
     * <p>遍历在线用户表，逐一发送。由于在线用户表可能随时变化，
     * 这里直接遍历 ConcurrentHashMap 的 values()（安全，不会抛并发异常）。</p>
     *
     * @param sender    发送者用户名
     * @param content   消息内容
     * @param anonymous 是否匿名（true 时显示为"匿名用户"）
     */
    private void broadcastChat(String sender, String content, boolean anonymous) {
        String displayName = anonymous ? "匿名用户" : sender;
        for (ClientSession session : onlineUsers.values()) {
            session.send(Protocol.encode(Protocol.CHAT, displayName, content));
        }
    }

    /**
     * 发送私聊消息给指定用户。
     *
     * <p>处理流程：
     * <ol>
     *   <li>在在线用户表中查找目标用户</li>
     *   <li>如果不在线 → 通知发送者"发送失败"</li>
     *   <li>如果在线 → 用 PRIVATE_CHAT 类型投递（发送者也保留一份在本地，不转发给自己）</li>
     * </ol>
     *
     * @param sender    发送者用户名
     * @param target    目标用户名
     * @param content   消息内容
     * @param anonymous 是否匿名
     */
    private void sendPrivateChat(String sender, String target, String content, boolean anonymous) {
        ClientSession targetSession = onlineUsers.get(target);
        ClientSession senderSession = onlineUsers.get(sender);
        if (targetSession == null) {
            // 目标不在线 → 通知发送者
            if (senderSession != null) {
                senderSession.send(Protocol.encode(Protocol.SYSTEM, "用户 " + target + " 不在线，私聊发送失败。"));
            }
            return;
        }
        String displayName = anonymous ? "匿名用户" : sender;
        targetSession.send(Protocol.encode(Protocol.PRIVATE_CHAT, displayName, content));
    }

    /**
     * 广播系统消息（如用户上线/下线/服务器关闭通知）。
     *
     * <p>与 broadcastChat 的区别：使用 SYSTEM 消息类型，客户端会以 [系统] 前缀显示。</p>
     */
    private void broadcastSystem(String content) {
        for (ClientSession session : onlineUsers.values()) {
            session.send(Protocol.encode(Protocol.SYSTEM, content));
        }
    }

    // ==================== 内部类：客户端会话 ====================

    /**
     * 客户端会话 —— 每个连接对应一个实例，实现 Runnable 在线程池中执行。
     *
     * <h3>生命周期</h3>
     * <ol>
     *   <li><b>创建：</b>ServerSocket accept 到新连接后构造 ClientSession，提交给线程池</li>
     *   <li><b>认证：</b>循环读取 AUTH 消息直到成功或客户端断开</li>
     *   <li><b>消息循环：</b>认证成功后持续读取客户端消息并路由</li>
     *   <li><b>清理：</b>连接断开或退出后，从在线用户表移除，记录日志，广播下线通知</li>
     * </ol>
     *
     * <h3>持有资源</h3>
     * <p>每个会话持有独立的 Socket、BufferedReader、PrintWriter。
     * 清理时必须关闭 Socket（try-finally 保证），释放文件描述符。</p>
     */
    private final class ClientSession implements Runnable {
        /** 客户端 TCP 连接 */
        private final Socket socket;
        /** 客户端 IP 地址（用于日志记录） */
        private final String ip;
        /** 输入流（从客户端读取） */
        private BufferedReader in;
        /** 输出流（向客户端发送） */
        private PrintWriter out;
        /** 认证成功后的用户名 */
        private String username;

        /**
         * 构造会话，提取客户端 IP 备用。
         */
        private ClientSession(Socket socket) {
            this.socket = socket;
            this.ip = socket.getInetAddress().getHostAddress();
        }

        /**
         * 会话主流程：建立 I/O 流 → 认证 → 消息循环 → 清理。
         *
         * <p>try-finally 确保无论正常退出还是异常，cleanup 逻辑一定执行。</p>
         */
        @Override
        public void run() {
            try {
                // 建立字符流（UTF-8 编码），PrintWriter 开启自动 flush
                in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);

                // 第一阶段：认证
                if (authenticate()) {
                    // 第二阶段：消息循环（认证成功才进入）
                    readMessages();
                }
            } catch (IOException e) {
                if (running.get()) {
                    System.err.println("客户端连接异常: " + e.getMessage());
                }
            } finally {
                // 无论如何执行：注销、记录日志、广播下线、关闭 socket
                closeAndCleanup();
            }
        }

        /**
         * 认证循环 —— 持续等待客户端发送 AUTH 消息直到成功。
         *
         * <h4>认证流程</h4>
         * <ol>
         *   <li>接收一条消息</li>
         *   <li>检查是否为 AUTH 类型（否则提示"请先认证"）</li>
         *   <li>检查用户名密码是否匹配（调用 UserStore.authenticate）</li>
         *   <li>检查用户名是否已在线（调用 registerOnlineUser，CAS 原子操作）</li>
         *   <li>全部通过 → 发送 AUTH_OK，广播"进入聊天室"，返回 true</li>
         * </ol>
         *
         * <p>失败时发送 AUTH_FAIL 并记录日志，继续等待下一条认证消息。
         * 客户端断开连接时 readLine 返回 null，返回 false。</p>
         *
         * @return true 表示认证成功，false 表示连接断开
         * @throws IOException 如果 I/O 错误
         */
        private boolean authenticate() throws IOException {
            String line;
            while ((line = in.readLine()) != null) {
                NetworkMessage message = Protocol.decode(line);

                // 非认证消息 → 拒绝
                if (!Protocol.AUTH.equals(message.type()) || message.fields().size() < 2) {
                    send(Protocol.encode(Protocol.AUTH_FAIL, "请先发送用户名和密码。"));
                    continue;
                }

                String loginName = message.field(0);
                String password = message.field(1);

                // 校验 1：用户名密码必须在 UserStore 中存在且匹配
                if (!userStore.authenticate(loginName, password)) {
                    logger.loginFailure(loginName, ip, "用户名或密码错误");
                    send(Protocol.encode(Protocol.AUTH_FAIL, "用户名或密码错误，请重新输入。"));
                    continue;
                }

                username = loginName;

                // 校验 2：不能重复登录（ConcurrentHashMap.putIfAbsent 保证原子性）
                if (!registerOnlineUser(username, this)) {
                    logger.loginFailure(loginName, ip, "用户已在线");
                    send(Protocol.encode(Protocol.AUTH_FAIL, "该用户已经在线，请换一个账号。"));
                    username = null;  // 重置，下次循环可以重新输入
                    continue;
                }

                // 认证成功
                logger.loginSuccess(username, ip);
                send(Protocol.encode(Protocol.AUTH_OK, "登录成功，欢迎 " + username + "！"));
                broadcastSystem(username + " 进入聊天室。");
                return true;
            }
            // readLine 返回 null → 客户端断开连接
            return false;
        }

        /**
         * 消息处理循环 —— 认证成功后，持续读取并路由客户端消息。
         *
         * <h4>支持的消息类型</h4>
         * <ul>
         *   <li><b>BROADCAST</b> → 转发给所有在线用户</li>
         *   <li><b>PRIVATE</b> → 投递给目标用户</li>
         *   <li><b>LIST</b> → 返回在线用户列表</li>
         *   <li><b>QUIT</b> → 确认退出并结束循环</li>
         * </ul>
         *
         * <p>每条消息的第 2/3 个字段用于传递匿名标志（Boolean 字符串），
         * 服务器据此决定显示真实用户名还是"匿名用户"。</p>
         */
        private void readMessages() throws IOException {
            String line;
            while ((line = in.readLine()) != null && running.get()) {
                NetworkMessage message = Protocol.decode(line);
                switch (message.type()) {
                    case Protocol.BROADCAST ->
                            broadcastChat(username, message.fieldOrDefault(0, ""),
                                    Boolean.parseBoolean(message.fieldOrDefault(1, "false")));

                    case Protocol.PRIVATE ->
                            sendPrivateChat(username, message.fieldOrDefault(0, ""),
                                    message.fieldOrDefault(1, ""),
                                    Boolean.parseBoolean(message.fieldOrDefault(2, "false")));

                    case Protocol.LIST ->
                            send(Protocol.encode(Protocol.USER_LIST, String.join(", ", listOnlineUsers())));

                    case Protocol.QUIT -> {
                        send(Protocol.encode(Protocol.SYSTEM, "已退出聊天室。"));
                        return;  // 退出 readMessages 循环，进入 finally 清理
                    }

                    default -> send(Protocol.encode(Protocol.SYSTEM, "服务器无法识别该消息。"));
                }
            }
        }

        /**
         * 向客户端发送一行协议消息。
         *
         * <p>PrintWriter.println 会自动追加换行符，配合 true 构造参数自动 flush。</p>
         */
        private void send(String line) {
            if (out != null) {
                out.println(line);
            }
        }

        /**
         * 关闭底层 TCP 连接。
         */
        private void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        /**
         * 清理资源 —— 从在线用户表移除、记录登出日志、广播下线通知、关闭 Socket。
         *
         * <p>这个方法在 finally 块中调用，保证无论正常退出还是异常都能执行。
         * username 为 null 时（认证未通过就断开）跳过日志和广播。</p>
         */
        private void closeAndCleanup() {
            unregisterOnlineUser(username, this);
            if (username != null) {
                logger.logout(username, ip);
                broadcastSystem(username + " 离开聊天室。");
            }
            close();
        }
    }
}
