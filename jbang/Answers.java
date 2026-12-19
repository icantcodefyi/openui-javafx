///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 17+
//REPOS mavencentral
//DEPS io.github.icantcodefyi:openui-fx-components:0.6.2
//DEPS io.github.icantcodefyi:openui-fx-monid:0.6.2
//DEPS org.openjfx:javafx-base:21.0.6:${os.detected.jfxname}
//DEPS org.openjfx:javafx-graphics:21.0.6:${os.detected.jfxname}
//DEPS org.openjfx:javafx-controls:21.0.6:${os.detected.jfxname}

// Use the provider with readonly discovery until the next openui-fx-monid release.
//SOURCES ../openui-fx-monid/src/main/java/dev/openuifx/monid/MonidToolProvider.java
//SOURCES ../examples-monid/src/main/java/dev/openuifx/answers/AnswerDesk.java
//SOURCES ../examples-monid/src/main/java/dev/openuifx/answers/AnswerView.java
//SOURCES ../examples-monid/src/main/java/dev/openuifx/answers/RecordedAnswer.java
//SOURCES ../examples-monid/src/main/java/dev/openuifx/answers/Tape.java
//FILES dev/openuifx/answers/answers.css=../examples-monid/src/main/resources/dev/openuifx/answers/answers.css
//FILES dev/openuifx/answers/recorded/lisbon.json=../examples-monid/src/main/resources/dev/openuifx/answers/recorded/lisbon.json
//FILES dev/openuifx/answers/recorded/pixel.json=../examples-monid/src/main/resources/dev/openuifx/answers/recorded/pixel.json
//FILES dev/openuifx/answers/recorded/ramen.json=../examples-monid/src/main/resources/dev/openuifx/answers/recorded/ramen.json
//FILES dev/openuifx/answers/recorded/rust.json=../examples-monid/src/main/resources/dev/openuifx/answers/recorded/rust.json

import dev.openuifx.answers.AnswerDesk;

public class Answers {
    public static void main(String[] args) {
        AnswerDesk.main(args);
    }
}
