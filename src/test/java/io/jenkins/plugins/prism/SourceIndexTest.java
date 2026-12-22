package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link SourceIndex}.
 */
class SourceIndexTest {
    @Test
    void shouldCreateEmptyIndexIfFilesAreMissing() {
        assertThat(SourceIndex.fromJson("{\"version\":1}").isEmpty()).isTrue();
    }

    @Test
    void shouldSkipEntriesWithoutPath() {
        var index = SourceIndex.fromJson("""
                {"version":1,"files":[
                  {"size":1},
                  {"path":"","size":2},
                  {"path":"src/Hello.java","size":3}
                ]}
                """);

        assertThat(index.getFiles()).singleElement().satisfies(file -> {
            assertThat(file.getPath()).isEqualTo("src/Hello.java");
            assertThat(file.getModule()).isEmpty();
            assertThat(file.getPackageName()).isEmpty();
            assertThat(file.getContentHash()).isEmpty();
            assertThat(file.getAliases()).isEmpty();
            assertThat(file.getConsumers()).isEmpty();
        });
    }

    @Test
    void shouldRejectInvalidJson() {
        assertThatThrownBy(() -> SourceIndex.fromJson("{files"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid index of source files");
    }

    @Test
    void shouldFindFileIfSuffixIsTheCompletePath() {
        var index = SourceIndex.fromJson("""
                {"version":1,"files":[{"path":"Hello.java","size":3}]}
                """);

        assertThat(index.findBySuffix("Hello.java"))
                .hasValueSatisfying(file -> assertThat(file.getPath()).isEqualTo("Hello.java"));
        assertThat(index.findBySuffix("llo.java")).isEmpty();
    }
}
