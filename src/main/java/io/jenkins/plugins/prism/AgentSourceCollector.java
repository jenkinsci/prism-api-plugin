package io.jenkins.plugins.prism;

import edu.hm.hafner.util.FilteredLog;
import edu.hm.hafner.util.ModuleDetectorRunner;
import edu.hm.hafner.util.PackageDetectorFactory;
import edu.hm.hafner.util.PathUtil;
import hudson.remoting.RemoteOutputStream;
import hudson.remoting.VirtualChannel;
import io.jenkins.plugins.util.ValidationUtilities;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import jenkins.MasterToSlaveFileCallable;

/**
 * Collects source code files in the workspace of the agent. The files are resolved, checked, decoded with the
 * encoding of the files, and written as UTF-8 to a zip archive that is streamed to the controller. The entries of the
 * archive are named by their index ({@code 0}, {@code 1}, ...), the controller never uses names provided by the
 * agent for files in the build folder.
 *
 * @author Ullrich Hafner
 */
class AgentSourceCollector extends MasterToSlaveFileCallable<AgentSourceCollector.CollectedFiles> {
    @Serial
    private static final long serialVersionUID = -2591474583421047195L;

    private static final PathUtil PATH_UTIL = new PathUtil();
    private static final char NUL = '\0';
    private static final int BINARY_CHECK_SIZE = 8 * 1024;

    @SuppressWarnings("serial")
    private final List<String> requestedFiles;

    @SuppressWarnings("serial")
    private final Set<String> storedFiles;

    private final String sourceCodeEncoding;

    @SuppressWarnings("serial")
    private final Set<String> requestedSourceDirectories;

    @SuppressWarnings("serial")
    private final Set<String> permittedSourceDirectories;

    private final long maximumFileSize;
    private final RemoteOutputStream archive;

    /**
     * Creates a new collector.
     *
     * @param requestedFiles
     *         the files to collect: absolute paths, paths relative to the workspace, or paths relative to one of the
     *         source directories
     * @param storedFiles
     *         the paths of the files that are already stored, these files are resolved but not transferred again
     * @param sourceCodeEncoding
     *         the name of the encoding of the files, resolved on the agent
     * @param requestedSourceDirectories
     *         the source directories requested by the consumer
     * @param permittedSourceDirectories
     *         the absolute source directories outside the workspace that are permitted in the global configuration
     * @param maximumFileSize
     *         the maximum size of a file in bytes
     * @param archive
     *         the stream to write the zip archive to
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    AgentSourceCollector(
            final List<String> requestedFiles,
            final Set<String> storedFiles,
            final String sourceCodeEncoding,
            final Set<String> requestedSourceDirectories,
            final Set<String> permittedSourceDirectories,
            final long maximumFileSize,
            final RemoteOutputStream archive) {
        super();

        this.requestedFiles = new ArrayList<>(requestedFiles);
        this.storedFiles = new HashSet<>(storedFiles);
        this.sourceCodeEncoding = sourceCodeEncoding;
        this.requestedSourceDirectories = new HashSet<>(requestedSourceDirectories);
        this.permittedSourceDirectories = new HashSet<>(permittedSourceDirectories);
        this.maximumFileSize = maximumFileSize;
        this.archive = archive;
    }

    @Override
    public CollectedFiles invoke(final File workspaceFolder, final VirtualChannel channel) throws IOException {
        var log = new FilteredLog("Errors while collecting source code files:");
        var workspace = workspaceFolder.toPath().toAbsolutePath().normalize();
        var context = new Context(workspace, permittedSourceDirectories, requestedSourceDirectories, log);

        try (var zip = new ZipOutputStream(new BufferedOutputStream(archive))) {
            for (String requested : requestedFiles) {
                collect(requested, context, zip);
            }
        }
        log.logInfo(
                "-> %d files transferred, %d already stored, %d not found, %d not permitted, %d skipped",
                context.transferred, context.alreadyStored, context.notFound, context.notPermitted, context.skipped);
        return new CollectedFiles(context.files, log);
    }

    private void collect(final String requested, final Context context, final ZipOutputStream zip) throws IOException {
        var resolved = context.resolve(requested);
        if (resolved.isEmpty()) {
            return;
        }
        var file = resolved.get();
        var path = context.toStorePath(file);
        if (storedFiles.contains(path) || context.entries.containsKey(path)) {
            context.alreadyStored++;
            context.files.add(new CollectedFile(requested, path, CollectedFile.NO_CONTENT, "", ""));
            return;
        }
        var content = readContent(requested, file.real(), context.log);
        if (content.isEmpty()) {
            context.skipped++;
            return;
        }
        if (!context.isUnchanged(file)) {
            context.log.logError("- '%s': skipped, the file has been replaced while reading", requested);
            context.notPermitted++;
            return;
        }
        int entry = context.entries.size();
        zip.putNextEntry(new ZipEntry(String.valueOf(entry)));
        zip.write(content.get());
        zip.closeEntry();
        context.entries.put(path, entry);
        context.files.add(new CollectedFile(
                requested,
                path,
                entry,
                context.moduleDetector.guessModuleName(PATH_UTIL.getAbsolutePath(file.path())),
                detectPackage(file.real())));
        context.transferred++;
    }

    private Optional<byte[]> readContent(final String requested, final Path file, final FilteredLog log) {
        try {
            return readContent(file, log);
        } catch (IOException exception) {
            log.logException(exception, "- '%s': can't read file", requested);
            return Optional.empty();
        }
    }

    /**
     * Reads the content of the specified file. The file is opened only once (without following symbolic links), the
     * size and binary checks are based on the bytes that have been read.
     *
     * @param file
     *         the real path of the file (without symbolic links)
     * @param log
     *         the log
     *
     * @return the content of the file in UTF-8
     * @throws IOException
     *         if the file can't be read
     */
    private Optional<byte[]> readContent(final Path file, final FilteredLog log) throws IOException {
        byte[] bytes;
        try (InputStream stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = stream.readNBytes(Math.toIntExact(Math.min(maximumFileSize + 1, Integer.MAX_VALUE - 8)));
        }
        if (bytes.length > maximumFileSize) {
            log.logError("- '%s': skipped, the file is larger than %d bytes", file, maximumFileSize);
            return Optional.empty();
        }
        var decoder = getCharset()
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        var text = decoder.decode(ByteBuffer.wrap(bytes));
        if (isBinary(text)) {
            log.logError("- '%s': skipped, the file is a binary file", file);
            return Optional.empty();
        }
        return Optional.of(text.toString().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Returns whether the decoded content is binary, i.e., contains a NUL character. The check uses the decoded
     * characters (and not the bytes), so text in encodings like UTF-16 (that contain NUL bytes) is not considered
     * binary.
     *
     * @param content
     *         the decoded content
     *
     * @return {@code true} if the content is binary, {@code false} otherwise
     */
    private boolean isBinary(final CharSequence content) {
        int length = Math.min(content.length(), BINARY_CHECK_SIZE);
        for (int i = 0; i < length; i++) {
            if (content.charAt(i) == NUL) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves the encoding on the agent: if the name is blank or not supported, then the default encoding of the
     * agent is used.
     *
     * @return the encoding of the source code files
     */
    private Charset getCharset() {
        return new ValidationUtilities().getCharset(sourceCodeEncoding);
    }

    private String detectPackage(final Path file) {
        return PackageDetectorFactory.createPackageDetectors()
                .detectPackageName(file.toString(), getCharset())
                .orElse("");
    }

    /** The state of a single invocation. */
    private static final class Context {
        private final Path workspace;
        private final Path realWorkspace;
        private final List<Path> sourceDirectories;
        private final List<Path> realPermittedDirectories;
        private final FilteredLog log;
        private final ModuleDetectorRunner moduleDetector;
        private final Map<String, Integer> entries = new HashMap<>();
        private final List<CollectedFile> files = new ArrayList<>();
        private int transferred;
        private int alreadyStored;
        private int notFound;
        private int notPermitted;
        private int skipped;

        Context(
                final Path workspace,
                final Set<String> permittedSourceDirectories,
                final Set<String> requestedSourceDirectories,
                final FilteredLog log) {
            this.workspace = workspace;
            this.log = log;
            realWorkspace = toRealPath(workspace);
            moduleDetector = new ModuleDetectorRunner(workspace);

            var filtered = new SourceDirectoryFilter()
                    .getPermittedSourceDirectories(
                            workspace.toString(), permittedSourceDirectories, requestedSourceDirectories, log);
            sourceDirectories = new ArrayList<>();
            for (String directory : filtered) {
                try {
                    sourceDirectories.add(workspace.resolve(directory).normalize());
                } catch (InvalidPathException exception) {
                    log.logException(exception, "Skipping invalid source directory '%s'", directory);
                }
            }
            realPermittedDirectories = new ArrayList<>();
            for (String directory : permittedSourceDirectories) {
                try {
                    realPermittedDirectories.add(toRealPath(Path.of(directory)));
                } catch (InvalidPathException ignored) {
                    // skip invalid directories
                }
            }
        }

        private static Path toRealPath(final Path path) {
            try {
                return path.toRealPath();
            } catch (IOException exception) {
                return path.toAbsolutePath().normalize();
            }
        }

        /**
         * Resolves the specified file name. The file must be a regular file within the workspace or within a
         * permitted source directory. Symbolic links are resolved before the file is checked. Files that are not
         * found or not permitted are counted in the statistics.
         *
         * @param fileName
         *         the file name to resolve
         *
         * @return the resolved file
         */
        Optional<ResolvedFile> resolve(final String fileName) {
            for (Path candidate : getCandidates(fileName)) {
                if (Files.isRegularFile(candidate)) {
                    var real = toRealPath(candidate);
                    if (isPermitted(real)) {
                        return Optional.of(new ResolvedFile(candidate, real));
                    }
                    log.logError("- '%s': skipped, the file is not part of the workspace", fileName);
                    notPermitted++;
                    return Optional.empty();
                }
            }
            notFound++;
            return Optional.empty();
        }

        private List<Path> getCandidates(final String fileName) {
            var candidates = new ArrayList<Path>();
            try {
                if (PATH_UTIL.isAbsolute(fileName)) {
                    candidates.add(Path.of(fileName).normalize());
                } else {
                    candidates.add(workspace.resolve(fileName).normalize());
                    for (Path directory : sourceDirectories) {
                        candidates.add(directory.resolve(fileName).normalize());
                    }
                }
            } catch (InvalidPathException exception) {
                log.logException(exception, "- '%s': skipped, invalid file name", fileName);
            }
            return candidates;
        }

        private boolean isPermitted(final Path real) {
            return real.startsWith(realWorkspace)
                    || realPermittedDirectories.stream().anyMatch(real::startsWith);
        }

        /**
         * Returns whether the specified file still resolves to the same permitted real path, i.e., no symbolic link
         * has been placed into the path of the file while the file has been read.
         *
         * @param file
         *         the file to check
         *
         * @return {@code true} if the file is unchanged, {@code false} otherwise
         */
        boolean isUnchanged(final ResolvedFile file) {
            var real = toRealPath(file.path());
            return real.equals(file.real()) && isPermitted(real);
        }

        /**
         * Returns the path of the file in the store: the path relative to the workspace if the file is part of the
         * workspace (also if the workspace is a symbolic link and the file has been referenced using the real path of
         * the workspace), otherwise the absolute path.
         *
         * @param file
         *         the file
         *
         * @return the path in the store
         */
        String toStorePath(final ResolvedFile file) {
            var path = file.path();
            if (path.startsWith(workspace)) {
                return PATH_UTIL.getRelativePath(workspace.relativize(path));
            }
            if (path.startsWith(realWorkspace)) {
                return PATH_UTIL.getRelativePath(realWorkspace.relativize(path));
            }
            return PATH_UTIL.getAbsolutePath(path);
        }
    }

    /**
     * A file that has been resolved in the workspace or in a permitted directory.
     *
     * @param path
     *         the resolved path of the file (that might contain symbolic links)
     * @param real
     *         the real path of the file (without symbolic links)
     */
    private record ResolvedFile(Path path, Path real) {}

    /**
     * A file that has been resolved on the agent.
     *
     * @param requested
     *         the file name requested by the consumer
     * @param path
     *         the path of the file in the store
     * @param entry
     *         the index of the entry in the archive, or {@link #NO_CONTENT} if the content has not been transferred
     * @param module
     *         the detected module name
     * @param packageName
     *         the detected package name
     */
    record CollectedFile(String requested, String path, int entry, String module, String packageName)
            implements Serializable {
        static final int NO_CONTENT = -1;

        boolean hasContent() {
            return entry != NO_CONTENT;
        }
    }

    /**
     * The result of the collector: the resolved files and the log.
     *
     * @param files
     *         the resolved files
     * @param log
     *         the log
     */
    record CollectedFiles(List<CollectedFile> files, FilteredLog log) implements Serializable {
        CollectedFiles {
            files = new ArrayList<>(files);
        }
    }
}
