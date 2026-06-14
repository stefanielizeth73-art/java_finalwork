package chat.client;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 客户端本地聊天记录写入器。
 */
public final class ChatHistoryWriter implements Closeable {
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final DateTimeFormatter LINE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BufferedWriter writer;

    private ChatHistoryWriter(BufferedWriter writer) {
        this.writer = writer;
    }

    public static ChatHistoryWriter open(Path historyDir, String username) throws IOException {
        Files.createDirectories(historyDir);
        String safeUser = username == null || username.isBlank() ? "unknown" : username.replaceAll("[^a-zA-Z0-9_-]", "_");
        String fileName = safeUser + "_" + LocalDateTime.now().format(FILE_TIME) + ".txt";
        BufferedWriter writer = Files.newBufferedWriter(historyDir.resolve(fileName), StandardCharsets.UTF_8);
        return new ChatHistoryWriter(writer);
    }

    public void append(String text) throws IOException {
        writer.write("[" + LocalDateTime.now().format(LINE_TIME) + "] " + text);
        writer.newLine();
        writer.flush();
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }
}
