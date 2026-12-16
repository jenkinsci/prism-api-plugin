package io.jenkins.plugins.prism;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.VisibleForTesting;
import hudson.FilePath;
import hudson.model.Run;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import org.apache.commons.lang3.Strings;

/**
 * Stores the source code files of a build in the build folder, so that plugins can show the source code of the build
 * later on (e.g., with the markers of warnings or the coverage of the lines). Each file is stored only once, even if
 * several plugins request the same file. The files are stored in UTF-8, compressed with gzip, and named by the
 * SHA-256 hash of their path. The file {@code index.json} maps the paths, and the aliases of the files to the stored
 * files.
 *
 * <p>
 * Usage in a step on the controller:
 * </p>
 * <pre>{@code
 * var files = SourceStore.of(run).collect(run, workspace, fileNames,
 *         new CollectOptions.Builder("coverage", id).withSourceCodeEncoding(charset).build(), log);
 * }</pre>
 *
 * <p>
 * Usage in a view:
 * </p>
 * <pre>{@code
 * var store = SourceStore.of(run);
 * store.find(fileName).map(file -> store.openReader(file)) ...
 * }</pre>
 *
 * <p>
 * The store is thread safe: steps that run in parallel in the same build can collect files at the same time. Reading
 * does not require a lock, the index is replaced atomically. If several steps provide the same file, the first one
 * wins. The content and the metadata of the agent are not trusted: the names of the files in the build folder are
 * computed on the controller, the size of the transferred files is limited, and the content is always escaped when
 * rendered.
 * </p>
 *
 * @author Ullrich Hafner
 */
public final class SourceStore {
    /** The name of the folder in the build folder that contains the source code files. */
    public static final String FOLDER = "source-files";

    static final String INDEX = "index.json";
    static final String TEMP_PREFIX = ".tmp-";

    private static final Map<Path, WeakReference<SourceStore>> STORES = new HashMap<>();
    private static final ReentrantLock STORES_LOCK = new ReentrantLock();

    /**
     * Returns the source store of the specified build.
     *
     * @param run
     *         the build
     *
     * @return the source store of the build
     */
    @SuppressWarnings("PMD.ShortMethodName")
    public static SourceStore of(final Run<?, ?> run) {
        return of(run.getRootDir().toPath());
    }

    /**
     * Returns the source store of the build with the specified build folder.
     *
     * @param buildFolder
     *         the root folder of the build, see {@link Run#getRootDir()}
     *
     * @return the source store of the build
     */
    @SuppressWarnings("PMD.ShortMethodName")
    public static SourceStore of(final Path buildFolder) {
        var folder = buildFolder.toAbsolutePath().normalize().resolve(FOLDER);
        STORES_LOCK.lock();
        try {
            STORES.values().removeIf(reference -> reference.get() == null);
            var existing = Optional.ofNullable(STORES.get(folder)).map(WeakReference::get);
            if (existing.isPresent()) {
                return existing.get();
            }
            var store = new SourceStore(folder);
            STORES.put(folder, new WeakReference<>(store));
            return store;
        } finally {
            STORES_LOCK.unlock();
        }
    }

    private final Path folder;
    private final ReentrantLock lock = new ReentrantLock();
    private final AtomicReference<SourceIndex> index;

    private SourceStore(final Path folder) {
        this.folder = folder;
        index = new AtomicReference<>(readIndex(folder.resolve(INDEX)));
    }

    private static SourceIndex readIndex(final Path file) {
        if (!Files.isReadable(file)) {
            return SourceIndex.empty();
        }
        try {
            return SourceIndex.fromJson(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException exception) {
            return SourceIndex.empty();
        }
    }

    /**
     * Returns whether this store contains no files.
     *
     * @return {@code true} if the store is empty
     */
    public boolean isEmpty() {
        return index.get().isEmpty();
    }

    /**
     * Returns all files of this store.
     *
     * @return the files
     */
    public Collection<SourceFile> getFiles() {
        return index.get().getFiles();
    }

    /**
     * Finds the file with the specified name. The name is either the path of the file in the store (see
     * {@link SourceFile#getPath()}) or one of the file names that have been reported by the consumers (see
     * {@link SourceFile#getAliases()}). Files whose content has been deleted (or can't be read) are not returned.
     *
     * @param fileName
     *         the name of the file
     *
     * @return the file, or {@link Optional#empty()} if the file is not part of the store
     */
    public Optional<SourceFile> find(final String fileName) {
        var current = index.get();
        return current.find(fileName)
                .or(() -> current.find(normalize(fileName)))
                .or(() -> current.find(Strings.CS.removeStart(normalize(fileName), "./")))
                .filter(this::isReadable);
    }

    /**
     * Finds the file with the specified name that has been requested by the specified consumer. The name is either
     * the path of the file in the store (see {@link SourceFile#getPath()}) or one of the file names that have been
     * reported by the consumer (see {@link SourceFile#getAliases()}). In contrast to {@link #find(String)}, the files
     * of other consumers are ignored: an alias of another consumer might refer to a different file in the workspace
     * (e.g., if the source directories are different). Files whose content has been deleted (or can't be read) are
     * not returned.
     *
     * @param fileName
     *         the name of the file
     * @param consumer
     *         the consumer that requested the file, see {@link CollectOptions#getConsumer()}
     *
     * @return the file, or {@link Optional#empty()} if the consumer did not store such a file
     */
    public Optional<SourceFile> find(final String fileName, final String consumer) {
        var current = index.get();
        return current.find(fileName, consumer)
                .or(() -> current.find(normalize(fileName), consumer))
                .or(() -> current.find(Strings.CS.removeStart(normalize(fileName), "./"), consumer))
                .filter(this::isReadable);
    }

    /**
     * Returns whether the store contains at least one readable file that has been requested by the specified
     * consumer.
     *
     * @param consumer
     *         the consumer that requested the files, see {@link CollectOptions#getConsumer()}
     *
     * @return {@code true} if there is a readable file of the consumer, {@code false} otherwise
     */
    public boolean hasFiles(final String consumer) {
        return getFiles().stream()
                .filter(file -> file.getConsumers().contains(consumer))
                .anyMatch(this::isReadable);
    }

    private boolean isReadable(final SourceFile file) {
        return Files.isReadable(getContentFile(file));
    }

    private Path getContentFile(final SourceFile file) {
        return folder.resolve(StorePaths.getFileName(file.getPath()));
    }

    /**
     * Finds the file whose path ends with the specified relative path. This lookup is useful for consumers that know
     * only the path of a file relative to its source folder, e.g., {@code edu/hm/hafner/Foo.java} for a Java class
     * that is stored as {@code module/src/main/java/edu/hm/hafner/Foo.java}. The suffix must start at a segment
     * boundary of the path. An exact match of a path or an alias (see {@link #find(String)}) is preferred. If the
     * suffix matches several files, then the result is ambiguous and no file is returned.
     *
     * @param relativePath
     *         the relative path of the file
     *
     * @return the file, or {@link Optional#empty()} if there is no such file or if the path is ambiguous
     */
    public Optional<SourceFile> findBySuffix(final String relativePath) {
        return find(relativePath)
                .or(() -> index.get()
                        .findBySuffix(Strings.CS.removeStart(normalize(relativePath), "./"))
                        .filter(this::isReadable));
    }

    private static String normalize(final String fileName) {
        return fileName.replace('\\', '/');
    }

    /**
     * Opens a reader for the content of the specified file.
     *
     * @param file
     *         the file to read
     *
     * @return the reader, the content is decoded as UTF-8
     * @throws IOException
     *         if the file can't be read
     */
    public Reader openReader(final SourceFile file) throws IOException {
        InputStream stream = Files.newInputStream(getContentFile(file));
        try {
            return new InputStreamReader(new GZIPInputStream(stream), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            stream.close();
            throw exception;
        }
    }

    /**
     * Collects the specified files in the workspace and stores them in this store. Files that are already stored are
     * not transferred again. Afterward, the files of the consumer in previous builds are removed if required by the
     * retention of the options.
     *
     * @param run
     *         the build that owns this store
     * @param workspace
     *         the workspace on the agent
     * @param fileNames
     *         the names of the files to collect: absolute paths, paths relative to the workspace, or paths relative to
     *         one of the source directories of the options
     * @param options
     *         the options
     * @param log
     *         the log
     *
     * @return the stored files, mapped by the requested file names. Files that could not be stored (not found, not
     *         permitted, binary, or too large) are not part of the map.
     * @throws InterruptedException
     *         if the user canceled the build
     */
    public Map<String, SourceFile> collect(
            final Run<?, ?> run,
            final FilePath workspace,
            final Collection<String> fileNames,
            final CollectOptions options,
            final FilteredLog log)
            throws InterruptedException {
        var configuration = PrismConfiguration.getInstance();
        var stored = store(
                workspace,
                fileNames,
                options,
                configuration.getNormalizedSourceDirectories(),
                configuration.getMaximumSourceFileSizeInBytes(),
                log);
        if (stored.isPresent()) {
            cleanup(run, options, log);
        }
        return stored.orElse(Map.of());
    }

    @VisibleForTesting
    Map<String, SourceFile> collect(
            final FilePath workspace,
            final Collection<String> fileNames,
            final CollectOptions options,
            final Set<String> permittedDirectories,
            final long maximumFileSize,
            final FilteredLog log)
            throws InterruptedException {
        return store(workspace, fileNames, options, permittedDirectories, maximumFileSize, log)
                .orElse(Map.of());
    }

    /**
     * Stores the specified files.
     *
     * @param workspace
     *         the workspace on the agent
     * @param fileNames
     *         the names of the files to collect
     * @param options
     *         the options
     * @param permittedDirectories
     *         the permitted source directories outside the workspace
     * @param maximumFileSize
     *         the maximum size of a file in bytes
     * @param log
     *         the log
     *
     * @return the stored files, mapped by the requested file names, or {@link Optional#empty()} if the index of the
     *         store could not be written
     * @throws InterruptedException
     *         if the user canceled the build
     */
    private Optional<Map<String, SourceFile>> store(
            final FilePath workspace,
            final Collection<String> fileNames,
            final CollectOptions options,
            final Set<String> permittedDirectories,
            final long maximumFileSize,
            final FilteredLog log)
            throws InterruptedException {
        if (options.getRetention() == SourceCodeRetention.NEVER) {
            log.logInfo("Skipping the storage of source code files (retention is NEVER)");
            return Optional.of(Map.of());
        }

        var snapshot = index.get();
        var known = new LinkedHashMap<String, SourceFile>();
        var missing = new ArrayList<String>();
        for (String fileName : Set.copyOf(fileNames)) {
            findStoredPath(snapshot, fileName)
                    .ifPresentOrElse(file -> known.put(fileName, file), () -> missing.add(fileName));
        }
        log.logInfo(
                "Storing %d source code files for '%s' (%d already stored)",
                fileNames.size(), options.getConsumer(), known.size());

        var added = new ArrayList<SourceFile>();
        known.forEach((fileName, file) -> added.add(file.requestedBy(fileName, options.getConsumer())));
        var requested = new HashMap<String, String>();
        if (!missing.isEmpty()) {
            var storedPaths = snapshot.getFiles().stream()
                    .filter(this::isReadable)
                    .map(SourceFile::getPath)
                    .collect(Collectors.toSet());
            new SourceTransfer(folder, options, permittedDirectories, maximumFileSize, log)
                    .transfer(
                            workspace, missing, storedPaths, path -> index.get().get(path))
                    .forEach((fileName, entry) -> {
                        added.add(entry);
                        requested.put(fileName, entry.getPath());
                    });
        }
        known.forEach((fileName, file) -> requested.put(fileName, file.getPath()));

        return commit(added, log).map(updated -> {
            var result = new HashMap<String, SourceFile>();
            requested.forEach((fileName, path) -> updated.get(path).ifPresent(file -> result.put(fileName, file)));
            return Map.copyOf(result);
        });
    }

    /**
     * Finds an already stored file using the exact path of the file in the store. Aliases are not used here: an
     * alias of another consumer might be resolved to a different file in the workspace (e.g., if the source
     * directories are different). Files whose content can't be read are ignored, so they will be transferred again.
     *
     * @param snapshot
     *         the current index
     * @param fileName
     *         the requested file name
     *
     * @return the stored file
     */
    private Optional<SourceFile> findStoredPath(final SourceIndex snapshot, final String fileName) {
        return snapshot.get(fileName)
                .or(() -> snapshot.get(normalize(fileName)))
                .or(() -> snapshot.get(Strings.CS.removeStart(normalize(fileName), "./")))
                .filter(this::isReadable);
    }

    private Optional<SourceIndex> commit(final List<SourceFile> files, final FilteredLog log) {
        if (files.isEmpty()) {
            return Optional.of(index.get());
        }
        lock.lock();
        try {
            var updated = index.get().with(files);
            writeIndex(updated);
            index.set(updated);
            return Optional.of(updated);
        } catch (IOException exception) {
            log.logException(exception, "Can't write the index of the source code files");
            return Optional.empty();
        } finally {
            lock.unlock();
        }
    }

    private void writeIndex(final SourceIndex updated) throws IOException {
        Files.createDirectories(folder);
        var temp = Files.createTempFile(folder, TEMP_PREFIX, ".json");
        try {
            Files.writeString(temp, updated.toJson(), StandardCharsets.UTF_8);
            AtomicFiles.replace(temp, folder.resolve(INDEX));
        } finally {
            AtomicFiles.delete(temp);
        }
    }

    /**
     * Removes the files of the consumer in previous builds, if required by the retention of the options. If the options
     * define a legacy folder of the consumer, then this folder is removed as well. Only one store is locked at a time,
     * so there is no deadlock with other builds.
     *
     * @param run
     *         the current build
     * @param options
     *         the options with the consumer and the retention
     * @param log
     *         the log
     */
    @VisibleForTesting
    static void cleanup(final Run<?, ?> run, final CollectOptions options, final FilteredLog log) {
        options.getRetention().cleanupPreviousBuilds(run, build -> cleanupBuild(build, options, log), log);
    }

    private static void cleanupBuild(final Run<?, ?> build, final CollectOptions options, final FilteredLog log) {
        var folder = build.getRootDir().toPath().resolve(FOLDER);
        if (Files.isDirectory(folder)) {
            of(build).removeConsumer(options.getConsumer(), build.getDisplayName(), log);
        }
        options.getLegacyFolder().ifPresent(legacy -> SourceCodeRetention.deleteDirectory(build, legacy, log));
    }

    @VisibleForTesting
    void removeConsumer(final String consumer, final String buildName, final FilteredLog log) {
        lock.lock();
        try {
            var current = index.get();
            if (current.getFiles().stream()
                    .noneMatch(file -> file.getConsumers().contains(consumer))) {
                return;
            }
            var updated = current.withoutConsumer(consumer);
            if (updated.isEmpty()) {
                Files.deleteIfExists(folder.resolve(INDEX));
            } else {
                writeIndex(updated);
            }
            index.set(updated);

            var remaining = updated.getFiles().stream().map(SourceFile::getPath).collect(Collectors.toSet());
            int deleted = 0;
            for (SourceFile file : current.getFiles()) {
                if (!remaining.contains(file.getPath())) {
                    AtomicFiles.delete(folder.resolve(StorePaths.getFileName(file.getPath())));
                    deleted++;
                }
            }
            if (updated.isEmpty()) {
                AtomicFiles.deleteFolderIfEmpty(folder);
            }
            log.logInfo("Deleted %d source code files of build %s", deleted, buildName);
        } catch (IOException exception) {
            log.logException(exception, "Can't remove the source code files of build %s", buildName);
        } finally {
            lock.unlock();
        }
    }
}
