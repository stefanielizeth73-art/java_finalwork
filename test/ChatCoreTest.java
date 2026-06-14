import chat.common.ChatInput;
import chat.common.ChatParser;
import chat.client.ChatHistoryWriter;
import chat.server.UserStore;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

public class ChatCoreTest {
    public static void main(String[] args) throws Exception {
        testUserStoreLoadsAndAuthenticates();
        testChatInputParser();
        testChatHistoryWriterAppendsUtf8Lines();
        System.out.println("ALL CORE TESTS PASSED");
    }

    private static void testUserStoreLoadsAndAuthenticates() throws Exception {
        Path userFile = Files.createTempFile("chat-users", ".txt");
        Files.write(userFile, List.of(
                "alice=123456",
                "bob=abcdef",
                "# comment",
                "",
                "carol = qwerty"
        ), StandardCharsets.UTF_8);

        UserStore store = UserStore.load(userFile);

        assertTrue(store.authenticate("alice", "123456"), "alice should authenticate");
        assertTrue(store.authenticate("carol", "qwerty"), "spaces around user records should be ignored");
        assertFalse(store.authenticate("alice", "bad"), "wrong password should fail");
        assertFalse(store.authenticate("missing", "123456"), "unknown user should fail");
        assertEquals(List.of("alice", "bob", "carol"), store.listAllUsers(), "users should be listed in file order");
    }

    private static void testChatInputParser() {
        ChatInput broadcast = ChatParser.parse("hello everyone");
        assertEquals(ChatInput.Kind.BROADCAST, broadcast.kind(), "plain text should be broadcast");
        assertEquals("hello everyone", broadcast.content(), "broadcast content should be preserved");

        ChatInput privateMessage = ChatParser.parse("@alice hi");
        assertEquals(ChatInput.Kind.PRIVATE, privateMessage.kind(), "@name should be private message");
        assertEquals("alice", privateMessage.target(), "private target should be parsed");
        assertEquals("hi", privateMessage.content(), "private content should be parsed");

        ChatInput command = ChatParser.parse("@@list");
        assertEquals(ChatInput.Kind.COMMAND, command.kind(), "@@ prefix should be command");
        assertEquals("list", command.command(), "command should strip @@ prefix");

        ChatInput clearCommand = ChatParser.parse("@@clear");
        assertEquals(ChatInput.Kind.COMMAND, clearCommand.kind(), "@@clear should be command");
        assertEquals("clear", clearCommand.command(), "clear command should be parsed");

        ChatInput emptyPrivate = ChatParser.parse("@bob");
        assertEquals(ChatInput.Kind.PRIVATE, emptyPrivate.kind(), "target-only private message is still private");
        assertEquals("", emptyPrivate.content(), "missing private body should become empty string");
    }

    private static void testChatHistoryWriterAppendsUtf8Lines() throws Exception {
        Path historyDir = Files.createTempDirectory("chat-history-test");
        ChatHistoryWriter writer = ChatHistoryWriter.open(historyDir, "alice");

        writer.append("alice：你好");
        writer.append("[系统] 已切换为匿名聊天。");
        writer.close();

        List<Path> files;
        try (Stream<Path> stream = Files.list(historyDir)) {
            files = stream.toList();
        }
        assertEquals(1, files.size(), "history writer should create one file");

        String content = Files.readString(files.get(0), StandardCharsets.UTF_8);
        assertContains(content, "alice：你好", "history should keep chat text in UTF-8");
        assertContains(content, "[系统] 已切换为匿名聊天。", "history should append later lines");

        Files.deleteIfExists(files.get(0));
        Files.deleteIfExists(historyDir);
    }

    private static void assertTrue(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }

    private static void assertFalse(boolean value, String message) {
        if (value) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (!expected.equals(actual)) {
            throw new AssertionError(message + " expected=[" + expected + "] actual=[" + actual + "]");
        }
    }

    private static void assertContains(String text, String expectedPart, String message) {
        if (!text.contains(expectedPart)) {
            throw new AssertionError(message + " expected part=[" + expectedPart + "] actual=[" + text + "]");
        }
    }
}
