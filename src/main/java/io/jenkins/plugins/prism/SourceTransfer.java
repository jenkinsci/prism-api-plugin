package io.jenkins.plugins.prism;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.VisibleForTesting;
import hudson.FilePath;
import hudson.remoting.RemoteOutputStream;
import io.jenkins.plugins.prism.AgentSourceCollector.CollectedFile;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.commons.io.input.BoundedInputStream;

/**
 * Transfers source code files from the workspace of an agent to the folder of a {@link SourceStore}. The files are
 * collected on the agent by the {@link AgentSourceCollector} and streamed as zip archive to the controller. The
 * archive and the metadata of the agent are not trusted: the paths are validated, the size of the content is limited,
 * and the names of the stored files are computed on the controller.
 *
 * @author Ullrich Hafner
 */
class SourceTransfer {
    /** Decoding and encoding as UTF-8 may enlarge the content: up to 3 bytes for an invalid byte. */
    private static final int MAX_EXPANSION = 3;
    /** The maximum overhead of a zip entry (local header, central directory, and data descriptor). */
    private static final int ENTRY_OVERHEAD = 1024;
    /** The maximum overhead of the zip archive (end of central directory). */
    private static final int ARCHIVE_OVERHEAD = 64 * 1024;

    private final Path folder;
    private final CollectOptions options;
    private final Set<String> permittedDirectories;
    private final long maximumFileSize;
    private final FilteredLog log;

    SourceTransfer(
            final Path folder,
            final CollectOptions options,
            final Set<String> permittedDirectories,
            final long maximumFileSize,
            final FilteredLog log) {
        this.folder = folder;
        this.options = options;
        this.permittedDirectories = Set.copyOf(permittedDirectories);
        this.maximumFileSize = maximumFileSize;
        this.log = log;
    }

    /**
     * Transfers the specified files from the workspace to the folder of the store.
     *
     * @param workspace
     *         the workspace on the agent
     * @param fileNames
     *         the files to transfer
     * @param storedPaths
     *         the paths of the files that are already stored
     * @param storedFiles
     *         returns the already stored file of a path
     *
     * @return the transferred (or already stored) files, mapped by the requested file names
     * @throws InterruptedException
     *         if the user canceled the build
     */
    Map<String, SourceFile> transfer(
            final FilePath workspace,
            final List<String> fileNames,
            final Set<String> storedPaths,
            final Function<String, Optional<SourceFile>> storedFiles)
            throws InterruptedException {
        var entries = new HashMap<String, SourceFile>();
        try {
            Files.createDirectories(folder);
            var archive = Files.createTempFile(folder, SourceStore.TEMP_PREFIX, ".zip");
            try {
                var collected = receive(workspace, fileNames, storedPaths, archive);
                log.merge(collected.log());
                var files = filterRequested(fileNames, collected.files());
                var transferred = extract(archive, files);
                for (CollectedFile file : files) {
                    Optional.ofNullable(transferred.get(file.path()))
                            .or(() -> storedFiles.apply(file.path()))
                            .map(stored -> stored.requestedBy(file.requested(), options.getConsumer()))
                            .ifPresent(sourceFile -> entries.put(file.requested(), sourceFile));
                }
            } finally {
                AtomicFiles.delete(archive);
            }
        } catch (IOException exception) {
            log.logException(exception, "Can't store the source code files");
        }
        return entries;
    }

    /**
     * Returns the files of the agent that have been requested. Each requested file is accepted only once, other files
     * are skipped.
     *
     * @param fileNames
     *         the requested file names
     * @param files
     *         the files reported by the agent
     *
     * @return the accepted files
     */
    @VisibleForTesting
    List<CollectedFile> filterRequested(final List<String> fileNames, final List<CollectedFile> files) {
        var open = new HashSet<>(fileNames);
        var accepted = new ArrayList<CollectedFile>();
        for (CollectedFile file : files) {
            if (open.remove(file.requested())) {
                accepted.add(file);
            } else {
                log.logError("- skipping unexpected file '%s' of the agent", StorePaths.sanitize(file.requested()));
            }
        }
        return accepted;
    }

    private long getArchiveLimit(final int fileCount) {
        return fileCount * (getLimit() + ENTRY_OVERHEAD) + ARCHIVE_OVERHEAD;
    }

    private AgentSourceCollector.CollectedFiles receive(
            final FilePath workspace, final List<String> fileNames, final Set<String> storedPaths, final Path archive)
            throws IOException, InterruptedException {
        try (var output = new LimitedOutputStream(Files.newOutputStream(archive), getArchiveLimit(fileNames.size()));
                var remote = new RemoteOutputStream(output)) {
            var collected = workspace.act(new AgentSourceCollector(
                    fileNames,
                    storedPaths,
                    options.getSourceCodeEncoding(),
                    options.getSourceDirectories(),
                    permittedDirectories,
                    maximumFileSize,
                    remote));
            var channel = workspace.getChannel();
            if (channel != null) {
                channel.syncLocalIO(); // make sure that all bytes of the archive have been written
            }
            if (output.isExceeded()) {
                throw new IOException("The archive of the agent exceeds the limit of " + output.limit + " bytes");
            }
            return collected;
        }
    }

    private Map<String, SourceFile> extract(final Path archive, final List<CollectedFile> files) throws IOException {
        var transferred = new HashMap<String, SourceFile>();
        try (var zip = new ZipFile(archive.toFile())) {
            for (CollectedFile file : files) {
                if (!StorePaths.isValidPath(file.path(), permittedDirectories)) {
                    log.logError("- skipping invalid path '%s' of the agent", StorePaths.sanitize(file.path()));
                } else if (file.hasContent()) {
                    var zipEntry = zip.getEntry(String.valueOf(file.entry()));
                    if (zipEntry == null) {
                        log.logError("- missing content of '%s'", file.path());
                    } else {
                        store(zip, zipEntry, file).ifPresent(entry -> transferred.put(entry.getPath(), entry));
                    }
                }
            }
        }
        return transferred;
    }

    private long getLimit() {
        return maximumFileSize * MAX_EXPANSION;
    }

    private Optional<SourceFile> store(final ZipFile zip, final ZipEntry zipEntry, final CollectedFile file) {
        try (var content = BoundedInputStream.builder()
                .setInputStream(zip.getInputStream(zipEntry))
                .setMaxCount(getLimit() + 1)
                .get()) {
            return store(file, content);
        } catch (IOException exception) {
            log.logException(exception, "- can't store '%s'", file.path());
            return Optional.empty();
        }
    }

    private Optional<SourceFile> store(final CollectedFile file, final InputStream content) throws IOException {
        var temp = Files.createTempFile(folder, SourceStore.TEMP_PREFIX, ".gz");
        try {
            var digest = StorePaths.createDigest();
            long size;
            try (var digestStream = new DigestInputStream(content, digest);
                    var output = new GZIPOutputStream(Files.newOutputStream(temp))) {
                size = digestStream.transferTo(output);
            }
            if (size > getLimit()) {
                log.logError("- skipping '%s': the transferred content is too large", file.path());
                return Optional.empty();
            }
            var target = folder.resolve(StorePaths.getFileName(file.path()));
            var hash = StorePaths.toHex(digest.digest());
            if (!AtomicFiles.moveIfAbsent(temp, target)) { // another thread was faster: use the stored content
                var existing = digest(target);
                size = existing.size();
                hash = existing.hash();
            }
            return Optional.of(new SourceFile(
                    file.path(),
                    StorePaths.sanitize(file.module()),
                    StorePaths.sanitize(file.packageName()),
                    size,
                    hash,
                    List.of(),
                    List.of(options.getConsumer())));
        } finally {
            AtomicFiles.delete(temp);
        }
    }

    private Digest digest(final Path storedFile) throws IOException {
        var digest = StorePaths.createDigest();
        try (var input = new DigestInputStream(new GZIPInputStream(Files.newInputStream(storedFile)), digest)) {
            long size = input.transferTo(OutputStream.nullOutputStream());
            return new Digest(size, StorePaths.toHex(digest.digest()));
        }
    }

    private record Digest(long size, String hash) {}

    /**
     * An output stream that stops writing if the specified limit has been exceeded.
     */
    @VisibleForTesting
    static final class LimitedOutputStream extends FilterOutputStream {
        private final long limit;
        private long count;

        LimitedOutputStream(final OutputStream output, final long limit) {
            super(output);
            this.limit = limit;
        }

        boolean isExceeded() {
            return count > limit;
        }

        @Override
        public void write(final int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public void write(final byte[] b, final int off, final int len) throws IOException {
            count += len;
            if (isExceeded()) {
                throw new IOException("The archive of the agent exceeds the limit of " + limit + " bytes");
            }
            out.write(b, off, len);
        }
    }
}
