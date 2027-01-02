package com.scan2play.template;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code src/test/browser/run.py} names the tests that write the pages its scenarios open. One missing there shows only where the pages
 * are written anew — on GitHub: {@code tools/check.py browser} opens the pages the whole unit suite has left.
 */
class BrowserTestsPagesTest {

    private static final Path BROWSER = Path.of("src", "test", "browser");

    private static Set<String> found(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(result -> result.group(1)).collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<Path> files(Path under, String suffix) throws IOException {
        try (Stream<Path> all = Files.walk(under)) {
            return all.filter(file -> file.toString().endsWith(suffix)).toList();
        }
    }

    @Test
    void theRunnerRendersEveryPageAScenarioOpens() throws IOException {
        Matcher tests = Pattern.compile("-Dtest=([\\w,]+)").matcher(Files.readString(BROWSER.resolve("run.py")));
        assertThat(tests.find()).isTrue();
        List<String> rendered = List.of(tests.group(1).split(","));
        Set<String> opened = new TreeSet<>();
        for (Path scenarios : files(BROWSER.resolve("scenarios"), ".js")) {
            opened.addAll(found(Pattern.compile("\\bpage: '([\\w-]+)'"), Files.readString(scenarios)));
        }
        assertThat(opened).contains("new-party", "guest");

        Set<String> missing = new TreeSet<>();
        for (Path test : files(Path.of("src", "test", "java"), "Test.java")) {
            String name = test.getFileName().toString().replace(".java", "");
            String source = Files.readString(test);
            if (!rendered.contains(name) && source.contains("browser-harness")
                    && found(Pattern.compile("\"([\\w-]+)\\.html\""), source).stream().anyMatch(opened::contains)) {
                missing.add(name);
            }
        }
        assertThat(missing).as("tests to add to -Dtest= in src/test/browser/run.py").isEmpty();
    }
}
