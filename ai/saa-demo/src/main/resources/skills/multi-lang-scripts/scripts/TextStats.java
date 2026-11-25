import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * text_stats — 统计文本文件的行数、单词数、字符数、字节数（wc 风格输出）。
 *
 * <p>用法（JDK 11+ 单文件源码直接运行）:
 * <pre>java TextStats.java &lt;文件路径&gt;</pre>
 *
 * <p>口径（与 multi-lang-scripts 技能中其他语言版本保持一致）:
 * <ul>
 *     <li>行数   = 换行符个数; 文件非空且末字符不是换行符时, 末行 +1</li>
 *     <li>单词数 = 连续非空白字符为 1 个单词</li>
 *     <li>字符数 = Unicode 字符个数（含换行符）</li>
 *     <li>字节数 = 文件的总字节数</li>
 * </ul>
 */
public class TextStats {

    public static void main(String[] args) {
        if (args.length != 1) {
            System.err.println("用法: java TextStats.java <文件路径>");
            System.exit(1);
        }

        Path path = Path.of(args[0]);
        try {
            byte[] data = Files.readAllBytes(path);
            String text = new String(data, StandardCharsets.UTF_8);

            int lines = countLines(text);
            int words = countWords(text);
            int chars = text.codePointCount(0, text.length());
            long byteCount = data.length;

            System.out.printf("%7d %7d %7d %7d %s%n", lines, words, chars, byteCount, path);
        } catch (Exception e) {
            System.err.println("错误: 无法读取文件 " + path + ": " + e.getMessage());
            System.exit(1);
        }
    }

    private static int countLines(String text) {
        int lines = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines++;
            }
        }
        if (!text.isEmpty() && !text.endsWith("\n")) {
            lines++;
        }
        return lines;
    }

    private static int countWords(String text) {
        int words = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                if (!inWord) {
                    words++;
                }
                inWord = true;
            } else {
                inWord = false;
            }
        }
        return words;
    }
}
