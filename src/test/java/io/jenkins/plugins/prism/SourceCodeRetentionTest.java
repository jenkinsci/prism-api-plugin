package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import edu.hm.hafner.util.FilteredLog;
import hudson.model.Run;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Tests the class {@link SourceCodeRetention}.
 *
 * @author Ullrich Hafner
 */
class SourceCodeRetentionTest {
    private static final String DIRECTORY = "coverage-sources";

    /**
     * Verifies that the directory of all previous builds is deleted if the retention is LAST_BUILD or NEVER.
     *
     * @param retention
     *         the retention that deletes the files of previous builds
     * @param first
     *         the folder of the first build
     * @param second
     *         the folder of the second build
     * @param third
     *         the folder of the third build
     *
     * @throws IOException
     *         if the files could not be created
     */
    @ParameterizedTest
    @EnumSource(names = {"LAST_BUILD", "NEVER"})
    void shouldDeleteDirectoryOfPreviousBuilds(
            final SourceCodeRetention retention,
            @TempDir final Path first,
            @TempDir final Path second,
            @TempDir final Path third)
            throws IOException {
        createSourceFile(first);
        createSourceFile(second);
        createSourceFile(third);
        var current = createBuilds(first, second, third);

        var log = new FilteredLog("Errors");
        retention.cleanup(current, DIRECTORY, log);

        assertThat(first.resolve(DIRECTORY)).doesNotExist();
        assertThat(second.resolve(DIRECTORY)).doesNotExist();
        assertThat(third.resolve(DIRECTORY)).exists();
        assertThat(log.getInfoMessages())
                .containsExactly("Deleting source code files of build #2", "Deleting source code files of build #1");
    }

    /**
     * Verifies that no files of previous builds are deleted if the retention is EVERY_BUILD or MODIFIED.
     *
     * @param retention
     *         the retention that keeps the files of previous builds
     * @param first
     *         the folder of the first build
     * @param second
     *         the folder of the second build
     * @param third
     *         the folder of the third build
     *
     * @throws IOException
     *         if the files could not be created
     */
    @ParameterizedTest
    @EnumSource(names = {"EVERY_BUILD", "MODIFIED"})
    void shouldKeepDirectoryOfPreviousBuilds(
            final SourceCodeRetention retention,
            @TempDir final Path first,
            @TempDir final Path second,
            @TempDir final Path third)
            throws IOException {
        createSourceFile(first);
        createSourceFile(second);
        var current = createBuilds(first, second, third);

        var log = new FilteredLog("Errors");
        retention.cleanup(current, DIRECTORY, log);

        assertThat(first.resolve(DIRECTORY)).exists();
        assertThat(second.resolve(DIRECTORY)).exists();
        assertThat(log.getInfoMessages()).containsExactly("Skipping cleaning of source code files in old builds");
    }

    private void createSourceFile(final Path build) throws IOException {
        Files.createDirectories(build.resolve(DIRECTORY));
        Files.writeString(build.resolve(DIRECTORY).resolve("file.zip"), "zipped");
    }

    private Run<?, ?> createBuilds(final Path first, final Path second, final Path third) {
        Run<?, ?> firstBuild = createBuild(first, "#1");
        Run<?, ?> secondBuild = createBuild(second, "#2");
        doReturn(firstBuild).when(secondBuild).getPreviousCompletedBuild();
        Run<?, ?> thirdBuild = createBuild(third, "#3");
        doReturn(secondBuild).when(thirdBuild).getPreviousCompletedBuild();
        return thirdBuild;
    }

    private Run<?, ?> createBuild(final Path folder, final String name) {
        Run<?, ?> build = mock(Run.class);
        when(build.getRootDir()).thenReturn(folder.toFile());
        when(build.getDisplayName()).thenReturn(name);
        return build;
    }
}
