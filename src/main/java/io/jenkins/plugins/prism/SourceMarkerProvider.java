package io.jenkins.plugins.prism;

import hudson.ExtensionPoint;
import hudson.model.Run;

/**
 * Provides the markers of a plugin for the source code files of a build, e.g., the warnings or the uncovered lines of a
 * file. A source code view can show the markers of all plugins together, see
 * {@link SourceCodeViewModel.Builder#withMarkersOfProviders(SourceFile)}.
 *
 * <p>
 * The markers are created only if the current user has the permission to view the source code. If a provider throws an
 * exception, then the exception is logged and the source code is shown without the markers of this provider.
 * </p>
 *
 * @author Ullrich Hafner
 */
public abstract class SourceMarkerProvider implements ExtensionPoint {
    /**
     * Returns the unique ID of this provider, e.g., {@code warnings}. The ID becomes part of the IDs of the markers (see
     * {@link Marker#getId()}) and is rendered as attribute {@code data-marker-provider} of the markers and annotations.
     * So it should consist of lowercase letters, digits, and hyphens only.
     *
     * @return the ID
     */
    public abstract String getId();

    /**
     * Returns the human-readable name of the markers of this provider, e.g., to select the visible markers.
     *
     * @return the name
     */
    public abstract String getDisplayName();

    /**
     * Creates the markers and annotations for the specified file. The IDs of the markers must be unique within this
     * provider only.
     *
     * <p>
     * The file might have been stored by another plugin. So a provider should look up its own files in the
     * {@link SourceStore} of the build (see {@link SourceStore#find(String, String)}) and compare the path of the
     * result with the path of the specified file.
     * </p>
     *
     * @param run
     *         the build that contains the file
     * @param file
     *         the file in the {@link SourceStore} of the build
     *
     * @return the markers and annotations, or {@link SourceMarkers#empty()} if there are no results for the file
     */
    public abstract SourceMarkers createMarkers(Run<?, ?> run, SourceFile file);
}
