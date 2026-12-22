package io.jenkins.plugins.prism;

import hudson.model.Run;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Collects the markers and annotations of all {@link SourceMarkerProvider providers} for a source code file. The IDs of
 * the markers get the ID of the provider as prefix, so markers of different providers do not have the same ID.
 *
 * @author Ullrich Hafner
 */
class SourceMarkerCollector {
    private static final Logger LOGGER = Logger.getLogger(SourceMarkerCollector.class.getName());

    private final List<SourceMarkerProvider> activeProviders = new ArrayList<>();
    private final List<Marker> markers = new ArrayList<>();
    private final List<LineAnnotation> annotations = new ArrayList<>();

    /**
     * Creates a new collector without any markers and annotations.
     */
    SourceMarkerCollector() {
        // no providers
    }

    /**
     * Collects the markers and annotations of the specified providers.
     *
     * @param providers
     *         the providers
     * @param run
     *         the build that contains the file
     * @param file
     *         the file to get the markers for
     */
    SourceMarkerCollector(final List<SourceMarkerProvider> providers, final Run<?, ?> run, final SourceFile file) {
        for (SourceMarkerProvider provider : providers) {
            var provided = createMarkers(provider, run, file);
            if (!provided.isEmpty()) {
                activeProviders.add(provider);
                provided.markers().forEach(marker -> markers.add(marker.withProvider(provider.getId())));
                provided.annotations()
                        .forEach(annotation -> annotations.add(annotation.withProvider(provider.getId())));
            }
        }
    }

    @SuppressWarnings("checkstyle:IllegalCatch")
    private SourceMarkers createMarkers(
            final SourceMarkerProvider provider, final Run<?, ?> run, final SourceFile file) {
        try {
            return provider.createMarkers(run, file);
        } catch (RuntimeException exception) { // a broken provider must not prevent that the source code is shown
            LOGGER.log(
                    Level.WARNING,
                    exception,
                    () -> "Can't create the markers of provider '%s' for file '%s' in build '%s'"
                            .formatted(provider.getId(), file.getPath(), run));
            return SourceMarkers.empty();
        }
    }

    /**
     * Returns the providers with at least one marker or annotation.
     *
     * @return the providers
     */
    List<SourceMarkerProvider> getActiveProviders() {
        return List.copyOf(activeProviders);
    }

    List<Marker> getMarkers() {
        return List.copyOf(markers);
    }

    List<LineAnnotation> getAnnotations() {
        return List.copyOf(annotations);
    }
}
