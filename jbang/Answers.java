///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 17+
//REPOS mavencentral
//DEPS io.github.icantcodefyi:openui-fx-components:0.7.1
//DEPS io.github.icantcodefyi:openui-fx-monid:0.7.1
//DEPS org.openjfx:javafx-base:21.0.6:${os.detected.jfxname}
//DEPS org.openjfx:javafx-graphics:21.0.6:${os.detected.jfxname}
//DEPS org.openjfx:javafx-controls:21.0.6:${os.detected.jfxname}

// Keep the sampling code in sync with the desk until it ships in the Monid artifact.
//SOURCES ../openui-fx-monid/src/main/java/dev/openuifx/monid/MonidChatTools.java
//SOURCES ../openui-fx-monid/src/main/java/dev/openuifx/monid/MonidToolFinder.java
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
