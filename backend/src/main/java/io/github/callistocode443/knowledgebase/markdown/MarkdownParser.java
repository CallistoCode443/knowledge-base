package io.github.callistocode443.knowledgebase.markdown;

import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

@Component
public class MarkdownParser {
    public static final int LIMIT = 5 * 1024 * 1024;
    private static final Pattern DELIMITER = Pattern.compile("(?m)^---[ \\t]*(?:\\r?\\n|\\z)");
    private final Parser parser = Parser.builder().build();
    private final HtmlRenderer renderer = HtmlRenderer.builder().escapeHtml(true).sanitizeUrls(true).build();

    public record Imported(String title, String body, String category, List<String> tags) {}
    public record Fields(String h1, List<String> headings, String text, String code) {}

    public Imported read(String input, String title, String filename) {
        validate(input);
        String body = input.startsWith("\uFEFF") ? input.substring(1) : input;
        Map<?, ?> metadata = Map.of();
        var delimiter = DELIMITER.matcher(body);
        if (delimiter.lookingAt()) {
            int start = delimiter.end();
            if (!delimiter.find(start)) {
                throw invalid();
            }
            metadata = yaml(body.substring(start, delimiter.start()));
            body = body.substring(delimiter.end());
        }
        if (title == null) {
            title = field(metadata.get("title"));
        }
        if (title == null) {
            title = extract(body).h1();
        }
        if (title == null) {
            title = filename == null || filename.isBlank() ? "Без названия" : filename;
        }
        Object tags = metadata.get("tags");
        if (tags != null && !(tags instanceof List<?>)) {
            throw invalid();
        }
        return new Imported(title, body, field(metadata.get("category")),
                tags == null ? List.of() : ((List<?>) tags).stream().map(MarkdownParser::field).toList());
    }

    private static Map<?, ?> yaml(String source) {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(10);
        try {
            Object value = new Yaml(new SafeConstructor(options)).load(source);
            if (value == null) {
                return Map.of();
            }
            if (value instanceof Map<?, ?> map) {
                return map;
            }
        } catch (YAMLException e) {
            throw invalid();
        }
        throw invalid();
    }

    private static String field(Object value) {
        if (value == null || value instanceof String) {
            return (String) value;
        }
        throw invalid();
    }

    public Fields extract(String body) {
        var visitor = new Collector();
        parser.parse(body).accept(visitor);
        return new Fields(visitor.h1, List.copyOf(visitor.headings), visitor.text.toString().strip(),
                visitor.code.toString().strip());
    }

    private static class Collector extends AbstractVisitor {
        private final List<String> headings = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private final StringBuilder code = new StringBuilder();
        private String h1;

        @Override
        public void visit(Heading heading) {
            int start = text.length();
            visitChildren(heading);
            String label = text.substring(start).strip();
            text.setLength(start);
            if (!label.isEmpty()) {
                headings.add(label);
                if (heading.getLevel() == 1 && h1 == null) {
                    h1 = label;
                }
            }
        }

        @Override
        public void visit(Paragraph paragraph) {
            visitChildren(paragraph);
            text.append(' ');
        }

        @Override
        public void visit(SoftLineBreak line) {
            text.append(' ');
        }

        @Override
        public void visit(HardLineBreak line) {
            text.append(' ');
        }

        @Override
        public void visit(Text node) {
            text.append(node.getLiteral());
        }

        @Override
        public void visit(Code node) {
            code.append(node.getLiteral()).append('\n');
            text.append(node.getLiteral());
        }

        @Override
        public void visit(FencedCodeBlock node) {
            code.append(node.getLiteral()).append('\n');
        }

        @Override
        public void visit(IndentedCodeBlock node) {
            code.append(node.getLiteral()).append('\n');
        }
    }

    public String render(String body) {
        validate(body);
        var root = parser.parse(body);
        root.accept(new AbstractVisitor() {
            @Override
            public void visit(Image image) {
                image.unlink();
            }

            @Override
            public void visit(Link link) {
                if (!link.getDestination().matches("(?i)(https?://|#).*")) {
                    link.setDestination("#");
                }
                visitChildren(link);
            }
        });
        return renderer.render(root);
    }

    public static void validate(String input) {
        if (input.getBytes(StandardCharsets.UTF_8).length > LIMIT) {
            throw new ApiException(HttpStatus.CONTENT_TOO_LARGE, "DOCUMENT_TOO_LARGE", "Максимум 5 МБ.");
        }
        if (input.contains("\0")) {
            throw invalid();
        }
    }

    public static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MARKDOWN", "Проверьте UTF-8 и YAML Front Matter.");
    }
}
