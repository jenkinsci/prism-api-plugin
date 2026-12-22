package io.jenkins.plugins.prism;

import java.util.List;

/**
 * The markers and annotations that a {@link SourceMarkerProvider} contributes to a source code file.
 *
 * @param markers
 *         the markers of the file, may be empty
 * @param annotations
 *         the annotations of the lines of the file, may be empty
 *
 * @author Ullrich Hafner
 */
public record SourceMarkers(List<Marker> markers, List<LineAnnotation> annotations) {
    private static final SourceMarkers EMPTY = new SourceMarkers(List.of(), List.of());

    /**
     * Creates a new instance.
     *
     * @param markers
     *         the markers of the file, may be empty
     * @param annotations
     *         the annotations of the lines of the file, may be empty
     */
    public SourceMarkers {
        markers = List.copyOf(markers);
        annotations = List.copyOf(annotations);
    }

    /**
     * Creates a new instance without annotations.
     *
     * @param markers
     *         the markers of the file, may be empty
     */
    public SourceMarkers(final List<Marker> markers) {
        this(markers, List.of());
    }

    /**
     * Returns an instance without markers and annotations. Use this instance if there are no results for a file.
     *
     * @return the empty instance
     */
    public static SourceMarkers empty() {
        return EMPTY;
    }

    /**
     * Returns whether there are neither markers nor annotations.
     *
     * @return {@code true} if there are neither markers nor annotations, {@code false} otherwise
     */
    public boolean isEmpty() {
        return markers.isEmpty() && annotations.isEmpty();
    }
}
