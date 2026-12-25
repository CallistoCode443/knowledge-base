package io.github.callistocode443.knowledgebase;

import io.github.callistocode443.knowledgebase.common.exception.ApiException;
import io.github.callistocode443.knowledgebase.markdown.MarkdownParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarkdownParserTest {
    private final MarkdownParser parser = new MarkdownParser();

    @Test
    void separatesFieldsAndResolvesTitle() {
        String body = "# Привет **World**\n\nHello мир\n## Code\n~~~java\nint x;\n~~~";
        var fields = parser.extract(body);
        assertThat(fields.headings()).containsExactly("Привет World", "Code");
        assertThat(fields.text()).isEqualTo("Hello мир");
        assertThat(fields.code()).isEqualTo("int x;");
        String source = "\uFEFF---\r\ntitle: YAML\r\n---\r\n" + body;
        assertThat(parser.read(source, "JSON", null).title()).isEqualTo("JSON");
        assertThat(parser.read(source, null, null).title()).isEqualTo("YAML");
        assertThat(parser.read(source, null, null).body()).isEqualTo(body);
        assertThat(parser.read(body, null, "File").title()).isEqualTo("Привет World");
        assertThat(parser.read("## test", null, "File").title()).isEqualTo("File");
        assertThat(parser.read("", null, null).title()).isEqualTo("Без названия");
    }

    @Test
    void rejectsMalformedMetadata() {
        for (String yaml : new String[]{"---\nx", "---\ntags: [\n---", "---\ntitle: a\ntitle: b\n---",
                "---\ntags: abc\n---", "---\ntitle: !!java.lang.String x\n---"}) {
            assertThatThrownBy(() -> parser.read(yaml, null, null)).as(yaml).isInstanceOf(ApiException.class);
        }
    }

    @Test
    void disablesRemoteImagesRawHtmlAndUnsafeProtocols() {
        var html = parser.render("<script>alert(1)</script>\n\n[x](javascript:alert) ![photo](https://bad.org)"
                + " [ok](https://example.com)");
        assertThat(html).doesNotContain("<script", "javascript:", "<img", "bad.org").contains("https://example.com");
    }
}
