package vn.docphapluat;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class LawReadingText {
    private static final int SEGMENT_LENGTH = 650;
    private static final Pattern HEADING = Pattern.compile(
            "(?iu)^(?:Điều\\s+\\d+[a-z]?|(?:Chương|Mục|Phần|Tiểu mục)\\s+(?:[0-9]+|[ivxlcdm]+))(?=$|[\\s.:–—-])");
    private static final Pattern SPACE = Pattern.compile("\\s+");
    private static final Pattern HAS_TEXT = Pattern.compile("[\\p{L}\\p{N}]");

    private LawReadingText() {}

    static void appendBody(Element body, List<LawRepository.Block> blocks) {
        body.traverse(new NodeVisitor() {
            private final StringBuilder line = new StringBuilder();

            @Override public void head(Node node, int depth) {
                if (node instanceof TextNode) {
                    line.append(((TextNode) node).getWholeText());
                } else if (breaksParagraph(node)) {
                    appendLine();
                } else if (node.normalName().equals("td") || node.normalName().equals("th")) {
                    if (line.length() > 0) line.append(" | ");
                }
            }

            @Override public void tail(Node node, int depth) {
                if (breaksParagraph(node) || depth == 0) appendLine();
            }

            private void appendLine() {
                if (line.length() == 0) return;
                String text = SPACE.matcher(line.toString().replace('\u00a0', ' ')).replaceAll(" ").trim();
                line.setLength(0);
                if (!HAS_TEXT.matcher(text).find()) return;

                boolean heading = text.length() <= 240 && HEADING.matcher(text).find();
                for (int start = 0; start < text.length();) {
                    int end = segmentEnd(text, start);
                    blocks.add(new LawRepository.Block(text.substring(start, end).trim(), heading && start == 0));
                    start = end;
                    while (start < text.length() && text.charAt(start) == ' ') start++;
                }
            }
        });
    }

    private static boolean breaksParagraph(Node node) {
        switch (node.normalName()) {
            case "br":
            case "p":
            case "div":
            case "li":
            case "tr":
            case "h1":
            case "h2":
            case "h3":
            case "h4":
            case "h5":
            case "h6":
            case "section":
                return true;
            default:
                return false;
        }
    }

    private static int segmentEnd(String text, int start) {
        int limit = Math.min(start + SEGMENT_LENGTH, text.length());
        if (limit == text.length()) return limit;
        for (int i = limit - 1; i >= start + SEGMENT_LENGTH / 2; i--) {
            if (text.charAt(i) == '.' && text.charAt(i + 1) == ' ') return i + 1;
        }
        int space = text.lastIndexOf(' ', limit);
        if (space > start + SEGMENT_LENGTH / 2) return space;
        return Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
    }

    static List<Integer> outline(List<LawRepository.Block> blocks) {
        List<Integer> positions = new ArrayList<>();
        if (blocks.isEmpty()) return positions;
        positions.add(0);
        for (int i = 1; i < blocks.size(); i++) {
            if (blocks.get(i).heading) positions.add(i);
        }
        if (positions.size() == 1) {
            for (int i = 30; i < blocks.size(); i += 30) positions.add(i);
        }
        return positions;
    }
}
