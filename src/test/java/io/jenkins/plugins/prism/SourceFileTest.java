package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import nl.jqno.equalsverifier.EqualsVerifier;
import nl.jqno.equalsverifier.Warning;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link SourceFile}.
 */
class SourceFileTest {
    private static final String PATH = "src/main/java/Hello.java";

    @Test
    void shouldObeyEqualsContract() {
        EqualsVerifier.forClass(SourceFile.class)
                .usingGetClass()
                .suppress(Warning.NULL_FIELDS)
                .verify();
    }

    @Test
    void shouldKeepMetadataIfOtherFileHasNoContent() {
        var file = createFile("module", "hash", "Hello.java", "coverage");
        var other = createFile("other", "", "java/Hello.java", "warnings");

        var merged = file.merge(other);

        assertThat(merged.getModule()).isEqualTo("module");
        assertThat(merged.getContentHash()).isEqualTo("hash");
        assertThat(merged.getAliases()).containsExactly("Hello.java", "java/Hello.java");
        assertThat(merged.getConsumers()).containsExactly("coverage", "warnings");
    }

    @Test
    void shouldUseMetadataOfOtherFileIfContentHasChanged() {
        var file = createFile("module", "hash", "Hello.java", "coverage");
        var other = createFile("other", "changed", "java/Hello.java", "warnings");

        var merged = file.merge(other);

        assertThat(merged.getModule()).isEqualTo("other");
        assertThat(merged.getContentHash()).isEqualTo("changed");
        assertThat(merged.getAliases()).containsExactly("Hello.java", "java/Hello.java");
        assertThat(merged.getConsumers()).containsExactly("coverage", "warnings");
        assertThat(merged).hasToString(PATH);
    }

    private SourceFile createFile(final String module, final String hash, final String alias, final String consumer) {
        return new SourceFile(PATH, module, "edu.hm", 10, hash, List.of(alias), List.of(consumer));
    }
}
