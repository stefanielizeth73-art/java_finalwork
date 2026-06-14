package chat.client;

import chat.common.ChatInput;
import chat.common.ChatParser;
import chat.common.NetworkMessage;
import chat.common.Protocol;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public final class ChatClient extends JFrame {
    private static final String LOGIN_CARD = "login";
    private static final String CHAT_CARD = "chat";

    private static final Color INK = new Color(31, 41, 55);
    private static final Color MUTED = new Color(107, 114, 128);
    private static final Color PAPER = new Color(247, 248, 250);
    private static final Color PANEL = Color.WHITE;
    private static final Color LINE = new Color(225, 229, 235);
    private static final Color LINE_STRONG = new Color(203, 213, 225);
    private static final Color BRAND = new Color(37, 99, 235);
    private static final Color BRAND_DARK = new Color(29, 78, 216);
    private static final Color SOFT_BLUE = new Color(236, 244, 255);
    private static final Color SOFT_BLUE_HOVER = new Color(224, 238, 255);
    private static final Font TITLE_FONT = new Font("Microsoft YaHei UI", Font.BOLD, 24);
    private static final Font SUBTITLE_FONT = new Font("Microsoft YaHei UI", Font.PLAIN, 13);
    private static final Font LABEL_FONT = new Font("Microsoft YaHei UI", Font.BOLD, 13);
    private static final Font BODY_FONT = new Font("Microsoft YaHei UI", Font.PLAIN, 14);
    private static final Font MONO_FONT = new Font("Consolas", Font.PLAIN, 14);

    private final String host;
    private final int port;
    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);
    private final JTextField usernameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JLabel loginStatusLabel = new JLabel("请输入用户名和密码");
    private final JTextArea chatArea = new JTextArea();
    private final JTextField inputField = new JTextField();
    private final JLabel anonymousLabel = new JLabel("当前：实名聊天");
    private final JLabel connectionLabel;
    private Socket socket;
    private BufferedReader in;
    private PrintWriter out;
    private ChatHistoryWriter historyWriter;
    private volatile boolean anonymous;

    public ChatClient(String host, int port) {
        super("Java C/S 聊天室客户端");
        this.host = host;
        this.port = port;
        this.connectionLabel = new JLabel("服务器 " + host + ":" + port);
        applyLookAndFeel();
        buildUi();
        connect();
    }

    public static void main(String[] args) {
        String host = args.length >= 1 ? args[0] : "127.0.0.1";
        int port = args.length >= 2 ? Integer.parseInt(args[1]) : 9000;
        SwingUtilities.invokeLater(() -> new ChatClient(host, port).setVisible(true));
    }

    private static void applyLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ReflectiveOperationException | javax.swing.UnsupportedLookAndFeelException ignored) {
            // Keep Swing default if the system look and feel is unavailable.
        }
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(760, 560));
        setSize(820, 600);
        setLocationRelativeTo(null);

        root.setBackground(PAPER);
        root.add(buildLoginPanel(), LOGIN_CARD);
        root.add(buildChatPanel(), CHAT_CARD);
        add(root);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                quit();
            }
        });
    }

    private JPanel buildLoginPanel() {
        JPanel page = new JPanel(new GridBagLayout());
        page.setBackground(PAPER);

        JPanel card = new JPanel(new GridBagLayout());
        card.setBackground(PANEL);
        card.setBorder(compoundBorder(LINE, 28, 30, 28, 30));
        card.setPreferredSize(new Dimension(460, 360));

        GridBagConstraints gbc = baseConstraints();
        JLabel title = new JLabel("Java C/S 聊天室");
        title.setFont(TITLE_FONT);
        title.setForeground(INK);
        card.add(title, gbc);

        gbc.gridy++;
        JLabel subtitle = new JLabel("连接服务器后输入账号密码，验证成功进入聊天室");
        subtitle.setFont(SUBTITLE_FONT);
        subtitle.setForeground(MUTED);
        subtitle.setBorder(BorderFactory.createEmptyBorder(4, 0, 18, 0));
        card.add(subtitle, gbc);

        gbc.gridy++;
        stylePill(connectionLabel, SOFT_BLUE, BRAND);
        card.add(connectionLabel, gbc);

        gbc.gridy++;
        card.add(labeledField("用户名", usernameField), gbc);

        gbc.gridy++;
        card.add(labeledField("密码", passwordField), gbc);

        gbc.gridy++;
        JPanel actionRow = new JPanel(new BorderLayout(12, 0));
        actionRow.setOpaque(false);
        loginStatusLabel.setFont(SUBTITLE_FONT);
        loginStatusLabel.setForeground(MUTED);
        JButton loginButton = primaryButton("登录");
        loginButton.addActionListener(e -> login());
        actionRow.add(loginStatusLabel, BorderLayout.CENTER);
        actionRow.add(loginButton, BorderLayout.EAST);
        actionRow.setBorder(BorderFactory.createEmptyBorder(14, 0, 0, 0));
        card.add(actionRow, gbc);

        page.add(card);
        return page;
    }

    private JPanel buildChatPanel() {
        JPanel page = new JPanel(new BorderLayout(0, 0));
        page.setBackground(PAPER);
        page.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        JPanel header = new JPanel(new BorderLayout(12, 4));
        header.setOpaque(false);
        JLabel title = new JLabel("聊天室");
        title.setFont(TITLE_FONT);
        title.setForeground(INK);
        JLabel hint = new JLabel("普通文本群聊，@用户名 私聊，@@命令 执行系统命令，回车发送");
        hint.setFont(SUBTITLE_FONT);
        hint.setForeground(MUTED);
        JPanel titleGroup = new JPanel(new BorderLayout());
        titleGroup.setOpaque(false);
        titleGroup.add(title, BorderLayout.NORTH);
        titleGroup.add(hint, BorderLayout.SOUTH);
        stylePill(anonymousLabel, SOFT_BLUE, BRAND);
        header.add(titleGroup, BorderLayout.WEST);
        header.add(anonymousLabel, BorderLayout.EAST);
        page.add(header, BorderLayout.NORTH);

        chatArea.setEditable(false);
        chatArea.setLineWrap(true);
        chatArea.setWrapStyleWord(true);
        chatArea.setFont(BODY_FONT);
        chatArea.setForeground(INK);
        chatArea.setBackground(PANEL);
        chatArea.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        chatArea.setMargin(new Insets(10, 10, 10, 10));
        JScrollPane scrollPane = new JScrollPane(chatArea);
        scrollPane.setBorder(BorderFactory.createLineBorder(LINE));
        scrollPane.getViewport().setBackground(PANEL);
        page.add(scrollPane, BorderLayout.CENTER);

        JPanel south = new JPanel(new BorderLayout(0, 10));
        south.setOpaque(false);
        south.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        south.add(buildToolBar(), BorderLayout.NORTH);
        south.add(buildInputBar(), BorderLayout.SOUTH);
        page.add(south, BorderLayout.SOUTH);

        inputField.addActionListener(e -> sendInput());
        return page;
    }

    private JPanel buildToolBar() {
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        tools.setOpaque(false);

        JButton listButton = secondaryButton("在线用户");
        listButton.addActionListener(e -> send(Protocol.encode(Protocol.LIST)));
        JButton anonymousButton = secondaryButton("切换匿名");
        anonymousButton.addActionListener(e -> toggleAnonymous());
        JButton clearButton = secondaryButton("清屏");
        clearButton.addActionListener(e -> clearChat());
        JButton quitButton = secondaryButton("退出");
        quitButton.addActionListener(e -> quit());

        tools.add(listButton);
        tools.add(anonymousButton);
        tools.add(clearButton);
        tools.add(quitButton);
        return tools;
    }

    private JPanel buildInputBar() {
        JPanel inputBar = new JPanel(new BorderLayout(10, 0));
        inputBar.setBackground(PANEL);
        inputBar.setBorder(compoundBorder(LINE, 10, 12, 10, 12));

        JLabel prompt = new JLabel("chat>");
        prompt.setFont(MONO_FONT);
        prompt.setForeground(BRAND);
        inputField.setFont(BODY_FONT);
        inputField.setForeground(INK);
        inputField.setCaretColor(BRAND);
        inputField.setBackground(PANEL);
        inputField.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        inputField.setToolTipText("输入普通消息、@用户名 私聊，或 @@list 等命令");

        JButton sendButton = primaryButton("发送");
        sendButton.setPreferredSize(new Dimension(94, 44));
        sendButton.addActionListener(e -> sendInput());

        inputBar.add(prompt, BorderLayout.WEST);
        inputBar.add(inputField, BorderLayout.CENTER);
        inputBar.add(sendButton, BorderLayout.EAST);
        return inputBar;
    }

    private JPanel labeledField(String labelText, JTextField field) {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        JLabel label = new JLabel(labelText);
        label.setFont(LABEL_FONT);
        label.setForeground(INK);
        field.setFont(BODY_FONT);
        field.setBorder(compoundBorder(LINE, 9, 11, 9, 11));
        panel.add(label, BorderLayout.NORTH);
        panel.add(field, BorderLayout.CENTER);
        return panel;
    }

    private JButton primaryButton(String text) {
        StyledButton button = new StyledButton(text, BRAND, BRAND_DARK, Color.WHITE, null);
        button.setPreferredSize(new Dimension(96, 40));
        return button;
    }

    private JButton secondaryButton(String text) {
        StyledButton button = new StyledButton(text, PANEL, SOFT_BLUE_HOVER, INK, LINE_STRONG);
        button.setPreferredSize(new Dimension(112, 40));
        return button;
    }

    private static Border compoundBorder(Color lineColor, int top, int left, int bottom, int right) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(lineColor),
                BorderFactory.createEmptyBorder(top, left, bottom, right)
        );
    }

    private static GridBagConstraints baseConstraints() {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1;
        gbc.insets = new Insets(0, 0, 0, 0);
        return gbc;
    }

    private static void stylePill(JLabel label, Color background, Color foreground) {
        label.setOpaque(true);
        label.setBackground(background);
        label.setForeground(foreground);
        label.setFont(LABEL_FONT);
        label.setBorder(BorderFactory.createEmptyBorder(7, 12, 7, 12));
    }

    private void connect() {
        try {
            socket = new Socket(host, port);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
            connectionLabel.setText("已连接 " + host + ":" + port);

            Thread readerThread = new Thread(this::readServerMessages, "chat-client-reader");
            readerThread.setDaemon(true);
            readerThread.start();
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "连接服务器失败：" + e.getMessage(), "连接失败", JOptionPane.ERROR_MESSAGE);
            loginStatusLabel.setText("服务器未连接，请先启动服务器");
            connectionLabel.setText("未连接 " + host + ":" + port);
        }
    }

    private void login() {
        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());
        if (out == null || socket == null || socket.isClosed() || !socket.isConnected()) {
            loginStatusLabel.setText("服务器未连接，请先启动服务器");
            loginStatusLabel.setForeground(new Color(185, 28, 28));
            return;
        }
        if (username.isEmpty() || password.isEmpty()) {
            loginStatusLabel.setText("用户名和密码不能为空");
            loginStatusLabel.setForeground(new Color(185, 28, 28));
            return;
        }
        loginStatusLabel.setText("正在验证...");
        loginStatusLabel.setForeground(MUTED);
        send(Protocol.encode(Protocol.AUTH, username, password));
    }

    private void readServerMessages() {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                NetworkMessage message = Protocol.decode(line);
                SwingUtilities.invokeLater(() -> handleServerMessage(message));
            }
        } catch (IOException e) {
            SwingUtilities.invokeLater(() -> appendChat("[系统] 与服务器断开连接。"));
        }
    }

    private void handleServerMessage(NetworkMessage message) {
        switch (message.type()) {
            case Protocol.AUTH_OK -> {
                openHistoryWriter();
                appendChat("[系统] " + message.fieldOrDefault(0, "登录成功。"));
                cards.show(root, CHAT_CARD);
                inputField.requestFocusInWindow();
            }
            case Protocol.AUTH_FAIL -> {
                loginStatusLabel.setForeground(new Color(185, 28, 28));
                loginStatusLabel.setText(message.fieldOrDefault(0, "登录失败"));
            }
            case Protocol.CHAT ->
                    appendChat(message.fieldOrDefault(0, "未知用户") + "： " + message.fieldOrDefault(1, ""));
            case Protocol.PRIVATE_CHAT ->
                    appendChat("[私聊] " + message.fieldOrDefault(0, "未知用户") + "： " + message.fieldOrDefault(1, ""));
            case Protocol.SYSTEM ->
                    appendChat("[系统] " + message.fieldOrDefault(0, ""));
            case Protocol.USER_LIST ->
                    appendChat("[在线用户] " + message.fieldOrDefault(0, ""));
            default ->
                    appendChat("[系统] 收到未知消息：" + message.type());
        }
    }

    private void sendInput() {
        String text = inputField.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        inputField.setText("");
        ChatInput input = ChatParser.parse(text);
        switch (input.kind()) {
            case BROADCAST ->
                    send(Protocol.encode(Protocol.BROADCAST, input.content(), Boolean.toString(anonymous)));
            case PRIVATE ->
                    send(Protocol.encode(Protocol.PRIVATE, input.target(), input.content(), Boolean.toString(anonymous)));
            case COMMAND ->
                    handleCommand(input.command());
        }
    }

    private void handleCommand(String command) {
        switch (command) {
            case "list" -> send(Protocol.encode(Protocol.LIST));
            case "quit" -> quit();
            case "showanonymous" -> appendChat("[系统] 当前聊天方式：" + (anonymous ? "匿名" : "实名"));
            case "anonymous" -> toggleAnonymous();
            case "clear" -> clearChat();
            default -> appendChat("[系统] 未知命令，可用命令：list, quit, showanonymous, anonymous, clear");
        }
    }

    private void toggleAnonymous() {
        anonymous = !anonymous;
        anonymousLabel.setText("当前：" + (anonymous ? "匿名聊天" : "实名聊天"));
        appendChat("[系统] 已切换为" + (anonymous ? "匿名聊天。" : "实名聊天。"));
    }

    private void appendChat(String text) {
        chatArea.append(text + System.lineSeparator());
        chatArea.setCaretPosition(chatArea.getDocument().getLength());
        if (historyWriter != null) {
            try {
                historyWriter.append(text);
            } catch (IOException ignored) {
                historyWriter = null;
            }
        }
    }

    private void clearChat() {
        chatArea.setText("");
        appendChat("[系统] 聊天窗口已清空。");
    }

    private void openHistoryWriter() {
        if (historyWriter != null) {
            return;
        }
        try {
            historyWriter = ChatHistoryWriter.open(Path.of("chat_history"), usernameField.getText().trim());
        } catch (IOException e) {
            appendChat("[系统] 聊天记录文件创建失败：" + e.getMessage());
        }
    }

    private void send(String line) {
        if (out != null) {
            out.println(line);
        }
    }

    private void quit() {
        send(Protocol.encode(Protocol.QUIT));
        if (historyWriter != null) {
            try {
                historyWriter.close();
            } catch (IOException ignored) {
            }
            historyWriter = null;
        }
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
        dispose();
    }

    private static final class StyledButton extends JButton {
        private final Color fill;
        private final Color hoverFill;
        private final Color textColor;
        private final Color stroke;

        private StyledButton(String text, Color fill, Color hoverFill, Color textColor, Color stroke) {
            super(text);
            this.fill = fill;
            this.hoverFill = hoverFill;
            this.textColor = textColor;
            this.stroke = stroke;
            setFont(LABEL_FONT);
            setForeground(textColor);
            setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color currentFill = getModel().isRollover() ? hoverFill : fill;
                if (!isEnabled()) {
                    currentFill = new Color(226, 232, 240);
                    setForeground(new Color(148, 163, 184));
                } else {
                    setForeground(textColor);
                }
                g2.setColor(currentFill);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                if (stroke != null) {
                    g2.setColor(stroke);
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                }
            } finally {
                g2.dispose();
            }
            super.paintComponent(g);
        }
    }
}
