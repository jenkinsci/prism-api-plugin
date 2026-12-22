package io.jenkins.plugins.prism;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;

/**
 * Options for {@link SourceStore#collect}: the consumer that requests the files, the encoding of the files, the
 * additional source code directories, and the retention of the files.
 *
 * @author Ullrich Hafner
 */
@SuppressWarnings("PMD.DataClass")
public final class CollectOptions {
    private final String consumer;
    private final String sourceCodeEncoding;
    private final Set<String> sourceDirectories;
    private final SourceCodeRetention retention;
    private final String legacyFolder;

    private CollectOptions(
            final String consumer,
            final String sourceCodeEncoding,
            final Set<String> sourceDirectories,
            final SourceCodeRetention retention,
            final String legacyFolder) {
        this.consumer = consumer;
        this.sourceCodeEncoding = sourceCodeEncoding;
        this.sourceDirectories = Set.copyOf(sourceDirectories);
        this.retention = retention;
        this.legacyFolder = legacyFolder;
    }

    public String getConsumer() {
        return consumer;
    }

    /**
     * Returns the name of the encoding of the source code files. The name is resolved on the agent: if the name is
     * blank or not supported, then the default encoding of the agent is used.
     *
     * @return the name of the encoding
     */
    public String getSourceCodeEncoding() {
        return sourceCodeEncoding;
    }

    public Set<String> getSourceDirectories() {
        return sourceDirectories;
    }

    public SourceCodeRetention getRetention() {
        return retention;
    }

    /**
     * Returns the folder in the build directory where older versions of the consumer stored the source code files.
     *
     * @return the legacy folder, or {@link Optional#empty()} if the consumer has no such folder
     */
    public Optional<String> getLegacyFolder() {
        if (StringUtils.isBlank(legacyFolder)) {
            return Optional.empty();
        }
        return Optional.of(legacyFolder.strip());
    }

    /**
     * Creates {@link CollectOptions}.
     */
    public static final class Builder {
        private final String consumer;
        private String sourceCodeEncoding = StandardCharsets.UTF_8.name();
        private Set<String> sourceDirectories = Set.of();
        private SourceCodeRetention retention = SourceCodeRetention.LAST_BUILD;
        private String legacyFolder = StringUtils.EMPTY;

        /**
         * Creates a new builder.
         *
         * @param plugin
         *         the ID of the plugin that requests the files, e.g., {@code coverage}
         * @param id
         *         the ID of the result within the plugin, e.g., the ID of a static analysis tool. The ID must be
         *         stable over all builds of a job, since the retention of the files is computed per consumer.
         */
        public Builder(final String plugin, final String id) {
            if (StringUtils.isBlank(plugin)) {
                throw new IllegalArgumentException("The ID of the plugin must not be blank");
            }
            consumer = StringUtils.isBlank(id) ? plugin : plugin + ":" + id;
        }

        /**
         * Sets the encoding of the source code files. The files are stored in UTF-8.
         *
         * @param encoding
         *         the encoding of the source code files on the agent
         *
         * @return this builder
         */
        public Builder withSourceCodeEncoding(final Charset encoding) {
            return withSourceCodeEncoding(encoding.name());
        }

        /**
         * Sets the name of the encoding of the source code files. The files are stored in UTF-8. The name is resolved
         * on the agent: if the name is blank or not supported, then the default encoding of the agent is used. So
         * consumers should pass the encoding as configured by the user (and not resolve the default encoding on the
         * controller).
         *
         * @param encoding
         *         the name of the encoding of the source code files on the agent
         *
         * @return this builder
         */
        public Builder withSourceCodeEncoding(final String encoding) {
            sourceCodeEncoding = StringUtils.defaultString(encoding);
            return this;
        }

        /**
         * Sets the additional source code directories that are used to resolve relative file names. A directory is
         * either relative to the workspace, or an absolute path that has been permitted in the global configuration
         * (see {@link PrismConfiguration}). Other directories are skipped.
         *
         * @param directories
         *         the source code directories
         *
         * @return this builder
         */
        public Builder withSourceDirectories(final Set<String> directories) {
            sourceDirectories = Set.copyOf(directories);
            return this;
        }

        /**
         * Sets the retention of the files.
         *
         * @param sourceCodeRetention
         *         the retention
         *
         * @return this builder
         */
        public Builder withRetention(final SourceCodeRetention sourceCodeRetention) {
            retention = sourceCodeRetention;
            return this;
        }

        /**
         * Sets the folder in the build directory where older versions of the consumer stored the source code files
         * (e.g., {@code coverage-sources/<id>}). This folder is removed in previous builds together with the files of
         * the consumer in the store, if required by the retention. So consumers do not need to clean up their legacy
         * folders on their own.
         *
         * @param folder
         *         the legacy folder, relative to the build directory
         *
         * @return this builder
         */
        public Builder withLegacyFolder(final String folder) {
            legacyFolder = StringUtils.defaultString(folder);
            return this;
        }

        /**
         * Creates the options.
         *
         * @return the options
         */
        public CollectOptions build() {
            return new CollectOptions(consumer, sourceCodeEncoding, sourceDirectories, retention, legacyFolder);
        }
    }
}
