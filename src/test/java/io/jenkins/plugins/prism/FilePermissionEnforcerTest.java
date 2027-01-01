package io.jenkins.plugins.prism;

import static hudson.Functions.*;
import static org.assertj.core.api.Assertions.*;
import static org.assertj.core.api.Assumptions.*;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import hudson.FilePath;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junitpioneer.jupiter.Issue;

/**
 * Tests the class {@link FilePermissionEnforcer}.
 *
 * @author Ullrich Hafner
 */
@SuppressFBWarnings(
        value = "DMI_HARDCODED_ABSOLUTE_FILENAME",
        justification = "In tests we need to use fake absolute paths")
class FilePermissionEnforcerTest {
    private static final FilePath WORKSPACE_UNIX = new FilePath(new File("/workspace"));
    private static final FilePath WORKSPACE_WINDOWS = new FilePath(new File("C:\\workspace"));

    @Test
    void shouldComparePathsOnUnix() {
        assumeThat(isWindows()).isFalse();

        FilePermissionEnforcer validator = new FilePermissionEnforcer();
        assertThat(validator.isInWorkspace("/a/b.c", WORKSPACE_UNIX, "/a")).isTrue();
        assertThat(validator.isInWorkspace("/a/b.c", WORKSPACE_UNIX, "/")).isTrue();

        assertThat(validator.isInWorkspace("/a/b.c", WORKSPACE_UNIX, "/a/b")).isFalse();
        assertThat(validator.isInWorkspace("/b/a/b.c", WORKSPACE_UNIX, "/a")).isFalse();
    }

    @Test
    @Issue("JENKINS-72628")
    void shouldFollowSymbolicLinks() throws IOException {
        try {
            var workspace = Files.createTempDirectory("workspace");
            workspace.toFile().deleteOnExit();
            var link = Files.createSymbolicLink(workspace.resolve("link"), workspace);

            FilePermissionEnforcer validator = new FilePermissionEnforcer();
            assertThat(validator.resolveWorkspace(new FilePath(link.toFile()))).isEqualTo(workspace.toString());
            assertThat(validator.isInWorkspace(
                            workspace + "/something.txt", new FilePath(workspace.toFile()), Set.of()))
                    .isTrue();
            assertThat(validator.isInWorkspace(workspace + "/something.txt", new FilePath(link.toFile()), Set.of()))
                    .isTrue();
        } catch (FileSystemException e) {
            // Symbolic links are not supported on this platform
        }
    }

    @Test
    void shouldAllowExistingFilesInTemporaryWorkspace(@TempDir final Path workspace) throws IOException {
        // On Windows, the path of the temporary folder might contain short names (e.g., RUNNER~1)
        var file = Files.createFile(workspace.resolve("file.txt"));

        FilePermissionEnforcer validator = new FilePermissionEnforcer();
        assertThat(validator.isInWorkspace(file.toString(), new FilePath(workspace.toFile())))
                .isTrue();
        assertThat(validator.isInWorkspace(
                        workspace.resolve("missing.txt").toString(), new FilePath(workspace.toFile())))
                .isTrue();
    }

    @Test
    void shouldAllowExistingFilesIfWorkspaceIsNotTheRealPath(@TempDir final Path folder) throws IOException {
        var workspace = Files.createDirectory(folder.resolve("workspace"));
        var file = Files.createFile(workspace.resolve("file.txt"));
        var outside = Files.createFile(folder.resolve("outside.txt"));

        var alias = folder.resolve("WORKSPACE");
        assumeThat(alias).as("File system is case-insensitive").exists();

        FilePermissionEnforcer validator = new FilePermissionEnforcer();
        assertThat(validator.isInWorkspace(file.toString(), new FilePath(alias.toFile())))
                .isTrue();
        assertThat(validator.isInWorkspace(outside.toString(), new FilePath(alias.toFile())))
                .isFalse();
    }

    @Test
    void shouldAllowWorkspaceByDefaultOnUnix() {
        assumeThat(isWindows()).isFalse();

        FilePermissionEnforcer validator = new FilePermissionEnforcer();
        assertThat(validator.isInWorkspace("/workspace/b.c", WORKSPACE_UNIX, "/a"))
                .isTrue();
        assertThat(validator.isInWorkspace("/b/workspace/b.c", WORKSPACE_UNIX, "/a"))
                .isFalse();
        assertThat(validator.isInWorkspace("b.c", WORKSPACE_UNIX, "/a")).isFalse();
    }

    @Test
    @Issue("JENKINS-63782")
    void shouldComparePathsCaseInsensitiveOnWindows() {
        assumeThat(isWindows()).isTrue();

        FilePermissionEnforcer validator = new FilePermissionEnforcer();

        assertThat(validator.isInWorkspace("C:\\a\\b.c", WORKSPACE_WINDOWS, "C:\\a"))
                .isTrue();
        assertThat(validator.isInWorkspace("C:\\a\\b.c", WORKSPACE_WINDOWS, "C:\\"))
                .isTrue();
        assertThat(validator.isInWorkspace("C:\\a\\b.c", WORKSPACE_WINDOWS, "C:\\A"))
                .isTrue();
        assertThat(validator.isInWorkspace("C:\\A\\b.c", WORKSPACE_WINDOWS, "C:\\a"))
                .isTrue();
        assertThat(validator.isInWorkspace("c:\\a\\b.c", WORKSPACE_WINDOWS, "C:\\a"))
                .isTrue();

        assertThat(validator.isInWorkspace("c:\\a\\b.c", WORKSPACE_WINDOWS, "C:\\b"))
                .isFalse();
    }

    @Test
    void shouldAllowWorkspaceByDefaultOnWindows() {
        assumeThat(isWindows()).isTrue();

        FilePermissionEnforcer validator = new FilePermissionEnforcer();
        assertThat(validator.isInWorkspace("C:\\workspace\\b.c", WORKSPACE_WINDOWS, "C:\\a"))
                .isTrue();
        assertThat(validator.isInWorkspace("C:\\a\\workspace\\b.c", WORKSPACE_WINDOWS, "C:\\b"))
                .isFalse();
        assertThat(validator.isInWorkspace("b.c", WORKSPACE_WINDOWS, "C:\\a")).isFalse();
    }
}
