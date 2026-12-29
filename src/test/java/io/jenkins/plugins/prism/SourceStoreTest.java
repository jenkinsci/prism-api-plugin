package io.jenkins.plugins.prism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.PathUtil;
import hudson.FilePath;
import hudson.model.Run;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the class {@link SourceStore}.
 *
 * @author Ullrich Hafner
 */
class SourceStoreTest {
    private static final String JAVA_FILE = "src/main/java/edu/hm/Hello.java";
    private static final String JAVA_CONTENT = "package edu.hm;\n\nclass Hello {\n}\n";
    private static final long MAX_SIZE = 1024 * 1024;
    private static final PathUtil PATH_UTIL = new PathUtil();

    /**
     * Verifies that files of the workspace are stored once and found by their path and their aliases.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldStoreFilesOfWorkspace(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        var file = write(workspace, JAVA_FILE, JAVA_CONTENT);
        var absolute = PATH_UTIL.getAbsolutePath(file);

        var store = SourceStore.of(build);
        var files = collect(store, workspace, options("warnings", "java"), JAVA_FILE, absolute, "missing.java");

        assertThat(files).containsOnlyKeys(JAVA_FILE, absolute);
        var stored = files.get(JAVA_FILE);
        assertThat(files.get(absolute)).isEqualTo(stored);
        assertThat(stored.getPath()).isEqualTo(JAVA_FILE);
        assertThat(stored.getAliases()).containsExactly(absolute);
        assertThat(stored.getConsumers()).containsExactly("warnings:java");
        assertThat(stored.getPackageName()).isEqualTo("edu.hm");
        assertThat(stored.getSize()).isEqualTo(JAVA_CONTENT.length());
        assertThat(stored.getContentHash()).hasSize(64);
        assertThat(read(store, stored)).isEqualTo(JAVA_CONTENT);

        assertThat(store.find(JAVA_FILE)).contains(stored);
        assertThat(store.find(absolute)).contains(stored);
        assertThat(store.find("./" + JAVA_FILE)).contains(stored);
        assertThat(store.find(JAVA_FILE.replace('/', '\\'))).contains(stored);
        assertThat(store.find("missing.java")).isEmpty();
        assertThat(store.getFiles()).containsExactly(stored);

        var folder = build.resolve(SourceStore.FOLDER);
        assertThat(folder.resolve(StorePaths.getFileName(JAVA_FILE))).isRegularFile();
        assertThat(SourceIndex.fromJson(Files.readString(folder.resolve(SourceStore.INDEX)))
                        .getFiles())
                .containsExactly(stored);
        try (var children = Files.list(folder)) {
            assertThat(children).hasSize(2); // no temporary files left
        }

        Files.delete(folder.resolve(StorePaths.getFileName(JAVA_FILE)));
        assertThat(store.find(JAVA_FILE)).isEmpty();
        assertThat(store.findBySuffix("Hello.java")).isEmpty();
        assertThat(store.getFiles()).containsExactly(stored);
    }

    /**
     * Verifies that relative file names are resolved in the source directories.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldResolveFilesInSourceDirectories(@TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);

        var store = SourceStore.of(build);
        var options = new CollectOptions.Builder("coverage", "")
                .withSourceDirectories(Set.of("src/main/java"))
                .build();
        var files = collect(store, workspace, options, "edu/hm/Hello.java");

        assertThat(files).containsOnlyKeys("edu/hm/Hello.java");
        assertThat(files.get("edu/hm/Hello.java").getPath()).isEqualTo(JAVA_FILE);
        assertThat(files.get("edu/hm/Hello.java").getConsumers()).containsExactly("coverage");
        assertThat(store.find("edu/hm/Hello.java")).map(SourceFile::getPath).contains(JAVA_FILE);
    }

    /**
     * Verifies that the module of a file is detected using the Maven, Ant, or Gradle files of the workspace.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldDetectModules(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        write(workspace, "pom.xml", "<project><artifactId>parent</artifactId></project>");
        write(workspace, "maven/pom.xml", "<project><name>Maven Module</name><artifactId>maven</artifactId></project>");
        write(workspace, "ant/build.xml", "<project name=\"Ant Module\"/>");
        var maven = "maven/" + JAVA_FILE;
        var ant = "ant/" + JAVA_FILE;
        var root = "src/Root.java";
        write(workspace, maven, JAVA_CONTENT);
        write(workspace, ant, JAVA_CONTENT);
        write(workspace, root, JAVA_CONTENT);

        var store = SourceStore.of(build);
        var files = collect(store, workspace, options("warnings", ""), maven, ant, root);

        assertThat(files.get(maven).getModule()).isEqualTo("Maven Module");
        assertThat(files.get(ant).getModule()).isEqualTo("Ant Module");
        assertThat(files.get(root).getModule()).isEqualTo("parent");

        Files.delete(workspace.resolve("pom.xml"));
        var outside = "other/Other.java";
        write(workspace, outside, JAVA_CONTENT);
        var withoutModule = collect(store, workspace, options("warnings", ""), outside);

        assertThat(withoutModule.get(outside).getModule()).isEmpty();
        assertThat(SourceStore.of(build).find(maven)).map(SourceFile::getModule).contains("Maven Module");
    }

    /**
     * Verifies that the module of a file is detected if the path of the workspace is not normalized: on Windows and
     * macOS, the same folder can be referenced using different spellings.
     *
     * @param folder
     *         the parent folder of the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    @EnabledOnOs({OS.WINDOWS, OS.MAC})
    void shouldDetectModulesIfWorkspaceIsNotNormalized(@TempDir final Path folder, @TempDir final Path build)
            throws Exception {
        var workspace = Files.createDirectory(folder.resolve("Workspace"));
        write(workspace, "pom.xml", "<project><artifactId>parent</artifactId></project>");
        write(workspace, JAVA_FILE, JAVA_CONTENT);

        var files = collect(SourceStore.of(build), folder.resolve("WORKSPACE"), options("warnings", ""), JAVA_FILE);

        assertThat(files.get(JAVA_FILE).getModule()).isEqualTo("parent");
    }

    /**
     * Verifies that files are found by a unique suffix of their path that starts at a segment boundary.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldFindFilesBySuffix(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        var hello = "module/" + JAVA_FILE;
        var other = "other/src/main/java/edu/hm/Other.java";
        var prefixed = "module/src/main/java/xedu/hm/World.java";
        write(workspace, hello, JAVA_CONTENT);
        write(workspace, other, JAVA_CONTENT);
        write(workspace, prefixed, JAVA_CONTENT);

        var store = SourceStore.of(build);
        collect(store, workspace, options("metrics", ""), hello, other, prefixed);

        assertThat(store.findBySuffix("edu/hm/Other.java"))
                .map(SourceFile::getPath)
                .contains(other);
        assertThat(store.findBySuffix("./edu/hm/Other.java"))
                .map(SourceFile::getPath)
                .contains(other);
        assertThat(store.findBySuffix("edu\\hm\\Other.java"))
                .map(SourceFile::getPath)
                .contains(other);
        assertThat(store.findBySuffix("Other.java")).map(SourceFile::getPath).contains(other);
        assertThat(store.findBySuffix(other)).map(SourceFile::getPath).contains(other);
        assertThat(store.findBySuffix("edu/hm/Hello.java"))
                .map(SourceFile::getPath)
                .contains(hello);

        assertThat(store.findBySuffix("edu/hm/World.java")).isEmpty();
        assertThat(store.findBySuffix("hm/Other")).isEmpty();
        assertThat(store.findBySuffix("m/Other.java")).isEmpty();
        assertThat(store.findBySuffix("")).isEmpty();
        assertThat(store.findBySuffix("/edu/hm/Other.java")).isEmpty();
        assertThat(store.findBySuffix("edu/hm/")).isEmpty();
        assertThat(store.find("edu/hm/Other.java")).isEmpty();

        var duplicate = "other/src/main/java/edu/hm/Hello.java";
        write(workspace, duplicate, JAVA_CONTENT);
        collect(store, workspace, options("metrics", ""), duplicate);

        assertThat(store.findBySuffix("edu/hm/Hello.java")).isEmpty();
        assertThat(store.findBySuffix("module/src/main/java/edu/hm/Hello.java"))
                .map(SourceFile::getPath)
                .contains(hello);
    }

    /**
     * Verifies that binary files, files that are too large, and files outside the workspace are skipped.
     *
     * @param workspace
     *         the workspace
     * @param outside
     *         a folder outside the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldSkipFilesThatAreNotPermitted(
            @TempDir final Path workspace, @TempDir final Path outside, @TempDir final Path build) throws Exception {
        var binary = workspace.resolve("binary.class");
        Files.write(binary, new byte[] {(byte) 0xCA, (byte) 0xFE, 0, 1, 'a'});
        write(workspace, "large.txt", "a".repeat(2048));
        var secret = write(outside, "secret.txt", "secret");
        Files.createSymbolicLink(workspace.resolve("link.txt"), secret);

        var store = SourceStore.of(build);
        var log = new FilteredLog("Errors");
        var files = store.collect(
                new FilePath(workspace.toFile()),
                List.of("binary.class", "large.txt", PATH_UTIL.getAbsolutePath(secret), "link.txt", "../secret.txt"),
                options("warnings", "java"),
                Set.of(),
                1024,
                log);

        assertThat(files).isEmpty();
        assertThat(store.isEmpty()).isTrue();
        assertThat(log.getErrorMessages())
                .anySatisfy(message -> assertThat(message).contains("binary.class", "binary file"))
                .anySatisfy(message -> assertThat(message).contains("large.txt", "larger than 1024 bytes"))
                .anySatisfy(message -> assertThat(message).contains("link.txt", "not part of the workspace"));
        assertThat(log.getInfoMessages())
                .contains("-> 0 files transferred, 0 already stored, 1 not found, 2 not permitted, 2 skipped");
    }

    /**
     * Verifies that files in permitted source directories outside the workspace are stored with their absolute
     * path.
     *
     * @param workspace
     *         the workspace
     * @param outside
     *         a permitted folder outside the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldStoreFilesOfPermittedDirectories(
            @TempDir final Path workspace, @TempDir final Path outside, @TempDir final Path build) throws Exception {
        var file = write(outside, "edu/hm/Hello.java", JAVA_CONTENT);
        var permitted = PATH_UTIL.getAbsolutePath(outside.toRealPath());
        var absolute = PATH_UTIL.getAbsolutePath(file.toRealPath());

        var store = SourceStore.of(build);
        var options = new CollectOptions.Builder("coverage", "jacoco")
                .withSourceDirectories(Set.of(permitted))
                .build();
        var files = store.collect(
                new FilePath(workspace.toFile()),
                List.of("edu/hm/Hello.java"),
                options,
                Set.of(permitted),
                MAX_SIZE,
                new FilteredLog("Errors"));

        assertThat(files).containsOnlyKeys("edu/hm/Hello.java");
        assertThat(files.get("edu/hm/Hello.java").getPath()).isEqualTo(absolute);
        assertThat(read(store, files.get("edu/hm/Hello.java"))).isEqualTo(JAVA_CONTENT);
    }

    /**
     * Verifies that the files are decoded with the encoding of the options and stored in UTF-8.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldStoreFilesInUtf8(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        var content = "// Grüße aus München\n";
        Files.writeString(workspace.resolve("umlauts.java"), content, StandardCharsets.ISO_8859_1);

        var store = SourceStore.of(build);
        var options = new CollectOptions.Builder("warnings", "java")
                .withSourceCodeEncoding(StandardCharsets.ISO_8859_1)
                .build();
        var files = collect(store, workspace, options, "umlauts.java");

        assertThat(read(store, files.get("umlauts.java"))).isEqualTo(content);
        assertThat(files.get("umlauts.java").getSize()).isEqualTo(content.getBytes(StandardCharsets.UTF_8).length);
    }

    /**
     * Verifies that files in UTF-16 (that contain NUL bytes) are not considered binary and are stored in UTF-8.
     *
     * @param encoding
     *         the UTF-16 encoding of the file
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"UTF-16", "UTF-16LE", "UTF-16BE"})
    void shouldStoreUtf16Files(final String encoding, @TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        var charset = Charset.forName(encoding);
        Files.writeString(workspace.resolve("utf16.java"), JAVA_CONTENT, charset);

        var store = SourceStore.of(build);
        var options = new CollectOptions.Builder("warnings", "java")
                .withSourceCodeEncoding(charset)
                .build();
        var files = collect(store, workspace, options, "utf16.java");

        assertThat(files).containsOnlyKeys("utf16.java");
        assertThat(read(store, files.get("utf16.java"))).isEqualTo(JAVA_CONTENT);
        assertThat(files.get("utf16.java").getPackageName()).isEqualTo("edu.hm");
    }

    /**
     * Verifies that files are stored only once if several consumers request them, and that the consumers and aliases
     * are merged.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldMergeConsumers(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);
        write(workspace, "README.md", "# Readme");

        var store = SourceStore.of(build);
        collect(store, workspace, options("warnings", "java"), JAVA_FILE, "README.md");
        Files.writeString(workspace.resolve(JAVA_FILE), "changed"); // the first file wins
        var log = new FilteredLog("Errors");
        var files = store.collect(
                new FilePath(workspace.toFile()),
                List.of("edu/hm/Hello.java", JAVA_FILE),
                new CollectOptions.Builder("coverage", "")
                        .withSourceDirectories(Set.of("src/main/java"))
                        .build(),
                Set.of(),
                MAX_SIZE,
                log);

        assertThat(files).containsOnlyKeys("edu/hm/Hello.java", JAVA_FILE);
        var stored = files.get(JAVA_FILE);
        assertThat(stored.getConsumers()).containsExactly("coverage", "warnings:java");
        assertThat(stored.getAliases()).containsExactly("edu/hm/Hello.java");
        assertThat(read(store, stored)).isEqualTo(JAVA_CONTENT);
        assertThat(store.find("README.md")).map(SourceFile::getConsumers).contains(Set.of("warnings:java"));
        assertThat(log.getInfoMessages())
                .contains(
                        "Storing 2 source code files for 'coverage' (1 already stored)",
                        "-> 0 files transferred, 1 already stored, 0 not found, 0 not permitted, 0 skipped");
    }

    /**
     * Verifies that removing a consumer deletes only the files that are not required by other consumers anymore.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldRemoveConsumer(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);
        write(workspace, "README.md", "# Readme");

        var store = SourceStore.of(build);
        collect(store, workspace, options("warnings", "java"), JAVA_FILE, "README.md");
        collect(store, workspace, options("coverage", ""), JAVA_FILE);

        var folder = build.resolve(SourceStore.FOLDER);
        var log = new FilteredLog("Errors");
        store.removeConsumer("warnings:java", "#1", log);

        assertThat(store.getFiles()).extracting(SourceFile::getPath).containsExactly(JAVA_FILE);
        assertThat(folder.resolve(StorePaths.getFileName("README.md"))).doesNotExist();
        assertThat(folder.resolve(StorePaths.getFileName(JAVA_FILE))).exists();
        assertThat(log.getInfoMessages()).contains("Deleted 1 source code files of build #1");

        store.removeConsumer("unknown", "#1", log);
        assertThat(store.getFiles()).hasSize(1);

        store.removeConsumer("coverage", "#1", log);
        assertThat(store.isEmpty()).isTrue();
        assertThat(folder).doesNotExist();
    }

    /**
     * Verifies that the files of a consumer are removed from the previous builds if the retention is LAST_BUILD, and
     * kept if the retention is EVERY_BUILD.
     *
     * @param workspace
     *         the workspace
     * @param first
     *         the folder of the first build
     * @param second
     *         the folder of the second build
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldCleanupPreviousBuilds(
            @TempDir final Path workspace, @TempDir final Path first, @TempDir final Path second) throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);
        collect(SourceStore.of(first), workspace, options("warnings", "java"), JAVA_FILE);
        collect(SourceStore.of(first), workspace, options("coverage", ""), JAVA_FILE);

        Run<?, ?> firstBuild = mock(Run.class);
        when(firstBuild.getRootDir()).thenReturn(first.toFile());
        when(firstBuild.getDisplayName()).thenReturn("#1");
        Run<?, ?> secondBuild = mock(Run.class);
        when(secondBuild.getRootDir()).thenReturn(second.toFile());
        doReturn(firstBuild).when(secondBuild).getPreviousCompletedBuild();

        var legacy = write(first, "coverage-sources/id/file.zip", "zipped");

        var log = new FilteredLog("Errors");
        SourceStore.cleanup(
                secondBuild,
                new CollectOptions.Builder("coverage", "")
                        .withRetention(SourceCodeRetention.EVERY_BUILD)
                        .withLegacyFolder("coverage-sources/id")
                        .build(),
                log);
        assertThat(SourceStore.of(first).find(JAVA_FILE))
                .map(SourceFile::getConsumers)
                .contains(Set.of("coverage", "warnings:java"));
        assertThat(legacy).exists();

        SourceStore.cleanup(secondBuild, options("warnings", "java"), log);
        assertThat(SourceStore.of(first).find(JAVA_FILE))
                .map(SourceFile::getConsumers)
                .contains(Set.of("coverage"));

        SourceStore.cleanup(
                secondBuild,
                new CollectOptions.Builder("coverage", "")
                        .withRetention(SourceCodeRetention.NEVER)
                        .withLegacyFolder("coverage-sources/id")
                        .build(),
                log);
        assertThat(SourceStore.of(first).isEmpty()).isTrue();
        assertThat(first.resolve(SourceStore.FOLDER)).doesNotExist();
        assertThat(first.resolve("coverage-sources/id")).doesNotExist();
        assertThat(first.resolve("coverage-sources")).exists();
    }

    /**
     * Verifies that nothing is stored if the retention is NEVER.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldNotStoreFilesIfRetentionIsNever(@TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);

        var store = SourceStore.of(build);
        var files = collect(
                store,
                workspace,
                new CollectOptions.Builder("warnings", "java")
                        .withRetention(SourceCodeRetention.NEVER)
                        .build(),
                JAVA_FILE);

        assertThat(files).isEmpty();
        assertThat(build.resolve(SourceStore.FOLDER)).doesNotExist();
    }

    /**
     * Verifies that several steps can store files at the same time: each file is stored once, and the consumers of
     * all steps are part of the index.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    @SuppressWarnings("PMD.DoNotUseThreads") // the store must be thread safe
    void shouldStoreFilesInParallel(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        var shared = new ArrayList<String>();
        for (int i = 0; i < 50; i++) {
            var fileName = "shared/File" + i + ".java";
            write(workspace, fileName, "class File" + i);
            shared.add(fileName);
        }
        var store = SourceStore.of(build);
        int steps = 8;
        var tasks = new ArrayList<Callable<Map<String, SourceFile>>>();
        var logs = new ArrayList<FilteredLog>();
        for (int step = 0; step < steps; step++) {
            var own = write(workspace, "step/Step" + step + ".java", "class Step" + step);
            var files = new ArrayList<>(shared);
            files.add(PATH_UTIL.getAbsolutePath(own));
            var consumer = "step" + step;
            var log = new FilteredLog("Errors");
            logs.add(log);
            tasks.add(() -> store.collect(
                    new FilePath(workspace.toFile()), files, options(consumer, ""), Set.of(), MAX_SIZE, log));
        }

        try (var executor = Executors.newFixedThreadPool(steps)) {
            for (Future<Map<String, SourceFile>> result : executor.invokeAll(tasks)) {
                assertThat(result.get()).hasSize(51);
            }
        }
        for (FilteredLog log : logs) {
            assertThat(log.getErrorMessages()).isEmpty();
        }

        assertThat(store.getFiles()).hasSize(50 + steps);
        for (String file : shared) {
            var stored = store.find(file).orElseThrow();
            assertThat(stored.getConsumers()).hasSize(steps);
            assertThat(read(store, stored)).startsWith("class File");
        }
        var index = SourceIndex.fromJson(
                Files.readString(build.resolve(SourceStore.FOLDER).resolve(SourceStore.INDEX)));
        assertThat(index.getFiles()).hasSize(50 + steps);
        try (var children = Files.list(build.resolve(SourceStore.FOLDER))) {
            assertThat(children).hasSize(50 + steps + 1); // no temporary files left
        }
    }

    /**
     * Verifies that invalid paths provided by the agent are rejected.
     *
     * @param path
     *         the invalid path
     */
    @ParameterizedTest(name = "[{index}] Invalid path: {0}")
    @ValueSource(
            strings = {
                "",
                " ",
                "../secret.txt",
                "src/../../secret.txt",
                "src/./Hello.java",
                "src//Hello.java",
                "src\\Hello.java",
                "src/Hello\u0000.java",
                "src/Hello\n.java",
                "/etc/passwd",
                "/permitted-other/File.java",
                "C:/Windows/win.ini",
                "/permitted/../etc/passwd"
            })
    void shouldRejectInvalidPaths(final String path) {
        assertThat(StorePaths.isValidPath(path, Set.of("/permitted"))).isFalse();
    }

    /**
     * Verifies that valid paths provided by the agent are accepted.
     *
     * @param path
     *         the valid path
     */
    @ParameterizedTest(name = "[{index}] Valid path: {0}")
    @ValueSource(strings = {"Hello.java", "src/main/java/Hello.java", ".github/workflows/ci.yml", "/permitted/A.java"})
    void shouldAcceptValidPaths(final String path) {
        assertThat(StorePaths.isValidPath(path, Set.of("/permitted"))).isTrue();
    }

    /**
     * Verifies that an alias of another consumer is not reused: the same relative file name is resolved in the source
     * directories of each consumer.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldNotReuseAliasesOfOtherConsumers(@TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        write(workspace, "first/Hello.java", "first");
        write(workspace, "second/Hello.java", "second");

        var store = SourceStore.of(build);
        var first = collectInSourceDirectory(store, workspace, "warnings", "first");
        var second = collectInSourceDirectory(store, workspace, "coverage", "second");

        assertThat(first.getPath()).isEqualTo("first/Hello.java");
        assertThat(read(store, first)).isEqualTo("first");
        assertThat(second.getPath()).isEqualTo("second/Hello.java");
        assertThat(read(store, second)).isEqualTo("second");
    }

    private SourceFile collectInSourceDirectory(
            final SourceStore store, final Path workspace, final String consumer, final String directory)
            throws InterruptedException {
        var options = new CollectOptions.Builder(consumer, "")
                .withSourceDirectories(Set.of(directory))
                .build();
        var files = collect(store, workspace, options, "Hello.java");
        assertThat(files).containsOnlyKeys("Hello.java");
        return files.get("Hello.java");
    }

    /**
     * Verifies that the lookup for a consumer ignores the files and aliases of other consumers.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldFindFilesOfConsumerOnly(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        write(workspace, "first/Hello.java", "first");
        write(workspace, "second/Hello.java", "second");
        write(workspace, "README.md", "# Readme");

        var store = SourceStore.of(build);
        var first = collectInSourceDirectory(store, workspace, "warnings", "first");
        collect(store, workspace, options("warnings", ""), "README.md");

        assertThat(store.find("Hello.java")).contains(first);
        assertThat(store.find("Hello.java", "coverage")).isEmpty();
        assertThat(store.find("README.md", "coverage")).isEmpty();
        assertThat(store.hasFiles("coverage")).isFalse();

        var second = collectInSourceDirectory(store, workspace, "coverage", "second");

        assertThat(store.find("Hello.java", "coverage")).contains(second);
        assertThat(store.find("second/Hello.java", "coverage")).contains(second);
        assertThat(store.find(".\\second\\Hello.java", "coverage")).contains(second);
        assertThat(store.find("Hello.java", "warnings")).contains(first);
        assertThat(store.find("first/Hello.java", "coverage")).isEmpty();
        assertThat(store.hasFiles("coverage")).isTrue();

        Files.delete(build.resolve(SourceStore.FOLDER).resolve(StorePaths.getFileName(second.getPath())));

        assertThat(store.find("Hello.java", "coverage")).isEmpty();
        assertThat(store.hasFiles("coverage")).isFalse();
        assertThat(store.hasFiles("warnings")).isTrue();
    }

    /**
     * Verifies that an alias is ambiguous if it refers to several files of the same consumer.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldNotFindAmbiguousAliasOfConsumer(@TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        write(workspace, "first/Hello.java", "first");
        write(workspace, "second/Hello.java", "second");

        var store = SourceStore.of(build);
        collectInSourceDirectory(store, workspace, "coverage", "first");
        collectInSourceDirectory(store, workspace, "coverage", "second");

        assertThat(store.find("Hello.java", "coverage")).isEmpty();
        assertThat(store.find("first/Hello.java", "coverage")).isPresent();
    }

    /**
     * Verifies that the default encoding of the agent is used if the encoding is blank or not supported.
     *
     * @param encoding
     *         the name of the encoding
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @ParameterizedTest(name = "encoding=''{0}''")
    @ValueSource(strings = {"", "  ", "no-such-encoding"})
    void shouldUseDefaultEncodingOfAgent(
            final String encoding, @TempDir final Path workspace, @TempDir final Path build) throws Exception {
        var content = "// Grüße aus München\n";
        Files.writeString(workspace.resolve("umlauts.java"), content, Charset.defaultCharset());

        var store = SourceStore.of(build);
        var options = new CollectOptions.Builder("coverage", "")
                .withSourceCodeEncoding(encoding)
                .build();
        var files = collect(store, workspace, options, "umlauts.java");

        assertThat(options.getSourceCodeEncoding()).isEqualTo(encoding);
        assertThat(read(store, files.get("umlauts.java"))).isEqualTo(content);
    }

    /**
     * Verifies that a file is stored again if its content has been deleted. The metadata of the index is replaced with
     * the metadata of the new content.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldStoreDeletedContentAgain(@TempDir final Path workspace, @TempDir final Path build) throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);

        var store = SourceStore.of(build);
        var old = collect(store, workspace, options("warnings", "java"), JAVA_FILE)
                .get(JAVA_FILE);
        Files.delete(build.resolve(SourceStore.FOLDER).resolve(StorePaths.getFileName(JAVA_FILE)));
        write(workspace, JAVA_FILE, "changed");

        var files = collect(store, workspace, options("coverage", ""), JAVA_FILE);

        var stored = files.get(JAVA_FILE);
        assertThat(read(store, stored)).isEqualTo("changed");
        assertThat(stored.getSize()).isEqualTo("changed".length());
        assertThat(stored.getContentHash()).isNotEqualTo(old.getContentHash());
        assertThat(stored.getConsumers()).containsExactly("coverage", "warnings:java");
        assertThat(store.find(JAVA_FILE)).contains(stored);
    }

    /**
     * Verifies that no files are returned (and the snapshot of the index is not changed) if the index can't be
     * written.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldReportFailureIfIndexCannotBeWritten(@TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);
        write(build, SourceStore.FOLDER + "/" + SourceStore.INDEX + "/blocked", "blocked");

        var store = SourceStore.of(build);
        var log = new FilteredLog("Errors");
        var files = store.collect(
                new FilePath(workspace.toFile()),
                List.of(JAVA_FILE),
                options("warnings", "java"),
                Set.of(),
                MAX_SIZE,
                log);

        assertThat(files).isEmpty();
        assertThat(store.isEmpty()).isTrue();
        assertThat(log.getErrorMessages()).contains("Can't write the index of the source code files");
    }

    /**
     * Verifies that the files of a consumer are not removed if the index can't be written.
     *
     * @param workspace
     *         the workspace
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    void shouldKeepFilesIfIndexCannotBeWrittenOnRemoval(@TempDir final Path workspace, @TempDir final Path build)
            throws Exception {
        write(workspace, JAVA_FILE, JAVA_CONTENT);
        write(workspace, "README.md", "# Readme");

        var store = SourceStore.of(build);
        collect(store, workspace, options("warnings", "java"), JAVA_FILE, "README.md");
        collect(store, workspace, options("coverage", ""), JAVA_FILE);
        var folder = build.resolve(SourceStore.FOLDER);
        Files.delete(folder.resolve(SourceStore.INDEX));
        write(folder, SourceStore.INDEX + "/blocked", "blocked");

        var log = new FilteredLog("Errors");
        store.removeConsumer("warnings:java", "#1", log);

        assertThat(store.getFiles()).hasSize(2);
        assertThat(folder.resolve(StorePaths.getFileName("README.md"))).exists();
        assertThat(log.getErrorMessages()).contains("Can't remove the source code files of build #1");
    }

    /**
     * Verifies that files are stored relative to the workspace if the workspace is a symbolic link and the file is
     * referenced using the real path of the workspace.
     *
     * @param root
     *         the folder that contains the workspace and the link
     * @param build
     *         the build folder
     *
     * @throws Exception
     *         if the test fails
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void shouldStoreFilesOfLinkedWorkspaceRelative(@TempDir final Path root, @TempDir final Path build)
            throws Exception {
        var workspace = Files.createDirectories(root.resolve("workspace"));
        var file = write(workspace, JAVA_FILE, JAVA_CONTENT);
        var link = Files.createSymbolicLink(root.resolve("link"), workspace);

        var store = SourceStore.of(build);
        var absolute = PATH_UTIL.getAbsolutePath(file.toRealPath());
        var files = collect(store, link, options("warnings", "java"), absolute);

        assertThat(files).containsOnlyKeys(absolute);
        assertThat(files.get(absolute).getPath()).isEqualTo(JAVA_FILE);
    }

    /**
     * Verifies that files of the agent that have not been requested, or that are reported several times, are
     * skipped.
     *
     * @param build
     *         the build folder
     */
    @Test
    void shouldSkipUnexpectedFilesOfAgent(@TempDir final Path build) {
        var log = new FilteredLog("Errors");
        var transfer = new SourceTransfer(build, options("warnings", "java"), Set.of(), MAX_SIZE, log);

        var accepted = transfer.filterRequested(
                List.of("A.java", "B.java"),
                List.of(
                        collected("A.java", 0),
                        collected("A.java", 1),
                        collected("C.java", 2),
                        collected("B.java", 3)));

        assertThat(accepted)
                .extracting(AgentSourceCollector.CollectedFile::requested)
                .containsExactly("A.java", "B.java");
        assertThat(accepted)
                .extracting(AgentSourceCollector.CollectedFile::entry)
                .containsExactly(0, 3);
        assertThat(log.getErrorMessages())
                .contains(
                        "- skipping unexpected file 'A.java' of the agent",
                        "- skipping unexpected file 'C.java' of the agent");
    }

    private AgentSourceCollector.CollectedFile collected(final String fileName, final int entry) {
        return new AgentSourceCollector.CollectedFile(fileName, fileName, entry, "", "");
    }

    /**
     * Verifies that the archive of the agent is limited.
     *
     * @throws IOException
     *         if the test fails
     */
    @Test
    void shouldLimitArchiveOfAgent() throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var output = new SourceTransfer.LimitedOutputStream(bytes, 3)) {
            output.write(new byte[] {1, 2});
            output.write(3);
            assertThat(output.isExceeded()).isFalse();
            assertThatThrownBy(() -> output.write(4))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("limit of 3 bytes");
            assertThat(output.isExceeded()).isTrue();
        }
        assertThat(bytes.toByteArray()).containsExactly(1, 2, 3);
    }

    private Map<String, SourceFile> collect(
            final SourceStore store, final Path workspace, final CollectOptions options, final String... files)
            throws InterruptedException {
        return store.collect(
                new FilePath(workspace.toFile()), List.of(files), options, Set.of(), MAX_SIZE, new FilteredLog("E"));
    }

    private CollectOptions options(final String plugin, final String id) {
        return new CollectOptions.Builder(plugin, id).build();
    }

    private Path write(final Path folder, final String fileName, final String content) throws IOException {
        var file = folder.resolve(fileName);
        Files.createDirectories(Objects.requireNonNull(file.toAbsolutePath().getParent()));
        Files.writeString(file, content);
        return file;
    }

    private String read(final SourceStore store, final SourceFile file) throws IOException {
        try (Reader reader = store.openReader(file)) {
            return IOUtils.toString(reader);
        }
    }
}
