package dev.openuifx.components.content;

import dev.openuifx.OpenUIView;
import dev.openuifx.StandardLibrary;
import dev.openuifx.components.StandardComponents;
import javafx.scene.Scene;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.stream.Collectors;

import static dev.openuifx.components.testdouble.FxTestSupport.runOnFxAndWait;
import static org.junit.jupiter.api.Assertions.*;

class CodeTokenizerTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "java|int x = 42; // ok|keyword|int",
            "kotlin|val answer = 42|keyword|val",
            "js|const n = 1.5e-3|number|1.5e-3",
            "ts|interface User {}|keyword|interface",
            "python|x = 4 // 2 # half|comment|# half",
            "json|{\"x\": true}|string|\"x\"",
            "bash|echo ok # done|comment|# done",
            "sql|SELECT * FROM t -- query|keyword|SELECT",
            "html|<div><!-- open|comment|<!-- open",
            "xml|</item>|keyword|item",
            "css|p { color: #fff; }|keyword|color",
            "go|func main() {}|punctuation|(",
            "rust|fn main() { /* open|comment|/* open",
            "unknown|x = \"// incomplete|string|\"// incomplete"
    })
    void classifiesTokensWithoutChangingSource(String language, String code, String kind, String token) {
        var tokens = CodeTokenizer.tokenize(language, code);
        assertTrue(tokens.contains(new CodeTokenizer.Token(kind, token)), tokens::toString);
        assertEquals(code, tokens.stream().map(CodeTokenizer.Token::text).collect(Collectors.joining()));
    }

    @Test void streamingReusesFlowAndTextRuns() {
        runOnFxAndWait(() -> {
            var view = new OpenUIView(StandardLibrary.load(), StandardComponents.createRegistry());
            new Scene(view, 320, 300);
            view.push("root = CodeBlock(\"java\",\"int x = 4");
            view.flush();
            var body = (TextFlow) view.lookup(".openui-codeblock-text");
            var keyword = body.lookup(".openui-code-keyword");
            var number = (Text) body.lookup(".openui-code-number");
            view.push("2;\")");
            view.flush();
            view.applyCss();
            view.layout();
            assertSame(body, view.lookup(".openui-codeblock-text"));
            assertSame(keyword, body.lookup(".openui-code-keyword"));
            assertSame(number, body.lookup(".openui-code-number"));
            assertEquals("42", number.getText());
            assertNotEquals(number.getFill(), ((Text) keyword).getFill());
            assertEquals("int x = 42;", body.getAccessibleText());
            assertEquals(body.getAccessibleText(), body.getChildren().stream()
                    .map(n -> ((Text) n).getText()).collect(Collectors.joining()));
            view.finish();
            view.flush();
            assertSame(number, body.lookup(".openui-code-number"));
        });
    }
}
