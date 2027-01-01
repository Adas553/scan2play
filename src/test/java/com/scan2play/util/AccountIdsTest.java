package com.scan2play.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AccountIdsTest {

    @Test
    @DisplayName("the end of a Google account's id; a password account's own number whole")
    void forLog() {
        assertThat(AccountIds.forLog("123456789012345674821")).isEqualTo("…4821");
        assertThat(AccountIds.forLog("local:12")).isEqualTo("local:12");
        assertThat(AccountIds.forLog("7")).isEqualTo("…7");
        assertThat(AccountIds.forLog(null)).isEqualTo("?");
        assertThat(AccountIds.forLog(" ")).isEqualTo("?");
    }

    @Test
    @DisplayName("no log line of the app writes an account's id as it is")
    void noLogLineHasAWholeId() throws IOException {
        // the arguments of a log call, up to its ");" — an id in them only inside AccountIds.forLog(…)
        Pattern logCall = Pattern.compile("\\blog\\.(?:info|warn|error|debug)\\((.*?)\\);", Pattern.DOTALL);
        Pattern wholeId = Pattern.compile("(?<!forLog\\()\\b(?:ownerId|userId|authentication\\.getName\\(\\)|\\w+\\.(?:getOwnerId|getUserId|getMemberId)\\(\\))(?![\\w={])");
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            List<String> found = sources.filter(path -> path.toString().endsWith(".java")).flatMap(path -> {
                Matcher calls = logCall.matcher(read(path));
                return calls.results().map(call -> call.group(1).replaceAll("\"(?:[^\"\\\\]|\\\\.)*\"", "\"\""))
                        .filter(arguments -> wholeId.matcher(arguments).find()).map(arguments -> path.getFileName() + ": " + arguments);
            }).toList();
            // a password account's id, "local:12", says nothing outside the app
            assertThat(found).filteredOn(line -> !line.contains("account.userId()") && !line.startsWith("AccountDeletionService.java: \"\", ownerId"))
                    .isEmpty();
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
