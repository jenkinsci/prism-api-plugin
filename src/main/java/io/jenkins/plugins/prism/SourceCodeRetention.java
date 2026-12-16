package io.jenkins.plugins.prism;

import edu.hm.hafner.util.FilteredLog;
import hudson.model.Run;
import hudson.util.ListBoxModel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.apache.commons.io.FileUtils;
import org.jvnet.localizer.LocaleProvider;
import org.jvnet.localizer.Localizable;

/**
 * Defines the retention strategy for source code files.
 */
public enum SourceCodeRetention {
    /** Never store source code files. */
    NEVER(new CleanupOldBuilds(), Messages._SourceCodeRetention_NEVER()),
    /** Store source code files of the last build, delete older artifacts. */
    LAST_BUILD(new CleanupOldBuilds(), Messages._SourceCodeRetention_LAST_BUILD()),
    /** Store source code files for all builds, never delete those files automatically. */
    EVERY_BUILD(new Cleanup(), Messages._SourceCodeRetention_EVERY_BUILD()),
    /** Store only changed source code files for all builds, never delete those files automatically. */
    MODIFIED(new Cleanup(), Messages._SourceCodeRetention_MODIFIED());

    /**
     * Returns all available {@link SourceCodeRetention} strategies as a {@link ListBoxModel}.
     *
     * @return all strategies
     */
    public static ListBoxModel fillItems() {
        ListBoxModel items = new ListBoxModel();
        for (SourceCodeRetention retention : values()) {
            items.add(retention.getDisplayName(), retention.name());
        }
        return items;
    }

    @SuppressWarnings("PMD.NonSerializableClass")
    private final Cleanup cleanupStrategy;

    private final Localizable localizable;

    SourceCodeRetention(final Cleanup cleanupStrategy, final Localizable localizable) {
        this.cleanupStrategy = cleanupStrategy;
        this.localizable = localizable;
    }

    public String getDisplayName() {
        return localizable.toString(LocaleProvider.getLocale());
    }

    /**
     * Cleanup the stored source code files of previous builds.
     *
     * @param build
     *         starting with this build, all previous builds will be scanned for source code files that can be deleted
     * @param directory
     *         the directory, where the source code files are stored within each build
     * @param log
     *         logger
     */
    public void cleanup(final Run<?, ?> build, final String directory, final FilteredLog log) {
        cleanupPreviousBuilds(build, previous -> deleteDirectory(previous, directory, log), log);
    }

    /**
     * Invokes the specified cleanup action for all previous completed builds, if this retention strategy requires
     * deleting the source code files of previous builds. Otherwise, nothing is deleted.
     *
     * @param build
     *         the current build, the action is invoked for all previous completed builds of this build
     * @param cleanup
     *         the action that deletes the source code files of a previous build
     * @param log
     *         logger
     */
    void cleanupPreviousBuilds(final Run<?, ?> build, final Consumer<Run<?, ?>> cleanup, final FilteredLog log) {
        cleanupStrategy.clean(build, cleanup, log);
    }

    /**
     * Deletes the specified directory of the build that contains source code files.
     *
     * @param build
     *         the build
     * @param directory
     *         the directory, where the source code files are stored within the build
     * @param log
     *         logger
     */
    static void deleteDirectory(final Run<?, ?> build, final String directory, final FilteredLog log) {
        Path sourcesFolder = build.getRootDir().toPath().resolve(directory);
        if (Files.exists(sourcesFolder)) {
            try {
                FileUtils.deleteDirectory(sourcesFolder.toFile());
                log.logInfo("Deleting source code files of build " + build.getDisplayName());
            } catch (IOException exception) {
                log.logException(exception, "Could not delete source code files of build " + build.getDisplayName());
            }
        }
    }

    static class Cleanup {
        void clean(final Run<?, ?> build, final Consumer<Run<?, ?>> cleanup, final FilteredLog log) {
            log.logInfo("Skipping cleaning of source code files in old builds");
        }
    }

    static class CleanupOldBuilds extends Cleanup {
        @Override
        void clean(final Run<?, ?> currentBuild, final Consumer<Run<?, ?>> cleanup, final FilteredLog log) {
            for (Run<?, ?> build = currentBuild.getPreviousCompletedBuild();
                    build != null;
                    build = build.getPreviousCompletedBuild()) {
                cleanup.accept(build);
            }
        }
    }
}
