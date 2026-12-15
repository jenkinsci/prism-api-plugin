package io.jenkins.plugins.prism;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * A source code file in the {@link SourceStore} of a build. The content of the file is stored in UTF-8, use
 * {@link SourceStore#openReader(SourceFile)} to read it.
 *
 * @author Ullrich Hafner
 */
public final class SourceFile {
    private final String path;
    private final String module;
    private final String packageName;
    private final long size;
    private final String contentHash;
    private final Set<String> aliases;
    private final Set<String> consumers;

    SourceFile(
            final String path,
            final String module,
            final String packageName,
            final long size,
            final String contentHash,
            final Collection<String> aliases,
            final Collection<String> consumers) {
        this.path = path;
        this.module = module;
        this.packageName = packageName;
        this.size = size;
        this.contentHash = contentHash;
        this.aliases = Collections.unmodifiableSortedSet(new TreeSet<>(aliases));
        this.consumers = Collections.unmodifiableSortedSet(new TreeSet<>(consumers));
    }

    /**
     * Returns the path of the file. The path is relative to the workspace of the build if the file is part of the
     * workspace, otherwise it is the absolute path of the file in a permitted source code directory of the agent.
     * The path always uses {@code /} as separator.
     *
     * @return the path of the file
     */
    public String getPath() {
        return path;
    }

    /**
     * Returns the name of the module of the file.
     *
     * @return the module name, or an empty string if the module is unknown
     */
    public String getModule() {
        return module;
    }

    /**
     * Returns the name of the package (or namespace) of the file.
     *
     * @return the package name, or an empty string if the package is unknown
     */
    public String getPackageName() {
        return packageName;
    }

    /**
     * Returns the size of the stored content in bytes (UTF-8).
     *
     * @return the size in bytes
     */
    public long getSize() {
        return size;
    }

    /**
     * Returns the SHA-256 hash of the stored content (UTF-8) as hex string.
     *
     * @return the hash of the content
     */
    public String getContentHash() {
        return contentHash;
    }

    /**
     * Returns the file names that have been reported by the consumers for this file and that differ from the path of
     * the file, e.g., absolute paths or paths that are relative to a source code directory.
     *
     * @return the aliases of the file
     */
    public Set<String> getAliases() {
        return aliases;
    }

    /**
     * Returns the IDs of the consumers that requested this file. A file is deleted if no consumer requires the file
     * anymore.
     *
     * @return the consumers of the file
     */
    public Set<String> getConsumers() {
        return consumers;
    }

    /**
     * Returns a copy of this file that has been requested by the specified consumer with the specified file name.
     *
     * @param fileName
     *         the requested file name, it becomes an alias if it differs from the path
     * @param consumer
     *         the consumer
     *
     * @return the file of the consumer
     */
    SourceFile requestedBy(final String fileName, final String consumer) {
        return new SourceFile(
                path,
                module,
                packageName,
                size,
                contentHash,
                fileName.equals(path) ? List.of() : List.of(fileName),
                List.of(consumer));
    }

    SourceFile withAliasesAndConsumers(
            final Collection<String> additionalAliases, final Collection<String> additionalConsumers) {
        var allAliases = new TreeSet<>(aliases);
        allAliases.addAll(additionalAliases);
        allAliases.remove(path);
        var allConsumers = new TreeSet<>(consumers);
        allConsumers.addAll(additionalConsumers);
        return new SourceFile(path, module, packageName, size, contentHash, allAliases, allConsumers);
    }

    /**
     * Merges the specified file (with the same path) into this file. The aliases and consumers are joined. If the
     * content hash of the other file differs, then the content has been stored again (since the previous content has
     * been deleted): in this case, the metadata of the other file is used since it describes the current content.
     *
     * @param other
     *         the file to merge
     *
     * @return the merged file
     */
    SourceFile merge(final SourceFile other) {
        if (other.contentHash.isEmpty() || other.contentHash.equals(contentHash)) {
            return withAliasesAndConsumers(other.aliases, other.consumers);
        }
        return other.withAliasesAndConsumers(aliases, consumers);
    }

    SourceFile withoutConsumer(final String consumer) {
        var remaining = new TreeSet<>(consumers);
        remaining.remove(consumer);
        return new SourceFile(path, module, packageName, size, contentHash, aliases, remaining);
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        var that = (SourceFile) o;
        return size == that.size
                && path.equals(that.path)
                && module.equals(that.module)
                && packageName.equals(that.packageName)
                && contentHash.equals(that.contentHash)
                && aliases.equals(that.aliases)
                && consumers.equals(that.consumers);
    }

    @Override
    public int hashCode() {
        return Objects.hash(path, module, packageName, size, contentHash, aliases, consumers);
    }

    @Override
    public String toString() {
        return path;
    }
}
