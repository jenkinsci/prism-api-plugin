package io.jenkins.plugins.prism;

import org.apache.commons.lang3.StringUtils;

/**
 * A short text that is shown in a separate column between the line number and the code of a line, e.g., the number of
 * covered branches of the line. The column is shown only if at least one line of the source code view has an
 * annotation. See {@link SourceCodeViewModel.Builder#withLineAnnotations(java.util.List)}.
 *
 * @param line
 *         the line of the annotation (1-based)
 * @param text
 *         the text of the annotation, must not contain HTML tags (the text will be escaped)
 * @param tooltip
 *         the tooltip of the annotation, use an empty string if there is no tooltip
 * @param provider
 *         the ID of the {@link SourceMarkerProvider} that created the annotation, or an empty string if the annotation
 *         has been added by the page. The ID is set automatically.
 *
 * @author Ullrich Hafner
 */
public record LineAnnotation(int line, String text, String tooltip, String provider) {
    /**
     * Creates a new annotation.
     *
     * @param line
     *         the line of the annotation (1-based)
     * @param text
     *         the text of the annotation, must not contain HTML tags (the text will be escaped)
     * @param tooltip
     *         the tooltip of the annotation, use an empty string if there is no tooltip
     */
    public LineAnnotation(final int line, final String text, final String tooltip) {
        this(line, text, tooltip, StringUtils.EMPTY);
    }

    /**
     * Creates a new annotation without a tooltip.
     *
     * @param line
     *         the line of the annotation (1-based)
     * @param text
     *         the text of the annotation, must not contain HTML tags (the text will be escaped)
     */
    public LineAnnotation(final int line, final String text) {
        this(line, text, StringUtils.EMPTY);
    }

    /**
     * Returns a copy of this annotation that has been created by the specified provider.
     *
     * @param id
     *         the ID of the provider
     *
     * @return the copy
     */
    LineAnnotation withProvider(final String id) {
        return new LineAnnotation(line, text, tooltip, id);
    }
}
