package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.assertThat;

import edu.hm.hafner.util.FilteredLog;
import hudson.model.FreeStyleProject;
import io.jenkins.plugins.util.IntegrationTestWithJenkinsPerTest;
import java.io.IOException;
import java.util.List;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;

/**
 * Tests the class {@link SourceStore} with an agent, so that the files are transferred using a remoting channel.
 *
 * @author Ullrich Hafner
 */
class SourceStoreITest extends IntegrationTestWithJenkinsPerTest {
    private static final String JAVA_FILE = "src/main/java/edu/hm/Hello.java";
    private static final String JAVA_CONTENT = "package edu.hm;\n\nclass Hello {\n}\n";
    private static final String README = "README.md";

    /**
     * Verifies that the files of the workspace on an agent are stored in the build folder of the controller, and that
     * the files of the previous build are removed if the retention is {@link SourceCodeRetention#LAST_BUILD}.
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldStoreFilesOfAgent() throws Exception {
        var agent = createAgent("agent");
        FreeStyleProject project = createFreeStyleProject();
        createFileInAgentWorkspace(agent, project, JAVA_FILE, JAVA_CONTENT);
        createFileInAgentWorkspace(agent, project, README, "# Readme");
        var workspace = getAgentWorkspace(agent, project);

        var first = buildSuccessfully(project);
        var options = new CollectOptions.Builder("warnings", "java").build();
        var log = new FilteredLog("Errors");
        var files = SourceStore.of(first)
                .collect(first, workspace, List.of(JAVA_FILE, README, "missing.txt"), options, log);

        assertThat(log.getErrorMessages()).isEmpty();
        assertThat(files).containsOnlyKeys(JAVA_FILE, README);
        assertThat(files.get(JAVA_FILE).getPackageName()).isEqualTo("edu.hm");
        assertThat(read(SourceStore.of(first), files.get(JAVA_FILE))).isEqualTo(JAVA_CONTENT);

        var second = buildSuccessfully(project);
        SourceStore.of(second).collect(second, workspace, List.of(JAVA_FILE), options, log);

        assertThat(SourceStore.of(first).isEmpty()).isTrue();
        assertThat(first.getRootDir().toPath().resolve(SourceStore.FOLDER)).doesNotExist();
        assertThat(SourceStore.of(second).getFiles())
                .extracting(SourceFile::getPath)
                .containsExactly(JAVA_FILE);
    }

    /**
     * Verifies that the maximum size of the global configuration is used.
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldSkipLargeFiles() throws Exception {
        var agent = createAgent("agent");
        FreeStyleProject project = createFreeStyleProject();
        createFileInAgentWorkspace(agent, project, "large.txt", "a".repeat(1024 * 1024 + 1));
        PrismConfiguration.getInstance().setMaximumSourceFileSize(1);

        var build = buildSuccessfully(project);
        var log = new FilteredLog("Errors");
        var files = SourceStore.of(build)
                .collect(
                        build,
                        getAgentWorkspace(agent, project),
                        List.of("large.txt"),
                        new CollectOptions.Builder("warnings", "").build(),
                        log);

        assertThat(files).isEmpty();
        assertThat(log.getErrorMessages())
                .anySatisfy(message -> assertThat(message).contains("large.txt", "larger than 1048576 bytes"));
    }

    private String read(final SourceStore store, final SourceFile file) throws IOException {
        try (var reader = store.openReader(file)) {
            return IOUtils.toString(reader);
        }
    }
}
